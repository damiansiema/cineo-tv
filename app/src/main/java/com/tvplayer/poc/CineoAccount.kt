package com.tvplayer.poc

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The Cineo account on this device: logs in with the device-code flow (QR / code approved on the phone), keeps the
 * device token in [SecretStore] and syncs the plugin list the user manages on the website.
 * The token is sent ONLY to [serverUrl]; it is never logged.
 */
/** `repo` marker in providers_installed.json for files installed by the account sync. */
internal const val ACCOUNT_REPO_MARKER = "cineo-account"

object CineoAccount {
    private const val TOKEN = "device_token"
    /** `repo` marker in providers_installed.json for files installed by the account sync. */
    private const val ACCOUNT_REPO = ACCOUNT_REPO_MARKER
    private val JSON = "application/json; charset=utf-8".toMediaType()

    val serverUrl: String get() = BuildConfig.CINEO_SERVER_URL.trimEnd('/')

    var signedIn by mutableStateOf(false)
        private set
    var syncing by mutableStateOf(false)
        private set
    /** Message under the account card: (isError, text). */
    var status by mutableStateOf<Pair<Boolean, String>?>(null)
        private set
    var lastSyncMs by mutableLongStateOf(0L)
        private set
    /** Bumped when the sync changed the installed plugins, so the list on the Providers screen reloads. */
    var syncTick by mutableIntStateOf(0)
        private set
    /** The account's providers as of the last sync (ids for PUT, switched-off ones); empty until a sync ran. */
    var view by mutableStateOf(AccountView.EMPTY)
        private set
    private var lastAttemptMs = 0L
    private var viewFile: File? = null
    private var filesDir: File? = null

    private val syncMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy { Net.client.newBuilder().callTimeout(20, TimeUnit.SECONDS).build() }

    fun init(context: Context) {
        SecretStore.init(context)
        signedIn = SecretStore.get(TOKEN) != null
        val paths = ProviderPaths(context.filesDir)
        lastSyncMs = AccountState.load(paths.accountFile).lastSync
        viewFile = paths.accountViewFile
        filesDir = context.filesDir
        view = AccountView.fromJson(runCatching { paths.accountViewFile.takeIf { it.isFile }?.readText() }.getOrNull())
    }

    // ---------- device-code login ----------

    suspend fun startDevice(name: String): DeviceStart = withContext(Dispatchers.IO) {
        requireHttps(serverUrl)
        val body = JSONObject().put("name", name).toString().toRequestBody(JSON)
        val (code, text) = call(Request.Builder().url("$serverUrl/api/device/start").post(body).build())
        if (code == 429) error("Za dużo prób. Spróbuj ponownie za chwilę.")
        parseDeviceStart(text)
    }

    suspend fun poll(deviceCode: String): DevicePoll = withContext(Dispatchers.IO) {
        val body = JSONObject().put("device_code", deviceCode).toString().toRequestBody(JSON)
        val (code, text) = call(Request.Builder().url("$serverUrl/api/device/poll").post(body).build())
        parseDevicePoll(code, text)
    }

    /** Stores the token (delivered once by the server) and marks the device as signed in. */
    fun saveToken(token: String) {
        SecretStore.put(TOKEN, token)
        signedIn = true
        status = null
        TorBox.applyPluginRule() // signed in: the account decides, the rule steps aside
    }

    /** Forgets the token on this device. Installed plugins stay. */
    fun logout() {
        SecretStore.remove(TOKEN)
        TorBox.dropHandoffKey()
        Tb7.dropHandoff()
        signedIn = false
        clearView()
        status = false to "Wylogowano z konta Cineo. Zainstalowane wtyczki zostają."
        // the login from the website is gone with the account: tb7 must not stay listed / active without one
        filesDir?.let { dir -> scope.launch { runCatching { Tb7.removeIfUnconfigured(ProviderPaths(dir)) }.onSuccess { if (it) syncTick++ } } }
        TorBox.applyPluginRule() // signed out: the plugin follows the TorBox key again
    }

    /** 401 from any call: the token is no longer valid (device unlinked / session gone). */
    internal fun sessionLost() {
        SecretStore.remove(TOKEN)
        TorBox.dropHandoffKey()
        Tb7.dropHandoff()
        signedIn = false
        clearView()
        status = true to "Sesja wygasła lub urządzenie odłączone, zaloguj ponownie."
        TorBox.applyPluginRule()
    }

