package com.tvplayer.poc

import android.content.Context
import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONObject

/** Id (module name) of the tb7 plugin; its credentials are looked up under this name. */
const val TB7_PLUGIN_ID = "tb7_provider"

/** Only these two domains are accepted from the server; anything else (or nothing) means tb7.pl. */
const val TB7_DEFAULT_DOMAIN = "tb7.pl"
internal val TB7_DOMAINS = setOf("tb7.pl", "xt7.pl")
internal fun sanitizeTb7Domain(raw: String?): String = raw?.trim()?.lowercase()?.takeIf { it in TB7_DOMAINS } ?: TB7_DEFAULT_DOMAIN

/** Name of the service for the screen: "XT7" for xt7.pl, "TB7" for tb7.pl, no domain or an unknown one. Display only. */
fun tb7ServiceName(domain: String?): String = if (sanitizeTb7Domain(domain) == "xt7.pl") "XT7" else "TB7"

data class Tb7Credentials(val login: String, val password: String, val domain: String = TB7_DEFAULT_DOMAIN) {
    /** Never prints the login or the password (a stray log line or string template must not leak them). */
    override fun toString() = "Tb7Credentials(***)"
}

/**
 * The tb7 login and password, encrypted in the [SecretVault] (never in provider_credentials.json, never logged).
 * [SOURCE] remembers how they got here: sent from the website ("handoff", removed when the Cineo account is logged out
 * or the device unlinked) or typed in the provider settings (the user's own, stays). [REJECTED] is set after tb7 refused
 * the login once: the plugin then gets no credentials, so no further login attempts are made until new ones are saved
 * (tb7 may lock an account after repeated bad passwords).
 */
class Tb7Store(private val vault: SecretVault) {
    fun load(): Tb7Credentials? {
        val l = vault.get(LOGIN)?.takeIf { it.isNotBlank() } ?: return null
        val p = vault.get(PASSWORD)?.takeIf { it.isNotEmpty() } ?: return null
        return Tb7Credentials(l, p, sanitizeTb7Domain(vault.get(DOMAIN)))
    }
    fun hasPassword() = !vault.get(PASSWORD).isNullOrEmpty()
    fun login(): String = vault.get(LOGIN).orEmpty()
    /** Service name for texts on screen ("TB7" / "XT7"). */
    fun serviceName(): String = tb7ServiceName(vault.get(DOMAIN))
    val rejected: Boolean get() = vault.get(REJECTED) == "1"
    val fromAccount: Boolean get() = vault.get(SOURCE) == HANDOFF

    /** Typed in the provider settings. An empty [password] keeps the stored one; both empty clears everything. */
    fun saveManual(login: String, password: String): Boolean {
        if (login.isBlank() && password.isEmpty()) { clear(); return true }
        val pass = password.ifEmpty { vault.get(PASSWORD).orEmpty() }
        vault.put(LOGIN, login)
        vault.put(PASSWORD, pass)
        vault.remove(DOMAIN)
        vault.remove(SOURCE)
        vault.remove(REJECTED)
        return load() == Tb7Credentials(login, pass)
    }

    /** From the website. Strict: false (and nothing kept) when it cannot be stored encrypted. */
    fun saveHandoff(login: String, password: String, domain: String = TB7_DEFAULT_DOMAIN): Boolean {
        val ok = vault.putStrict(LOGIN, login) && vault.putStrict(PASSWORD, password) && vault.putStrict(DOMAIN, sanitizeTb7Domain(domain)) && vault.putStrict(SOURCE, HANDOFF)
        if (!ok) { clear(); return false }
        vault.remove(REJECTED)
        return true
    }

    fun markRejected(v: Boolean) { if (v) vault.put(REJECTED, "1") else vault.remove(REJECTED) }

    fun clear() { vault.remove(LOGIN); vault.remove(PASSWORD); vault.remove(DOMAIN); vault.remove(SOURCE); vault.remove(REJECTED) }

    /** Account logout / unlink: drops only what came from the website. True when something was removed. */
    fun clearHandoff(): Boolean {
        if (!fromAccount) return false
        val had = load() != null
        clear()
        return had
    }

    companion object {
        const val LOGIN = "tb7_login"
        const val PASSWORD = "tb7_password"
        const val DOMAIN = "tb7_domain"
        const val SOURCE = "tb7_source"
        const val REJECTED = "tb7_rejected"
        const val HANDOFF = "handoff"
    }
}

