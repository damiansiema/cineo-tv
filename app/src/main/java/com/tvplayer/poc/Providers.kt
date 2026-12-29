package com.tvplayer.poc

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

data class ProviderInfo(
    val id: String,
    val name: String,
    val type: String, // "builtin" | "external"
    val filename: String,
    val enabled: Boolean,
    val requiresConfig: Boolean = false, // gear icon: has settings (declared by the plugin via CREDENTIALS / CREDENTIALS_FILE)
    /** Logs in to its service (login + password fields), so "wymaga zalogowania" while none is saved. Settings only
     *  (e.g. a domain choice) = gear without the note. An older runner without the field: as before (= requiresConfig). */
    val requiresLogin: Boolean = requiresConfig,
)

class ProviderPaths(filesDir: File) {
    val externalDir = File(filesDir, "providers").also { it.mkdirs() }
    val configFile = File(filesDir, "providers_config.json")
    val credentialsFile = File(filesDir, "provider_credentials.json")
    /** What the last account sync said about the account's providers (see [AccountView]). */
    val accountViewFile = File(filesDir, "account_view.json")
    /** Added repository URLs (`{"repos": [...]}`), used by "Aktualizuj". */
    val reposFile = File(filesDir, "providers_repos.json")
    /** What is installed from repositories: `{"<file>.py": {"version": 3, "sha256": "...", "repo": "https://..."}}`. */
    val installedFile = File(filesDir, "providers_installed.json")
    /** What the Cineo account manages on this device (see AccountSync.kt): `{"managed": [...], "disabled_by_sync": [...]}`. */
    val accountFile = File(filesDir, "providers_account.json")
}

/** Writes through a temp file and a rename, so a reader never sees a half-written file. */
internal fun File.writeTextAtomic(text: String) {
    val tmp = File(path + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        writeText(text)
        tmp.delete()
    }
}

internal fun sha256Hex(bytes: ByteArray): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/**
 * Only https: over plain http anyone on the network path (Wi-Fi, router, ISP) could swap the plugin code.
 * One exception, for DEBUG builds only: plain http to the host of the Cineo dev server ([serverUrl], e.g.
 * `http://10.0.2.2:8788` for the emulator). In release builds [debug] is false, so http is never accepted.
 */
internal fun isUrlAllowed(url: String, debug: Boolean, serverUrl: String): Boolean {
    val u = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
    val host = u.host?.takeIf { it.isNotEmpty() } ?: return false
    when (u.scheme?.lowercase()) {
        "https" -> return true
        "http" -> {
            if (!debug) return false
            val s = runCatching { java.net.URI(serverUrl.trim()) }.getOrNull() ?: return false
            if (!s.scheme.equals("http", ignoreCase = true)) return false
            val sh = s.host ?: return false
            return host.equals(sh, ignoreCase = true) && (if (u.port < 0) 80 else u.port) == (if (s.port < 0) 80 else s.port)
        }
        else -> return false
    }
}

internal fun requireHttps(url: String) {
    if (!isUrlAllowed(url, BuildConfig.DEBUG, BuildConfig.CINEO_SERVER_URL)) error("Dozwolone są tylko adresy https:// ($url)")
}

internal suspend fun callRunner(fn: String, vararg args: Any?): JSONObject = withContext(Dispatchers.IO) {
    JSONObject(PythonRuntime.get().getModule("runner").callAttr(fn, *args).toString())
}

internal fun JSONObject.orThrow(): JSONObject {
    if (!optBoolean("ok")) error(optString("error", "unknown error") + optString("traceback").let { if (it.isBlank()) "" else "\n$it" })
    return this
}

/** Reads at most [limit] bytes (InputStream.readNBytes needs API 33+; this works on every Android). */
internal fun java.io.InputStream.readUpTo(limit: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8 * 1024)
    var total = 0L
    while (total < limit) {
        val n = read(buf, 0, minOf(buf.size.toLong(), limit - total).toInt())
        if (n < 0) break
        out.write(buf, 0, n)
        total += n
    }
    return out.toByteArray()
}

/** Plugins that make no sense without the user's own login: skipped by "install repository" / "update"; the account sync (or a login sent from the website) brings them. */
internal val ACCOUNT_ONLY_PLUGINS = setOf(TB7_PLUGIN_ID)

