package com.tvplayer.poc

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** The signed-in TorBox account, as shown on the Providers card and the TorBox screen. */
data class TorBoxAccount(val email: String, val plan: String, val expires: String)

/** One file inside a TorBox download. */
data class TorBoxFile(val id: Long, val name: String, val size: Long, val mime: String) {
    val isVideo: Boolean
        get() = mime.startsWith("video/") ||
            name.substringAfterLast('.', "").lowercase() in setOf("mp4", "mkv", "avi", "webm", "m4v", "mov", "ts", "m2ts", "wmv")
}

/** A torrent or web download on the user's own TorBox account. */
data class TorBoxItem(
    val id: Long,
    val kind: Kind,
    val name: String,
    val size: Long,
    /** 0..1 */
    val progress: Float,
    val ready: Boolean,
    val state: String,
    val files: List<TorBoxFile>,
) {
    enum class Kind { TORRENT, WEB }
    val videos: List<TorBoxFile> get() = files.filter { it.isVideo }.sortedBy { it.name.lowercase() }
}

/**
 * The user's own TorBox account (api.torbox.app): lists what is on it, gives a playable link for a file and deletes
 * downloads. Nothing is searched or added here: the app only plays what the user has put on the account.
 * The API key stays in the app's private preferences.
 */
/**
 * The language rules must never take the whole TorBox list down (1.8.0-beta: a pattern Android's regex rejects ->
 * ExceptionInInitializerError, then NoClassDefFoundError on every call). On any failure: null (the caller uses "ENG" /
 * not MULTi) and one log line per process, without file names or addresses.
 */
internal fun <T> safeLanguage(
    log: (String) -> Unit = { android.util.Log.w(PythonBridge.TAG, it) },
    block: () -> T,
): T? =
    try {
        block()
    } catch (e: Throwable) {
        if (!languageFailureLogged) {
            languageFailureLogged = true
            log("TorBox: language rules failed (${e.javaClass.simpleName}), label ENG")
        }
        null
    }

@Volatile internal var languageFailureLogged = false

object TorBox {
    private const val API = "https://api.torbox.app/v1/api"
    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null
    internal val keys = TorBoxKeyStore(SecretStore)

    var apiKey by mutableStateOf("")
        private set

    fun init(context: Context) {
        if (prefs != null) return
        SecretStore.init(context)
        appContext = context.applicationContext
        val p = context.getSharedPreferences("cineo_torbox", Context.MODE_PRIVATE).also { prefs = it }
        // one-off: plaintext copies (old preference, provider_credentials.json) move to the encrypted store and are deleted
        runCatching {
            val creds = ProviderPaths(context.filesDir).credentialsFile
            val m = migrateLegacyTorBox(keys, p.getString("api_key", null), creds.takeIf { it.isFile }?.readText())
            m.credsJson?.let { creds.writeTextAtomic(it) }
            if (m.clearPrefs) p.edit().remove("api_key").apply()
        }
        // if the encrypted store could not take it (broken Keystore), the old copy keeps the login working
        apiKey = keys.load() ?: p.getString("api_key", "") ?: ""
    }

    /** Re-applies [TorBoxPlugin] off the main thread (file edit only, no Python). */
    fun applyPluginRule() {
        val c = appContext ?: return
        kotlin.concurrent.thread(name = "torbox-plugin-rule", isDaemon = true) { TorBoxPlugin.apply(c) }
    }

    /** Typed / QR login: stored encrypted (the plaintext preference is gone). */
    fun saveKey(key: String) {
        apiKey = key.trim()
        if (apiKey.isEmpty()) keys.clear() else keys.saveManual(apiKey)
        prefs?.edit()?.remove("api_key")?.apply()
        account = null
        applyPluginRule()
    }

    /** True when the key came from the Cineo account (the website), not from this app's own TorBox login. */
    val keyFromAccount: Boolean get() = SecretStore.get(TorBoxKeyStore.SOURCE) == TorBoxKeyStore.HANDOFF

    /** The key was just stored by [TorBoxHandoff]: show it as the logged-in account. */
    fun reloadFromStore() {
        apiKey = keys.load().orEmpty()
        account = null
        applyPluginRule()
    }

    /** Cineo account logout / device unlinked: forgets a key that came from the website (not one typed or scanned here). */
    fun dropHandoffKey() {
        if (keys.clearHandoffKey()) { apiKey = ""; account = null; applyPluginRule() }
    }

    /** The plugin reads the key from memory (never from a file): handed to runner.py before each search / resolve. */
    internal fun pushToPlugin(runner: com.chaquo.python.PyObject) {
        // "Pokazuj źródła 4K" off: the plugin drops 4K before its own limits (the app filters too, for older plugins)
        runner.callAttr("set_runtime_credentials", TORBOX_PLUGIN_ID, "torbox", apiKey, "", "", torboxMaxQuality(AppSettings.showTorBox4k))
    }