/** Receiving the login the user sent from the website (`GET /api/app/tb7/handoff`; the server keeps it 10 minutes for all devices). */
object Tb7Handoff {
    /** Tells the server this app understands xt7.pl; without it the server answers 426 for xt7 data and keeps it. */
    const val DOMAINS_HEADER = "X-Cineo-Tb7-Domains"

    /** [call] returns (HTTP code, body); it may throw on network errors. The body is never logged. */
    fun receive(serverUrl: String, deviceToken: String, store: Tb7Store, call: (Request) -> Pair<Int, String>): HandoffOutcome {
        val req = Request.Builder().url("${serverUrl.trimEnd('/')}/api/app/tb7/handoff").header("Authorization", "Bearer $deviceToken").header(DOMAINS_HEADER, "1").get().build()
        val (code, body) = try { call(req) } catch (e: CancellationException) { throw e } catch (_: Throwable) { return HandoffOutcome.Retry }
        return when (code) {
            204 -> HandoffOutcome.Empty
            200 -> {
                val c = parse(body) ?: return HandoffOutcome.SaveFailed
                // the server keeps the data 10 minutes for every device, so the same login arrives again on each sync in that
                // window: nothing new (no re-save, no second login attempt, a "rejected" mark and a typed-in login stay)
                if (sameTb7Login(store.load(), c)) return HandoffOutcome.Empty
                if (store.saveHandoff(c.login, c.password, c.domain)) HandoffOutcome.Saved else HandoffOutcome.SaveFailed
            }
            426 -> HandoffOutcome.AppTooOld
            else -> HandoffOutcome.Retry
        }
    }

    /** The password is kept exactly as sent (spaces can be part of it); only the login is trimmed. */
    internal fun parse(body: String): Tb7Credentials? = try {
        val o = JSONObject(body)
        val l = o.optString("login").trim()
        val p = o.optString("password")
        if (l.isEmpty() || p.isEmpty()) null else Tb7Credentials(l, p, sanitizeTb7Domain(o.optString("domain")))
    } catch (_: Exception) { null }
}

/** What the login check through the plugin said. */
enum class Tb7LoginCheck {
    /** tb7 accepted the login. */
    Ok,
    /** tb7 refused the login (or it was empty): show a message, do not retry. */
    Rejected,
    /** No answer (network, tb7 down): says nothing about the password; stay silent. */
    Unavailable,
}

internal fun parseLoginCheck(json: String): Tb7LoginCheck = try {
    val o = JSONObject(json)
    if (!o.optBoolean("ok")) Tb7LoginCheck.Unavailable
    else when (o.optString("result")) { "ok" -> Tb7LoginCheck.Ok; "rejected" -> Tb7LoginCheck.Rejected; else -> Tb7LoginCheck.Unavailable }
} catch (_: Exception) { Tb7LoginCheck.Unavailable }

/** Text for Settings after tb7 refused the login. */
const val TB7_REJECTED_MESSAGE = "tb7: logowanie nieudane, sprawdź login i hasło"
fun tb7RejectedMessage(name: String) = "${name.lowercase()}: logowanie nieudane, sprawdź login i hasło"

/** Pure part of "which credentials does the plugin get": none when tb7 already refused them. */
internal fun tb7RuntimeCredentials(store: Tb7Store, tmdbKey: String): Pair<Tb7Credentials, String>? {
    if (store.rejected) return null
    val c = store.load() ?: return null
    return c to tmdbKey
}

/** Result of [migrateLegacyTb7]: the new provider_credentials.json text (null = leave the file). */
data class LegacyTb7Migration(val credsJson: String?)

/** One-off move of a plaintext tb7 entry from provider_credentials.json into the encrypted store; the plaintext copy goes only once it is safe. */
fun migrateLegacyTb7(store: Tb7Store, credsJson: String?): LegacyTb7Migration {
    val creds = runCatching { credsJson?.let { JSONObject(it) } }.getOrNull()
    val entry = creds?.optJSONObject(TB7_PLUGIN_ID) ?: return LegacyTb7Migration(null)
    val l = entry.optString("login").trim()
    val p = entry.optString("password")
    if (store.load() == null && l.isNotEmpty() && p.isNotEmpty() && !store.saveManual(l, p)) return LegacyTb7Migration(null)
    return if (store.load() != null) LegacyTb7Migration(creds.apply { remove(TB7_PLUGIN_ID) }.toString(1)) else LegacyTb7Migration(null)
}