object ProviderManager {
    suspend fun list(p: ProviderPaths): List<ProviderInfo> {
        val arr = callRunner("list_providers", p.externalDir.absolutePath, p.configFile.absolutePath).orThrow().getJSONArray("providers")
        val list = List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ProviderInfo(o.getString("id"), o.getString("name"), o.getString("type"), o.getString("filename"), o.getBoolean("enabled"), o.optBoolean("requires_config", false),
                o.optBoolean("requires_login", o.optBoolean("requires_config", false)))
        }
        Log.d("TVPlayer", "ProviderManager.list -> " + list.joinToString { "${it.id}=${if (it.enabled) "ON" else "off"}" })
        return list
    }

    suspend fun setEnabled(p: ProviderPaths, id: String, enabled: Boolean) {
        Log.d("TVPlayer", "ProviderManager.setEnabled id='$id' enabled=$enabled config=${p.configFile.absolutePath}")
        callRunner("set_provider_enabled", id, enabled, p.configFile.absolutePath).orThrow()
        Log.d("TVPlayer", "ProviderManager.setEnabled saved; config now: ${p.configFile.readText()}")
    }

    /**
     * Short domain / URL typed with the remote -> full URL: trim, add https://, add /repo.json unless it ends in .json / .py.
     * An explicit http:// is kept as typed, so that [install] can reject it with a clear message.
     */
    fun normalizeUrl(input: String): String {
        var u = input.trim()
        if (u.isEmpty()) return u
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) u = "https://$u"
        u = u.trimEnd('/')
        val lower = u.lowercase()
        if (!lower.endsWith(".json") && !lower.endsWith(".py")) u += "/repo.json"
        return u
    }

    /**
     * Installs from a repo.json manifest (all listed .py files) or from a direct .py link.
     * Returns a message for the user; throws when nothing could be installed.
     */
    suspend fun install(p: ProviderPaths, input: String): String {
        val url = normalizeUrl(input)
        requireHttps(url)
        if (!url.lowercase().endsWith(".json")) {
            return "Zainstalowano: " + callRunner("install_provider_from_url", url, p.externalDir.absolutePath).orThrow().getString("filename")
        }
        val msg = installRepo(p, url).text
        saveRepo(p, url)
        return msg
    }

    /** Installs ONLY the plugin with manifest id [id] from [repoUrl] (same safeguards as a full install: https, size limit, sha256, compile). */
    internal suspend fun installOne(p: ProviderPaths, repoUrl: String, id: String): String {
        requireHttps(repoUrl)
        return installRepo(p, repoUrl, null, id).text
    }

    /** Installs a repo.json for the Cineo account sync: like [install] but not remembered in the saved repositories; [touched] gets the file names. */
    internal suspend fun installRepoQuiet(p: ProviderPaths, repoUrl: String, touched: MutableSet<String>): String {
        requireHttps(repoUrl)
        return installRepo(p, repoUrl, touched).text
    }

    /**
     * Checks every saved repository: installs what is new or changed (new `version`, new `sha256`, or - for repositories
     * without versions - different file content) and DELETES the files from that repository it no longer lists (see
     * [planRepoPrune]). Files added by hand are never deleted. Returns the short summary for the Settings screen;
     * [clean] = no errors (the "!" badge can go).
     */
    suspend fun update(p: ProviderPaths): Pair<String, Boolean> {
        val repos = repos(p)
        if (repos.isEmpty()) error("Brak zapisanych repozytoriów. Wybierz „Zainstaluj domyślne repozytorium”.")
        var added = 0; var updated = 0
        val removed = mutableListOf<String>()
        val errors = mutableListOf<String>()
        for (r in repos) {
            try {
                val res = installRepo(p, r)
                added += res.added; updated += res.updated; removed += res.removed; errors += res.errors
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Throwable) { errors += "${LogMask.mask(r)}: ${e.safeMessage()}" }
        }
        // tb7 without a login (e.g. left from the account): off the list
        try { if (Tb7.removeIfUnconfigured(p)) removed += shortProviderName("$TB7_PLUGIN_ID.py") }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (t: Throwable) { errors += "tb7: " + t.safeMessage() }
        return updateSummary(added, updated, removed, errors) to errors.isEmpty()
    }

    /** What one repository install / update did ([text]: the long report used by "Zainstaluj"). */
    internal class RepoResult(val text: String, val added: Int, val updated: Int, val removed: List<String>, val errors: List<String>)

    fun repos(p: ProviderPaths): List<String> = runCatching {
        val a = JSONObject(p.reposFile.readText()).getJSONArray("repos")
        List(a.length()) { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun saveRepo(p: ProviderPaths, url: String) {
        val all = (repos(p) + url).distinct()
        p.reposFile.writeTextAtomic(JSONObject().put("repos", org.json.JSONArray(all)).toString())
    }

    internal fun installed(p: ProviderPaths): JSONObject =
        runCatching { JSONObject(p.installedFile.readText()) }.getOrDefault(JSONObject())

    internal fun saveInstalled(p: ProviderPaths, o: JSONObject) = p.installedFile.writeTextAtomic(o.toString(1))

    internal suspend fun download(url: String, maxBytes: Long, headers: Map<String, String> = emptyMap()): ByteArray = withContext(Dispatchers.IO) {
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", "TvPlayerPoc/1.0").header("Cache-Control", "no-cache")
            .apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code} dla $url")
            val body = r.body ?: error("Pusta odpowiedź: $url")
            val bytes = body.byteStream().readUpTo(maxBytes + 1)
            if (bytes.size > maxBytes) error("Plik za duży: $url")
            bytes
        }
    }

    /**
     * Installs the providers listed in [repoUrl]. Per entry (all optional except `url`):
     *  - `sha256`: hex SHA-256 of the file; a mismatch rejects the file (guards against a swapped file on another host),
     *  - `version`: when equal to the installed one (and sha256 unchanged), the file is not downloaded again.
     * A file name already installed from a DIFFERENT repository is not overwritten (name clash).
     */
    private suspend fun installRepo(p: ProviderPaths, repoUrl: String, touched: MutableSet<String>? = null, only: String? = null): RepoResult {
        val manifest = JSONObject(String(download(repoUrl, 256 * 1024), Charsets.UTF_8))
        val arr = manifest.optJSONArray("providers") ?: error("repo.json bez listy \"providers\"")
        val name = manifest.optString("name", repoUrl)
        val state = installed(p)
        val savedRepos = repos(p).toSet() - repoUrl
        val added = mutableListOf<String>()
        val updated = mutableListOf<String>()
        var unchanged = 0
        val warnings = mutableListOf<String>()
        val errors = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (only != null && o.optString("id") != only) continue // single-plugin install (TorBox, tb7)
            // needs the user's own login: arrives through the account, never from a bulk install; a bulk update only
            // updates it when it is already installed AND configured (see bulkTakes)
            if (only == null && !bulkTakes(o.optString("id"), File(p.externalDir, "${o.optString("id")}.py").isFile, Tb7.configured())) continue
            val label = o.optString("name", o.optString("id", "#$i"))
            try {
                val file = java.net.URI(repoUrl).resolve(o.getString("url")) // absolute or relative to repo.json
                requireHttps(file.toString())
                val fname = file.path.substringAfterLast('/')
                val version = if (o.has("version")) o.optInt("version", -1) else -1
                val expectedSha = o.optString("sha256").trim().lowercase()
                val prev = state.optJSONObject(fname)
                val target = File(p.externalDir, fname)
                val existedBefore = target.isFile

                // signed out, a file the account installed is taken over by the repository (the account no longer manages it)
                val adopt = prev?.optString("repo") == ACCOUNT_REPO_MARKER && !CineoAccount.signedIn
                // owned by another SAVED repository (the same provider listed in two of them): that one keeps it, quietly
                if (prev != null && prev.optString("repo") != repoUrl && existedBefore && !adopt && prev.optString("repo") in savedRepos) continue
                if (prev != null && prev.optString("repo") != repoUrl && existedBefore && !adopt) {
                    error("plik $fname jest już zainstalowany z innego repozytorium (${prev.optString("repo")})")
                }
                if (prev != null && existedBefore && version >= 0 && prev.optInt("version", -2) == version &&
                    (expectedSha.isEmpty() || expectedSha == prev.optString("sha256"))
                ) { unchanged++; touched?.add(fname); if (adopt) state.put(fname, prev.put("repo", repoUrl)); continue }

                val bytes = download(file.toString(), 512 * 1024)
                val sha = sha256Hex(bytes)
                if (expectedSha.isNotEmpty() && expectedSha != sha) {
                    error("suma sha256 się nie zgadza - plik odrzucony (oczekiwano ${expectedSha.take(12)}…, jest ${sha.take(12)}…)")
                }
                if (prev != null && existedBefore && prev.optString("sha256") == sha) { unchanged++; touched?.add(fname); if (adopt) state.put(fname, prev.put("repo", repoUrl)); continue }

                callRunner("install_provider_from_text", fname, String(bytes, Charsets.UTF_8), p.externalDir.absolutePath).orThrow()
                state.put(fname, JSONObject().put("version", version).put("sha256", sha).put("repo", repoUrl))
                touched?.add(fname)
                when {
                    prev == null || !existedBefore -> added += "$label" + if (version >= 0) " v$version" else ""
                    else -> {
                        val from = prev.optInt("version", -1)
                        updated += "$label " + if (version >= 0 && from >= 0) "v$from → v$version" else "(nowa treść)"
                        if (version >= 0 && version == from) warnings += "$label zmienił się bez podbicia wersji"
                    }
                }
            } catch (t: kotlinx.coroutines.CancellationException) { throw t
            } catch (t: Throwable) { errors += "$label: " + t.safeMessage() }
        }
        saveInstalled(p, state)
        // a full install / update of a saved repository also removes what it no longer lists (never a single-plugin
        // install, never the account's quiet repo links, never files added by hand: those have no entry for this repo)
        val removed = mutableListOf<String>()
        if (only == null && touched == null) {
            val plan = planRepoPrune(installedFrom(state, repoUrl) { File(p.externalDir, it).isFile }, manifestFiles(manifest, repoUrl))
            plan.blocked?.let { Log.w("TVPlayer", "ProviderManager.installRepo: nie usuwam ($it)") }
            for (f in plan.delete) {
                try { delete(p, f); removed += shortProviderName(f) }
                catch (t: kotlinx.coroutines.CancellationException) { throw t }
                catch (t: Throwable) { errors += "${shortProviderName(f)}: " + t.safeMessage() }
            }
        }
        Log.d("TVPlayer", "ProviderManager.installRepo ${LogMask.mask(repoUrl)} -> added=$added updated=$updated unchanged=$unchanged removed=$removed warnings=$warnings errors=$errors")
        if (added.isEmpty() && updated.isEmpty() && unchanged == 0) {
            error("Nie zainstalowano żadnego dostawcy ($name): " + errors.joinToString("; "))
        }
        val text = buildString {
            append("$name: ")
            val parts = mutableListOf<String>()
            if (added.isNotEmpty()) parts += "nowe: " + added.joinToString(", ")
            if (updated.isNotEmpty()) parts += "zaktualizowane: " + updated.joinToString(", ")
            if (unchanged > 0) parts += "bez zmian: $unchanged"
            if (removed.isNotEmpty()) parts += "usunięte: " + removed.joinToString(", ")
            append(parts.joinToString("  ·  "))
            if (warnings.isNotEmpty()) append("\nUwaga: " + warnings.joinToString("; "))
            if (errors.isNotEmpty()) append("\nBłędy: " + errors.joinToString("; "))
        }
        return RepoResult(text, added.size, updated.size, removed, errors)
    }

    /** Deletes the file and forgets everything about it: "disabled" flag, stored login/password, installed version. */
    suspend fun delete(p: ProviderPaths, filename: String) {
        callRunner(
            "delete_provider", filename, p.externalDir.absolutePath,
            p.configFile.absolutePath, p.credentialsFile.absolutePath,
        ).orThrow()
        val state = installed(p)
        if (state.has(filename)) { state.remove(filename); saveInstalled(p, state) }
    }

    /** External ids are "ext:<file>", but modules look their credentials up under the bare module name. */
    private fun credKey(id: String) = id.removePrefix("ext:")

    data class Credentials(val login: String, val passwordSet: Boolean)

    suspend fun getCredentials(p: ProviderPaths, id: String): Credentials {
        if (credKey(id) == TORBOX_PLUGIN_ID) return Credentials("", TorBox.apiKey.isNotBlank()) // the key lives in the encrypted store
        if (credKey(id) == TB7_PLUGIN_ID) return Credentials(Tb7.store.login(), Tb7.store.hasPassword()) // encrypted store, never the plaintext file
        val o = callRunner("get_provider_credentials", credKey(id), p.credentialsFile.absolutePath).orThrow()
        val c = o.getJSONObject("credentials")
        return Credentials(c.optString("login"), c.optBoolean("password_set", false))
    }

    suspend fun saveCredentials(p: ProviderPaths, id: String, login: String, password: String) {
        if (credKey(id) == TORBOX_PLUGIN_ID) { // never into provider_credentials.json (plaintext)
            TorBox.saveKey(password.ifBlank { login })
            return
        }
        if (credKey(id) == TB7_PLUGIN_ID) { // encrypted store; the plugin gets it in memory
            if (!Tb7.store.saveManual(login, password)) error("Nie udało się zapisać danych logowania")
            Log.d("TVPlayer", "ProviderManager.saveCredentials id='$id' (zaszyfrowane)")
            return
        }
        callRunner("set_provider_credentials", credKey(id), login, password, p.credentialsFile.absolutePath).orThrow()
        Log.d("TVPlayer", "ProviderManager.saveCredentials id='$id' login='${login.take(2)}…'")
    }
}