    /** Forgets the key (the account itself is untouched). */
    fun logout() = saveKey("")

    /** Last read account details (null until [me] succeeds). */
    var account by mutableStateOf<TorBoxAccount?>(null)
        private set

    /** Checks a key before saving it: true when TorBox accepts it. */
    suspend fun validate(key: String): TorBoxAccount = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$API/user/me").header("Authorization", "Bearer ${key.trim()}").build()
        parseAccount(call(req).optJSONObject("data") ?: error("TorBox: brak danych konta."))
    }

    /** The account behind the saved key: e-mail, plan, paid-until. */
    suspend fun me(): TorBoxAccount = withContext(Dispatchers.IO) {
        parseAccount(get("/user/me").optJSONObject("data") ?: error("TorBox: brak danych konta."))
    }.also { account = it }

    private fun parseAccount(o: JSONObject) = TorBoxAccount(
        email = o.optString("email"),
        plan = when (o.optInt("plan", -1)) { 0 -> "Free"; 1 -> "Essential"; 2 -> "Pro"; 3 -> "Standard"; else -> "" },
        expires = o.optString("premium_expires_at").take(10),
    )

    private fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject {
        val url = "$API$path".toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val req = Request.Builder().url(url).header("Authorization", "Bearer $apiKey").build()
        return call(req)
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url("$API$path")
            .header("Authorization", "Bearer $apiKey")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return call(req)
    }

    private fun call(req: Request): JSONObject = Net.client.newCall(req).execute().use { r ->
        val text = r.body?.string().orEmpty()
        val o = runCatching { JSONObject(text) }.getOrNull()
        if (r.code == 401 || r.code == 403) error("Nieprawidłowy klucz API TorBox.")
        if (o == null) error("TorBox: błąd ${r.code}")
        if (!o.optBoolean("success", r.isSuccessful)) error(o.optString("detail").ifBlank { o.optString("error").ifBlank { "TorBox: błąd ${r.code}" } })
        o
    }

    /** Torrents and web downloads, newest first. */
    suspend fun list(): List<TorBoxItem> = withContext(Dispatchers.IO) {
        val torrents = get("/torrents/mylist", mapOf("bypass_cache" to "true")).optJSONArray("data")
        // web downloads may not be on every plan: an error there must not hide the torrents
        val web = runCatching { get("/webdl/mylist", mapOf("bypass_cache" to "true")).optJSONArray("data") }.getOrNull()
        (parse(torrents, TorBoxItem.Kind.TORRENT) + parse(web, TorBoxItem.Kind.WEB)).sortedByDescending { it.id }
    }

    private fun parse(arr: JSONArray?, kind: TorBoxItem.Kind): List<TorBoxItem> {
        if (arr == null) return emptyList()
        return List(arr.length()) { i -> arr.optJSONObject(i) }.filterNotNull().map { o ->
            val fa = o.optJSONArray("files")
            val files = if (fa == null) emptyList() else List(fa.length()) { j -> fa.optJSONObject(j) }.filterNotNull().map { f ->
                TorBoxFile(
                    id = f.optLong("id"),
                    name = f.optString("short_name").ifBlank { f.optString("name").substringAfterLast('/') },
                    size = f.optLong("size"),
                    mime = f.optString("mimetype"),
                )
            }
            TorBoxItem(
                id = o.optLong("id"),
                kind = kind,
                name = o.optString("name"),
                size = o.optLong("size"),
                progress = o.optDouble("progress", 0.0).toFloat().coerceIn(0f, 1f),
                ready = o.optBoolean("download_finished") || o.optBoolean("download_present"),
                state = o.optString("download_state"),
                files = files,
            )
        }
    }

    /** A direct (temporary) HTTPS link to one file, playable by the player. */
    suspend fun link(item: TorBoxItem, file: TorBoxFile): String = withContext(Dispatchers.IO) {
        val o = when (item.kind) {
            TorBoxItem.Kind.TORRENT -> get("/torrents/requestdl", mapOf("token" to apiKey, "torrent_id" to "${item.id}", "file_id" to "${file.id}"))
            TorBoxItem.Kind.WEB -> get("/webdl/requestdl", mapOf("token" to apiKey, "web_id" to "${item.id}", "file_id" to "${file.id}"))
        }
        o.optString("data").ifBlank { error("TorBox nie zwrócił linku.") }
    }

    const val PROVIDER_ID = "torbox"

    /**
     * Files on the user's own account that match this title (and season / episode), as sources next to the providers'.
     * Empty without a key. Nothing is searched outside the account.
     */
    suspend fun sourcesFor(m: Movie, season: Int?, episode: Int?): List<StreamSource> {
        if (apiKey.isBlank()) return emptyList()
        val titles = listOf(m.title, m.originalTitle).map(::norm).filter { it.length >= 2 }.distinct()
        if (titles.isEmpty()) return emptyList()
        val year = m.year.take(4).toIntOrNull()
        return list().filter { it.ready }.flatMap { item ->
            item.videos.filter { f -> matches("${item.name} ${f.name}", titles, year, m.isTv, season, episode) }.map { f ->
                StreamSource(
                    title = f.name,
                    url = "",
                    quality = qualityFromName(f.name).ifBlank { qualityFromName(item.name) },
                    // same rules as the plugins (cineresolvers.language_info): file name + the torrent's name
                    // (+ the Polish / original title and the original language from TMDb, like the plugins get them)
                    language = safeLanguage { SourceLanguage.label(f.name, item.name, m.title, m.originalTitle, m.originalLanguage) } ?: "ENG",
                    multiAudio = safeLanguage { SourceLanguage.multiAudio(f.name, item.name, m.title, m.originalTitle, m.originalLanguage) } ?: false,
                    headers = emptyMap(),
                    host = "Moje pliki · ${humanSize(f.size)}",
                    provider = "TorBox",
                    needsResolve = true,
                    resolveData = JSONObject().put("kind", item.kind.name).put("item", item.id).put("file", f.id).toString(),
                    providerId = PROVIDER_ID,
                )
            }
        }
    }

    /** The playable link for a TorBox source from [sourcesFor] (links are temporary, so asked for at play time). */
    suspend fun resolve(src: StreamSource): StreamSource {
        val o = JSONObject(src.resolveData)
        val item = TorBoxItem(o.getLong("item"), TorBoxItem.Kind.valueOf(o.getString("kind")), "", 0, 1f, true, "", emptyList())
        val url = link(item, TorBoxFile(o.getLong("file"), src.title, 0, ""))
        return src.copy(url = url, needsResolve = false)
    }

    private fun norm(s: String): String =
        s.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    internal fun matches(raw: String, titles: List<String>, year: Int?, tv: Boolean, season: Int?, episode: Int?): Boolean {
        val n = " ${norm(raw)} "
        if (titles.none { " $it " in n }) return false
        val se = Regex("s(\\d{1,2}) ?e(\\d{1,3})|(\\d{1,2})x(\\d{1,3})").find(n)
        if (tv) {
            if (season == null || episode == null) return true
            val (s, e) = se?.let { mr ->
                val g = mr.groupValues
                (g[1].ifBlank { g[3] }.toInt()) to (g[2].ifBlank { g[4] }.toInt())
            } ?: return false
            return s == season && e == episode
        }
        if (se != null) return false // an episode file is not the movie
        if (year != null) {
            val years = Regex("(?<![0-9])(19[0-9]{2}|20[0-9]{2})(?![0-9])").findAll(n).map { it.value.toInt() }.toList()
            if (years.isNotEmpty() && years.none { kotlin.math.abs(it - year) <= 1 }) return false
        }
        return true
    }

    /** Adds a link the user pasted: a magnet link as a torrent, anything else (https://…) as a web download. */
    suspend fun add(link: String) {
        val l = link.trim()
        withContext(Dispatchers.IO) {
            val (path, field) = if (l.startsWith("magnet:", ignoreCase = true)) "/torrents/createtorrent" to "magnet"
            else "/webdl/createwebdownload" to "link"
            val body = okhttp3.MultipartBody.Builder().setType(okhttp3.MultipartBody.FORM).addFormDataPart(field, l).build()
            call(Request.Builder().url("$API$path").header("Authorization", "Bearer $apiKey").post(body).build())
        }
    }

    suspend fun delete(item: TorBoxItem) {
        withContext(Dispatchers.IO) {
            when (item.kind) {
                TorBoxItem.Kind.TORRENT -> post("/torrents/controltorrent", JSONObject().put("torrent_id", item.id).put("operation", "delete"))
                TorBoxItem.Kind.WEB -> post("/webdl/controlwebdownload", JSONObject().put("webdl_id", item.id).put("operation", "delete"))
            }
        }
    }
}

/** "1,4 GB" / "700 MB". */
internal fun humanSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(java.util.Locale("pl"), "%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "${bytes shr 20} MB"
    else -> "${bytes shr 10} KB"
}

/** "2160p" / "1080p" / "720p" guessed from a file name (empty when unknown). */
internal fun qualityFromName(name: String): String {
    val n = name.lowercase()
    return when {
        "2160" in n || "4k" in n || "uhd" in n -> "4K"
        "1080" in n -> "1080p"
        "720" in n -> "720p"
        "480" in n -> "480p"
        else -> ""
    }
}

/** The quality limit handed to the TorBox plugin: 1080 when 4K sources are hidden, 0 (no limit) otherwise. */
internal fun torboxMaxQuality(show4k: Boolean): Int = if (show4k) 0 else 1080