/** The tb7 login on this device, handed to runner.py in memory before each search / resolve. */
object Tb7 {
    internal val store = Tb7Store(SecretStore)
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        SecretStore.init(context)
        runCatching {
            val creds = ProviderPaths(context.filesDir).credentialsFile
            if (creds.isFile) migrateLegacyTb7(store, creds.readText()).credsJson?.let { creds.writeTextAtomic(it) }
        }
    }

    /** The key the app itself uses for TMDb (BuildConfig), or "" when this build has none. Never logged. */
    private fun tmdbKey(): String = BuildConfig.TMDB_TOKEN

    internal fun pushToPlugin(runner: com.chaquo.python.PyObject) {
        val r = tb7RuntimeCredentials(store, tmdbKey())
        if (r == null) runner.callAttr("set_runtime_credentials", TB7_PLUGIN_ID, "", "")
        else runner.callAttr("set_runtime_credentials", TB7_PLUGIN_ID, r.first.login, r.first.password, r.second, r.first.domain)
    }

    /** Account logout / device unlinked: forgets a login that came from the website. */
    fun dropHandoff() { store.clearHandoff() }

    /** One login attempt through the plugin (it reads the credentials pushed in memory). No retry. */
    suspend fun checkLogin(paths: ProviderPaths, runner: com.chaquo.python.PyObject): Tb7LoginCheck {
        pushToPlugin(runner)
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            parseLoginCheck(runner.callAttr("check_login", "ext:$TB7_PLUGIN_ID", paths.externalDir.absolutePath).toString())
        }
    }

    /** A tb7 / xt7 login is on this device (only its presence is checked; the login itself is never read here). */
    fun configured(): Boolean = store.hasPassword()

    /**
     * No login here: delete the plugin file (and its switch state) so it is not listed or run. The encrypted login store
     * is not touched; delete_provider only cleans the plaintext credentials file, where tb7 logins no longer live.
     */
    suspend fun removeIfUnconfigured(paths: ProviderPaths): Boolean {
        val installed = File(paths.externalDir, "$TB7_PLUGIN_ID.py").isFile
        if (!tb7ShouldRemove(installed, configured())) return false
        ProviderManager.delete(paths, "$TB7_PLUGIN_ID.py")
        Log.d(PythonBridge.TAG, "Tb7: wtyczka bez konfiguracji usunięta z listy")
        return true
    }

    /** Installs the plugin file from the public repository only when it is missing (this plugin only). Silent on network trouble. */
    fun ensurePluginFile(paths: ProviderPaths) {
        val file = File(paths.externalDir, "$TB7_PLUGIN_ID.py")
        if (file.isFile) return
        runCatching { runBlocking { ProviderManager.installOne(paths, TorBoxPlugin.PUBLIC_REPO, TB7_PLUGIN_ID) } }
            .onFailure { if (it is CancellationException) throw it; Log.d(PythonBridge.TAG, "Tb7: instalacja wtyczki nieudana (${it.javaClass.simpleName}), zrobi to synchronizacja") }
    }
}

/**
 * tb7 / xt7 rule: the plugin is installed, listed and run ONLY when a login is on this device (sent from the website, or
 * typed in the plugin's settings). The server keeps a "received" mark for the account, but the login on the device is
 * dropped on logout, so the server's word alone is not enough.
 */
internal fun tb7Allowed(configured: Boolean) = configured

/** A bulk install / update takes an account-only plugin (tb7) only to UPDATE it: already installed and configured. */
internal fun bulkTakes(id: String, installed: Boolean, configured: Boolean) = id !in ACCOUNT_ONLY_PLUGINS || (installed && configured)

/** The plugin file is here but there is no login: remove it from the list (the saved login, if any, is not touched). */
internal fun tb7ShouldRemove(installed: Boolean, configured: Boolean) = installed && !tb7Allowed(configured)

/** The login received again is the one already stored (domain compared after the same whitelist). */
internal fun sameTb7Login(stored: Tb7Credentials?, received: Tb7Credentials): Boolean =
    stored != null && stored == received.copy(domain = sanitizeTb7Domain(received.domain))

/**
 * Settings → Dostawcy hint: the account has received a tb7 / xt7 login (the sync offers the tb7 plugin) but there is
 * none on this device (e.g. after a logout, or a device that synced after the 10 minutes).
 */
internal fun showTb7Hint(signedIn: Boolean, offeredBySync: Boolean, configured: Boolean) = signedIn && offeredBySync && !configured