    private fun clearView() {
        view = AccountView.EMPTY
        runCatching { viewFile?.delete() }
    }

    /** Switch a provider on / off on the account (the Settings list). 401 signs out like everywhere else. */
    suspend fun setProviderOnAccount(id: String, enabled: Boolean): ToggleResult = withContext(Dispatchers.IO) {
        val token = SecretStore.get(TOKEN) ?: return@withContext ToggleResult.Unauthorized.also { sessionLost() }
        val r = sendProviderToggle(serverUrl, token, id, enabled) { call(it) }
        if (r == ToggleResult.Unauthorized) sessionLost()
        r
    }

    /** Remember an accepted switch so the list stays right until the next sync. */
    fun noteToggled(accountId: String, filename: String, name: String, enabled: Boolean) {
        val v = view.withToggled(accountId, filename, name, enabled)
        view = v
        runCatching { viewFile?.writeTextAtomic(v.toJson()) }
    }

    /** Sync when the Settings screen opens, but not more often than every [minGapMs] (counted from the last attempt). */
    fun syncIfStale(context: Context, minGapMs: Long = 60_000) {
        if (!signedIn || syncing) return
        if (System.currentTimeMillis() - lastAttemptMs < minGapMs) return
        syncNow(context, manual = false)
    }

    private fun call(req: Request): Pair<Int, String> = http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }

    private class SessionLost : Exception()

    // ---------- sync ----------

    /** Manual "Synchronizuj" and right after login: in the app's own scope, so leaving the screen does not cut it off. */
    fun syncNow(context: Context, manual: Boolean = true) {
        val app = context.applicationContext
        scope.launch { runGuarded(app, manual) }
    }

    /** At start: only when signed in, in the background, quiet on errors (no internet). */
    suspend fun autoSync(context: Context) {
        if (!signedIn) return
        runGuarded(context.applicationContext, manual = false)
    }

    private suspend fun runGuarded(context: Context, manual: Boolean) {
        if (!syncMutex.tryLock()) return
        lastAttemptMs = System.currentTimeMillis()
        syncing = true
        if (manual) status = false to "Synchronizuję…"
        try {
            val r = withTimeout(if (manual) 120_000 else 90_000) { doSync(context) }
            lastSyncMs = System.currentTimeMillis()
            status = (r.errors.isNotEmpty() || r.torboxFailed || r.tb7Failed || r.tb7TooOld || r.tb7Rejected) to r.message()
            if (r.changed) syncTick++
        } catch (e: SessionLost) {
            sessionLost()
        } catch (e: TimeoutCancellationException) {
            if (manual) status = true to "Synchronizacja trwa zbyt długo. Spróbuj ponownie."
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "CineoAccount: sync failed: ${t.safeMessage()}")
            if (manual) status = true to ("Błąd synchronizacji: " + t.safeMessage())
        } finally {
            syncing = false
            syncMutex.unlock()
        }
    }

    /** File name -> account id (for PUT) and the switched-off providers, kept for the Settings list. */
    private fun rememberView(paths: ProviderPaths, list: SyncList) {
        val ids = linkedMapOf<String, String>()
        for (p in list.providers) pluginFileName(p.url)?.let { ids[it] = p.id }
        for (o in list.own) if (o.kind == "file" && o.filename != null) ids[o.filename] = o.id
        val v = AccountView(ids, list.disabled, list.email, tb7Offered = list.providers.any { it.id == TB7_PLUGIN_ID }, torboxOffered = list.providers.any { it.id == TORBOX_PLUGIN_ID })
        view = v
        runCatching { paths.accountViewFile.writeTextAtomic(v.toJson()) }
    }

    /**
     * Deletes the account's files that the server no longer has at all: not delivered, not on the account's switched-off
     * list, and not in the server's catalog (public repo.json, fetched only when there is such a candidate). Only after a
     * fully clean sync with a non-empty list, never more than half of the account's files ([planAccountPrune]); files
     * installed by hand or from a repository are never touched. Returns the deleted file names.
     */
    private suspend fun pruneRemovedFromServer(paths: ProviderPaths, list: SyncList, current: Set<String>, report: Report): Set<String> {
        val fromAccount = installedFrom(ProviderManager.installed(paths), ACCOUNT_REPO) { File(paths.externalDir, it).isFile }
        val synced = current + list.providers.mapNotNull { pluginFileName(it.url) } + list.own.mapNotNull { it.filename }
        val disabled = list.disabled.map { it.filename }.toSet()
        val syncOk = report.errors.isEmpty()
        val catalog = if (!syncOk || list.providers.isEmpty() || accountCandidates(fromAccount, synced, disabled).isEmpty()) null
        else try {
            val url = "$serverUrl/repo.json"
            manifestFiles(JSONObject(String(ProviderManager.download(url, 256 * 1024), Charsets.UTF_8)), url)
        } catch (e: CancellationException) { throw e
        } catch (t: Throwable) { Log.w(PythonBridge.TAG, "CineoAccount: katalog serwera niedostępny: ${t.safeMessage()}"); null }
        val plan = planAccountPrune(fromAccount, synced, disabled, catalog, syncOk, list.providers.size)
        plan.blocked?.let { if (accountCandidates(fromAccount, synced, disabled).isNotEmpty()) Log.w(PythonBridge.TAG, "CineoAccount: nie usuwam dostawców ($it)") }
        val done = linkedSetOf<String>()
        for (f in plan.delete) {
            try { ProviderManager.delete(paths, f); done += f; report.removed += shortProviderName(f) }
            catch (e: CancellationException) { throw e }
            catch (t: Throwable) { report.errors += "${shortProviderName(f)}: " + t.safeMessage() }
        }
        return done
    }

    private class Report {
        val added = mutableListOf<String>()
        val updated = mutableListOf<String>()
        var unchanged = 0
        val disabled = mutableListOf<String>()
        val enabled = mutableListOf<String>()
        val manual = mutableListOf<String>()
        val removed = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var torboxReceived = false
        var torboxFailed = false
        var tb7Received = false
        var tb7Failed = false
        var tb7TooOld = false
        var tb7Rejected = false
        val changed get() = added.isNotEmpty() || updated.isNotEmpty() || disabled.isNotEmpty() || enabled.isNotEmpty() || removed.isNotEmpty() // removed: log only, not in message()

        fun message(): String = buildString {
            val parts = mutableListOf<String>()
            if (added.isNotEmpty()) parts += "nowe: " + added.joinToString(", ")
            if (updated.isNotEmpty()) parts += "zaktualizowane: " + updated.joinToString(", ")
            if (disabled.isNotEmpty()) parts += "wyłączone: " + disabled.joinToString(", ")
            if (enabled.isNotEmpty()) parts += "włączone: " + enabled.joinToString(", ")
            if (unchanged > 0) parts += "bez zmian: $unchanged"
            append("Zsynchronizowano z kontem Cineo")
            if (parts.isNotEmpty()) append(": ").append(parts.joinToString("  ·  "))
            if (manual.isNotEmpty()) append("\nPominięte (zainstalowane ręcznie): ").append(manual.joinToString(", "))
            if (errors.isNotEmpty()) append("\nBłędy: ").append(errors.joinToString("; "))
            if (torboxReceived) append("\nKlucz TorBox odebrany")
            if (torboxFailed) append("\nNie udało się zapisać klucza, wyślij go ponownie ze strony")
            if (tb7Received && !tb7Rejected) append("\nDane ${Tb7.store.serviceName().lowercase()} odebrane")
            if (tb7Rejected) append("\n").append(tb7RejectedMessage(Tb7.store.serviceName())).append(", wyślij je ponownie ze strony")
            if (tb7TooOld) append("\nZaktualizuj aplikację")
            if (tb7Failed) append("\nNie udało się zapisać danych ${Tb7.store.serviceName().lowercase()}, wyślij je ponownie ze strony")
        }
    }

    private suspend fun doSync(context: Context): Report {
        val paths = ProviderPaths(context.filesDir)
        val token = SecretStore.get(TOKEN) ?: throw SessionLost()
        val (code, body) = withContext(Dispatchers.IO) {
            call(Request.Builder().url("$serverUrl/api/app/sync").header("Authorization", "Bearer $token").build())
        }
        if (code == 401) throw SessionLost()
        if (code !in 200..299) error("Serwer odpowiedział HTTP $code")
        var list = parseSync(body)
        rememberView(paths, list)

        val report = Report().also { it.errors += list.skipped }
        if (list.torboxPending) {
            // first: the server deletes the key on delivery, so nothing else in this sync may get in the way
            when (withContext(Dispatchers.IO) { TorBoxHandoff.receive(serverUrl, token, TorBox.keys) { call(it) } }) {
                HandoffOutcome.Saved -> { TorBox.reloadFromStore(); report.torboxReceived = true }
                HandoffOutcome.SaveFailed -> report.torboxFailed = true
                HandoffOutcome.Empty, HandoffOutcome.Retry, HandoffOutcome.AppTooOld -> Unit // nothing lost: asked again at the next sync
            }
        }
        if (list.tb7Pending) {
            // same rule as TorBox: the server deletes the login on delivery, so this goes before anything else can fail
            when (withContext(Dispatchers.IO) { Tb7Handoff.receive(serverUrl, token, Tb7.store) { call(it) } }) {
                HandoffOutcome.Saved -> {
                    report.tb7Received = true
                    withContext(Dispatchers.IO) { Tb7.ensurePluginFile(paths) } // only when the file is missing; silent on network errors
                    // ONE login attempt through the plugin, no retry; a refusal is remembered so nothing tries again by itself
                    val check = runCatching { Tb7.checkLogin(paths, PythonRuntime.get().getModule("runner")) }.getOrElse { if (it is CancellationException) throw it; Tb7LoginCheck.Unavailable }
                    if (check == Tb7LoginCheck.Rejected) { Tb7.store.markRejected(true); report.tb7Rejected = true }
                    // the account lists tb7 only after delivery: ask again so the plugin is placed and shown in this same sync
                    runCatching {
                        val (c2, b2) = withContext(Dispatchers.IO) { call(Request.Builder().url("$serverUrl/api/app/sync").header("Authorization", "Bearer $token").build()) }
                        if (c2 in 200..299) { list = parseSync(b2); rememberView(paths, list); report.errors += list.skipped.filter { it !in report.errors } }
                    }.onFailure { if (it is CancellationException) throw it }
                }
                HandoffOutcome.SaveFailed -> report.tb7Failed = true
                HandoffOutcome.AppTooOld -> report.tb7TooOld = true
                HandoffOutcome.Empty, HandoffOutcome.Retry -> Unit
            }
        }
        val state = ProviderManager.installed(paths)
        val acct = AccountState.load(paths.accountFile)
        val current = linkedSetOf<String>()
        /** The token goes only to the Cineo server; plugin files on other hosts are public. */
        fun headers(url: String) = if (sameOrigin(url, serverUrl)) mapOf("Authorization" to "Bearer $token") else emptyMap()

        /** One file; the decision itself is [placePlugin] (unit-tested). */
        suspend fun place(fname: String, label: String, url: String, sha: String?, version: Int, library: Boolean, marker: String) {
            val existed = File(paths.externalDir, fname).isFile
            val outcome = placePlugin(
                state, existed, fname, sha, version, marker,
                download = { ProviderManager.download(url, 512 * 1024, headers(url)) },
                install = { bytes -> callRunner("install_provider_from_text", fname, String(bytes, Charsets.UTF_8), paths.externalDir.absolutePath).orThrow() },
            )
            val shown = if (version > 0) "$label v$version" else label
            when (outcome) {
                PlaceOutcome.Manual -> { report.manual += label; return }
                PlaceOutcome.Unchanged -> report.unchanged++
                PlaceOutcome.Added -> report.added += shown
                PlaceOutcome.Updated -> report.updated += shown
            }
            if (!library) current += fname
        }
        suspend fun guarded(label: String, block: suspend () -> Unit) {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (t: Throwable) { report.errors += "$label: " + t.safeMessage() }
        }

        for (p in list.providers) guarded(p.name) {
            // tb7: the server sends it once the account has received a login, but it is placed only with a login HERE
            if (p.id == TB7_PLUGIN_ID && !tb7Allowed(Tb7.configured())) return@guarded
            requireHttps(p.url)
            place(pluginFileName(p.url)!!, p.name, p.url, p.sha256, p.version, p.library, ACCOUNT_REPO)
        }
        val repoLinks = mutableListOf<SyncOwn>()
        for (o in list.own) {
            if (o.kind == "file") guarded(o.filename ?: o.id) {
                requireHttps(o.url)
                place(o.filename!!, o.filename, o.url, o.sha256, 0, false, ACCOUNT_REPO)
            } else if (pluginFileName(o.url) != null) guarded(o.url) {
                requireHttps(o.url)
                place(pluginFileName(o.url)!!, pluginFileName(o.url)!!, o.url, null, 0, false, o.url)
            } else repoLinks += o
        }
        ProviderManager.saveInstalled(paths, state)
        // repo.json links go through the regular repository installer (it keeps its own state file, so after ours is saved)
        for (o in repoLinks) guarded(o.url) {
            val before = ProviderManager.installed(paths)
            val touched = linkedSetOf<String>()
            try { ProviderManager.installRepoQuiet(paths, o.url, touched) } finally { current += touched }
            val after = ProviderManager.installed(paths)
            for (f in touched) {
                val name = f.removeSuffix(".py")
                val v = after.optJSONObject(f)?.optInt("version", 0) ?: 0
                val shown = if (v > 0) "$name v$v" else name
                when {
                    before.optJSONObject(f) == null -> report.added += shown
                    before.optJSONObject(f)?.optString("sha256") != after.optJSONObject(f)?.optString("sha256") -> report.updated += shown
                    else -> report.unchanged++
                }
            }
        }

        // tb7 installed without a login (e.g. the login was dropped on logout): off the list, the saved login is untouched
        try { if (Tb7.removeIfUnconfigured(paths)) report.removed += "tb7" }
        catch (e: CancellationException) { throw e } catch (t: Throwable) { report.errors += "tb7: " + t.safeMessage() }
        // providers removed from the SERVER are deleted (file, switch state, saved login); see planAccountPrune for the safeguards
        val gone = pruneRemovedFromServer(paths, list, current, report)
        // what the account no longer provides but the server still has (the user switched it off, or removed its package)
        // is only SWITCHED OFF, and only after a clean sync
        val plan = planSync(acct.managed - gone, acct.disabledBySync - gone, current, applyRemovals = report.errors.isEmpty(), exempt = setOf("$TORBOX_PLUGIN_ID.py"))
        val names = plan.toDisable + plan.toEnable
        if (names.isNotEmpty()) {
            val infos = ProviderManager.list(paths)
            for (n in plan.toDisable) infos.firstOrNull { it.filename == n }?.let { ProviderManager.setEnabled(paths, it.id, false); report.disabled += it.name.removeSuffix("_provider") }
            for (n in plan.toEnable) infos.firstOrNull { it.filename == n }?.let { ProviderManager.setEnabled(paths, it.id, true); report.enabled += it.name.removeSuffix("_provider") }
        }
        val torboxOff = list.disabled.any { isTorBoxPlugin(it.filename) } // the account explicitly switched TorBox off (not merely silent about it)
        AccountState(plan.managed, plan.disabledBySync, System.currentTimeMillis(), torboxOff).save(paths.accountFile)
        TorBox.applyPluginRule() // the key rule has the last word: install / switch the TorBox plugin after the sync
        Log.d(PythonBridge.TAG, "CineoAccount.sync -> added=${report.added.size} updated=${report.updated.size} unchanged=${report.unchanged} " +
            "disabled=${report.disabled.size} enabled=${report.enabled.size} removed=${report.removed} manual=${report.manual.size} errors=${report.errors.size}")
        return report
    }
}

/** What the account manages here (file names), what an earlier sync switched off, and when it last ran. */
class AccountState(val managed: Set<String>, val disabledBySync: Set<String>, val lastSync: Long, val torboxDisabled: Boolean = false) {
    fun save(f: File) = f.writeTextAtomic(
        JSONObject().put("managed", JSONArray(managed.toList())).put("disabled_by_sync", JSONArray(disabledBySync.toList())).put("last_sync", lastSync).put("torbox_disabled", torboxDisabled).toString(1),
    )

    companion object {
        fun load(f: File): AccountState = runCatching {
            val o = JSONObject(f.readText())
            fun set(k: String) = o.optJSONArray(k)?.let { a -> List(a.length()) { a.getString(it) }.toSet() } ?: emptySet()
            AccountState(set("managed"), set("disabled_by_sync"), o.optLong("last_sync", 0L), o.optBoolean("torbox_disabled", false))
        }.getOrDefault(AccountState(emptySet(), emptySet(), 0L))
    }
}
