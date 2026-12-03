package com.tvplayer.poc

import android.util.Log
import com.chaquo.python.Python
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
    val requiresConfig: Boolean = false, // gear icon: needs login/password (declared by the plugin via CREDENTIALS_FILE)
)

class ProviderPaths(filesDir: File) {
    val externalDir = File(filesDir, "providers").also { it.mkdirs() }
    val configFile = File(filesDir, "providers_config.json")
    val credentialsFile = File(filesDir, "provider_credentials.json")
    /** Added repository URLs (`{"repos": [...]}`), used by "Aktualizuj". */
    val reposFile = File(filesDir, "providers_repos.json")
}

private suspend fun callRunner(fn: String, vararg args: Any?): JSONObject = withContext(Dispatchers.IO) {
    JSONObject(Python.getInstance().getModule("runner").callAttr(fn, *args).toString())
}

private fun JSONObject.orThrow(): JSONObject {
    if (!optBoolean("ok")) error(optString("error", "unknown error") + optString("traceback").let { if (it.isBlank()) "" else "\n$it" })
    return this
}

/** Reads at most [limit] bytes (InputStream.readNBytes needs API 33+; this works on every Android). */
private fun java.io.InputStream.readUpTo(limit: Long): ByteArray {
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

object ProviderManager {
    suspend fun list(p: ProviderPaths): List<ProviderInfo> {
        val arr = callRunner("list_providers", p.externalDir.absolutePath, p.configFile.absolutePath).orThrow().getJSONArray("providers")
        val list = List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            ProviderInfo(o.getString("id"), o.getString("name"), o.getString("type"), o.getString("filename"), o.getBoolean("enabled"), o.optBoolean("requires_config", false))
        }
        Log.d("TVPlayer", "ProviderManager.list -> " + list.joinToString { "${it.id}=${if (it.enabled) "ON" else "off"}" })
        return list
    }

    suspend fun setEnabled(p: ProviderPaths, id: String, enabled: Boolean) {
        Log.d("TVPlayer", "ProviderManager.setEnabled id='$id' enabled=$enabled config=${p.configFile.absolutePath}")
        callRunner("set_provider_enabled", id, enabled, p.configFile.absolutePath).orThrow()
        Log.d("TVPlayer", "ProviderManager.setEnabled saved; config now: ${p.configFile.readText()}")
    }

    /** Short domain / URL typed with the remote -> full URL: trim, add https://, add /repo.json unless it ends in .json / .py. */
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
        if (!url.lowercase().endsWith(".json")) {
            return "Zainstalowano: " + callRunner("install_provider_from_url", url, p.externalDir.absolutePath).orThrow().getString("filename")
        }
        val msg = installRepo(p, url)
        saveRepo(p, url)
        return msg
    }

    /** Re-downloads every saved repository (overwrites the .py files with the newest versions). */
    suspend fun update(p: ProviderPaths): String {
        val repos = repos(p)
        if (repos.isEmpty()) error("Brak zapisanych repozytoriów")
        val lines = mutableListOf<String>()
        for (r in repos) {
            try { lines += installRepo(p, r) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { lines += "$r: ${(e.message ?: e.toString()).lines().first()}" }
        }
        return lines.joinToString("\n")
    }

    fun repos(p: ProviderPaths): List<String> = runCatching {
        val a = JSONObject(p.reposFile.readText()).getJSONArray("repos")
        List(a.length()) { a.getString(it) }
    }.getOrDefault(emptyList())

    private fun saveRepo(p: ProviderPaths, url: String) {
        val all = (repos(p) + url).distinct()
        val tmp = File(p.reposFile.path + ".tmp")
        tmp.writeText(JSONObject().put("repos", org.json.JSONArray(all)).toString())
        tmp.renameTo(p.reposFile)
    }

    private suspend fun download(url: String, maxBytes: Long): String = withContext(Dispatchers.IO) {
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", "TvPlayerPoc/1.0").header("Cache-Control", "no-cache").build()
        Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code} dla $url")
            val body = r.body ?: error("Pusta odpowiedź: $url")
            val bytes = body.byteStream().readUpTo(maxBytes + 1)
            if (bytes.size > maxBytes) error("Plik za duży: $url")
            String(bytes, Charsets.UTF_8)
        }
    }

    private suspend fun installRepo(p: ProviderPaths, repoUrl: String): String {
        val manifest = JSONObject(download(repoUrl, 256 * 1024))
        val arr = manifest.optJSONArray("providers") ?: error("repo.json bez listy \"providers\"")
        val name = manifest.optString("name", repoUrl)
        var ok = 0
        val errors = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val label = o.optString("name", o.optString("id", "#$i"))
            try {
                val file = java.net.URI(repoUrl).resolve(o.getString("url")) // absolute or relative to repo.json
                if (file.scheme != "http" && file.scheme != "https") error("niedozwolony adres")
                val src = download(file.toString(), 512 * 1024)
                callRunner("install_provider_from_text", file.path.substringAfterLast('/'), src, p.externalDir.absolutePath).orThrow()
                ok++
            } catch (t: kotlinx.coroutines.CancellationException) { throw t
            } catch (t: Throwable) { errors += "$label: " + (t.message ?: t.toString()).lines().first() }
        }
        Log.d("TVPlayer", "ProviderManager.installRepo $repoUrl -> $ok/${arr.length()} errors=$errors")
        if (ok == 0) error("Nie zainstalowano żadnego dostawcy ($name): " + errors.joinToString("; "))
        return "$name: zainstalowano $ok z ${arr.length()}" + if (errors.isEmpty()) "" else " (błędy: ${errors.joinToString("; ")})"
    }

    suspend fun delete(p: ProviderPaths, filename: String) {
        callRunner("delete_provider", filename, p.externalDir.absolutePath).orThrow()
    }

    /** External ids are "ext:<file>", but modules look their credentials up under the bare module name. */
    private fun credKey(id: String) = id.removePrefix("ext:")

    data class Credentials(val login: String, val passwordSet: Boolean)

    suspend fun getCredentials(p: ProviderPaths, id: String): Credentials {
        val o = callRunner("get_provider_credentials", credKey(id), p.credentialsFile.absolutePath).orThrow()
        val c = o.getJSONObject("credentials")
        return Credentials(c.optString("login"), c.optBoolean("password_set", false))
    }

    suspend fun saveCredentials(p: ProviderPaths, id: String, login: String, password: String) {
        callRunner("set_provider_credentials", credKey(id), login, password, p.credentialsFile.absolutePath).orThrow()
        Log.d("TVPlayer", "ProviderManager.saveCredentials id='$id' login='${login.take(2)}…'")
    }
}
