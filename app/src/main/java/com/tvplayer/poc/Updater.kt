package com.tvplayer.poc

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

private const val TAG = "TVPlayer"
private const val LATEST_URL = "https://api.github.com/repos/damiansiema/cineo-tv/releases/latest"

data class UpdateInfo(val version: String, val changelog: String, val apkUrl: String)

sealed interface UpdateUi {
    data class Available(val info: UpdateInfo, val message: String? = null) : UpdateUi
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateUi
}

/** Checks GitHub Releases for a newer APK, downloads it and hands it to the system installer. */
object Updater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val http by lazy {
        Net.client.newBuilder()
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
    }

    /** Non-null = the update dialog is shown. */
    var ui by mutableStateOf<UpdateUi?>(null)
        private set
    var checking by mutableStateOf(false)
        private set
    private var autoChecked = false

    /** Startup check: once per process, silent on errors. */
    fun checkOnStart() {
        if (autoChecked) return
        autoChecked = true
        check(manual = false)
    }

    /** [onResult] gets a status line (manual check only). */
    fun check(manual: Boolean, onResult: (String) -> Unit = {}) {
        if (checking || ui is UpdateUi.Downloading) return
        // A build from Android Studio is signed with the developer's own debug key, and Android refuses to install
        // the Releases APK (release key) over it ("conflicts with an existing package"). Don't offer it.
        if (BuildConfig.DEBUG) {
            if (manual) onResult("Wersja deweloperska (debug): aktualizacje z GitHub Releases są wyłączone")
            return
        }
        checking = true
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { fetchLatest() }
                when {
                    info == null -> if (manual) onResult("Nie udało się sprawdzić aktualizacji")
                    isNewer(info.version, BuildConfig.VERSION_NAME) -> ui = UpdateUi.Available(info)
                    manual -> onResult("Masz najnowszą wersję (v${BuildConfig.VERSION_NAME})")
                }
            } catch (e: CancellationException) { throw e }
            catch (t: Throwable) { Log.w(TAG, "update check failed: $t"); if (manual) onResult("Nie udało się sprawdzić aktualizacji") }
            finally { checking = false }
        }
    }

    fun dismiss() { if (ui !is UpdateUi.Downloading) ui = null }

    fun startUpdate(context: Context) {
        val info = when (val u = ui) { is UpdateUi.Available -> u.info; else -> return }
        val app = context.applicationContext
        ui = UpdateUi.Downloading(info, 0)
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    download(app, info.apkUrl) { p ->
                        scope.launch { if (ui is UpdateUi.Downloading) ui = UpdateUi.Downloading(info, p) }
                    }
                }
                if (!app.packageManager.canRequestPackageInstalls()) {
                    ui = UpdateUi.Available(info, "Zezwól Cineo na instalowanie aplikacji w ustawieniach, potem wybierz „Zaktualizuj”.")
                    runCatching {
                        app.startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                    return@launch
                }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
                app.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                ui = null
            } catch (e: CancellationException) { throw e }
            catch (t: Throwable) {
                Log.w(TAG, "update failed: $t")
                ui = UpdateUi.Available(info, "Błąd pobierania: ${(t.message ?: t.javaClass.simpleName).lines().first()}")
            }
        }
    }

    private fun fetchLatest(): UpdateInfo? = try {
        val req = Request.Builder().url(LATEST_URL).header("Accept", "application/vnd.github+json").build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null // incl. rate limit (403/429)
            val j = JSONObject(r.body.string())
            val assets = j.optJSONArray("assets")
            var apk: String? = null
            for (i in 0 until (assets?.length() ?: 0)) {
                val a = assets!!.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) { apk = a.optString("browser_download_url"); break }
            }
            val tag = j.optString("tag_name")
            if (apk.isNullOrEmpty() || tag.isEmpty()) null
            else UpdateInfo(tag.removePrefix("v").removePrefix("V"), j.optString("body", ""), apk)
        }
    } catch (e: CancellationException) { throw e }
    catch (t: Throwable) { Log.w(TAG, "update fetch failed: $t"); null }

    private fun download(context: Context, url: String, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates")
        dir.deleteRecursively(); dir.mkdirs()
        val out = File(dir, "cineo-update.apk")
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            val total = r.body.contentLength()
            var done = 0L; var last = -1
            r.body.byteStream().use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n); done += n
                        if (total > 0) {
                            val p = (done * 100 / total).toInt()
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
        }
        return out
    }

    /** Semantic comparison of numeric parts; "v" prefix and "-beta"/"+build" suffixes are ignored. */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
