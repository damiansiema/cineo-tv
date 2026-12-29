package com.tvplayer.poc

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Single place that calls runner.py for provider search/resolve; logs everything under tag "TVPlayer". */
object PythonBridge {
    const val TAG = "TVPlayer"

    /** runner.find_streams on Dispatchers.IO. */
    suspend fun findStreams(movie: Movie, paths: ProviderPaths, season: Int? = null, episode: Int? = null, only: Set<String>? = null, info: EpisodeInfo? = null): StreamsResult = withContext(Dispatchers.IO) {
        val imdb = movie.imdbId.ifBlank { null }
        val original = movie.originalTitle.ifBlank { movie.title }
        val year = movie.year.toIntOrNull()
        Log.d(
            TAG,
            "findStreams -> tmdb_id=${movie.id} imdb_id=$imdb title='${movie.title}' original_title='$original' " +
                "year=$year media_type=${movie.mediaType} original_language=${movie.originalLanguage} season=$season episode=$episode " +
                "episode_title='${info?.titlePl.orEmpty()}' episode_title_en='${info?.titleEn.orEmpty()}' air_date='${info?.airDate.orEmpty()}' externalDir=${paths.externalDir.absolutePath} " +
                "config=${paths.configFile.absolutePath} (config exists=${paths.configFile.exists()})",
        )
        if (paths.configFile.exists()) Log.d(TAG, "findStreams config content: ${paths.configFile.readText()}")
        if (imdb == null) Log.w(TAG, "findStreams: imdb_id is EMPTY for tmdb_id=${movie.id} ('${movie.title}')")
        val t0 = System.currentTimeMillis()
        val runner = PythonRuntime.get().getModule("runner")
        TorBox.pushToPlugin(runner)
        Tb7.pushToPlugin(runner)
        val json = runner.callAttr(
            "find_streams",
            movie.id, imdb, movie.title, original, year, movie.mediaType,
            paths.externalDir.absolutePath, paths.configFile.absolutePath, season, episode, only?.joinToString(","),
            movie.originalLanguage.ifBlank { null },
            info?.titlePl?.ifEmpty { null }, info?.titleEn?.ifEmpty { null }, info?.airDate?.ifEmpty { null },
        ).toString()
        val raw = JSONObject(json)
        val result = parseStreamsResult(json)
        val perProvider = result.streams.groupingBy { it.providerId.ifBlank { it.provider } }.eachCount()
        Log.d(
            TAG,
            "findStreams <- ${result.streams.size} sources in ${System.currentTimeMillis() - t0}ms; " +
                "running=${raw.optJSONArray("providers")}; skipped(disabled)=${raw.optJSONArray("skipped")}; " +
                "perProvider=$perProvider",
        )
        result.errors.forEach { Log.w(TAG, "findStreams provider error: ${it.provider}: ${LogMask.mask(it.error)}") }
        result
    }

    /**
     * The provider's optional transfer_info() (remaining transfer in GB), with a time limit; null = no data
     * (no such function, error, timeout). Never throws: the question just falls back to the file size.
     */
    suspend fun transferInfo(src: StreamSource, paths: ProviderPaths, timeoutSec: Int = 6): Double? = withContext(Dispatchers.IO) {
        try {
            val runner = PythonRuntime.get().getModule("runner")
            TorBox.pushToPlugin(runner)
            Tb7.pushToPlugin(runner)
            parseTransferInfo(runner.callAttr("transfer_info", src.providerId.ifBlank { src.provider }, paths.externalDir.absolutePath, timeoutSec).toString())
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (t: Throwable) {
            Log.d(TAG, "transferInfo: brak danych (${t.javaClass.simpleName})")
            null
        }
    }

    /** runner.resolve_stream on Dispatchers.IO. Throws with a readable message on error/timeout. */
    suspend fun resolve(src: StreamSource, paths: ProviderPaths, timeoutSec: Int = 10): StreamSource =
        withContext(Dispatchers.IO) {
            val providerId = src.providerId.ifBlank { src.provider }
            Log.d(
                TAG,
                "resolve -> provider=$providerId title='${src.title}' url=${LogMask.mask(src.url)} " +
                    "resolve_data=${LogMask.mask(src.resolveData)} timeout=${timeoutSec}s",
            )
            val t0 = System.currentTimeMillis()
            val runner = PythonRuntime.get().getModule("runner")
            TorBox.pushToPlugin(runner)
        Tb7.pushToPlugin(runner)
            val json = runner.callAttr(
                "resolve_stream", providerId, src.rawJson, paths.externalDir.absolutePath, timeoutSec,
            ).toString()
            val root = JSONObject(json)
            if (!root.optBoolean("ok")) {
                val msg = LogMask.mask(root.optString("error", "nieznany błąd resolve"))
                Log.w(TAG, "resolve <- FAILED provider=$providerId in ${System.currentTimeMillis() - t0}ms: $msg")
                root.optString("traceback").takeIf { it.isNotBlank() }?.let { Log.w(TAG, "resolve traceback:\n${LogMask.mask(it)}") }
                error(msg)
            }
            // a plugin's resolved source may leave out multi_audio: keep what the search said
            val out = parseSource(root.getJSONObject("source")).let { if (src.multiAudio && !it.multiAudio) it.copy(multiAudio = true) else it }
            Log.d(
                TAG,
                "resolve <- OK provider=$providerId in ${System.currentTimeMillis() - t0}ms url=${LogMask.mask(out.url)} " +
                    "quality=${out.quality} headerKeys=${out.headers.keys}",
            )
            out
        }
}
