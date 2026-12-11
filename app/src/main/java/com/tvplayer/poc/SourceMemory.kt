package com.tvplayer.poc

import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The source that last played for each movie / series (`<filesDir>/source_memory.json`), so "Kontynuuj oglądanie"
 * and the next-episode countdown can start it again without the source list. Stored: provider id, host, language
 * and quality - never the stream URL itself (those expire), the provider is asked again for a fresh one.
 */
object SourceMemory {
    data class Pick(val providerId: String, val host: String, val language: String, val quality: String)

    private const val MAX_TITLES = 200
    private var file: File? = null
    private val picks = LinkedHashMap<String, Pick>()
    private val io = Executors.newSingleThreadExecutor()

    private fun key(movie: Movie) = "${movie.mediaType}:${movie.id}"

    @Synchronized
    fun init(filesDir: File) {
        if (file != null) return
        val f = File(filesDir, "source_memory.json").also { file = it }
        try {
            if (f.isFile) {
                val o = JSONObject(f.readText())
                o.keys().forEach { k ->
                    val p = o.getJSONObject(k)
                    picks[k] = Pick(p.optString("provider"), p.optString("host"), p.optString("language"), p.optString("quality"))
                }
            }
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "SourceMemory: unreadable ${f.name}, starting empty", t)
        }
    }

    @Synchronized
    fun last(movie: Movie): Pick? = picks[key(movie)]

    /**
     * What is remembered about a source: its values as the LIST showed them. A resolved source reports its final host / quality
     * (e.g. "Latencywriter-uplink" for what the list called "voe.sx"), which would never match the next episode's list.
     */
    fun pickOf(source: StreamSource): Pick = (source.listed ?: source).let { Pick(source.providerId, it.host, it.language, it.quality) }

    /** Called when a source actually started playing. */
    @Synchronized
    fun remember(movie: Movie, source: StreamSource) {
        if (source.providerId.isBlank()) return
        val k = key(movie)
        picks.remove(k) // re-insert as the newest
        picks[k] = pickOf(source)
        while (picks.size > MAX_TITLES) picks.remove(picks.keys.first())
        val json = JSONObject().also { o ->
            picks.forEach { (key, p) ->
                o.put(key, JSONObject().put("provider", p.providerId).put("host", p.host).put("language", p.language).put("quality", p.quality))
            }
        }.toString()
        val f = file ?: return
        io.execute {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "SourceMemory: write failed", t)
            }
        }
    }

    /**
     * The source to start automatically: same provider as last time, preferring the same host, language and
     * quality. Null when that provider returned nothing this time (the list is shown instead). Visible for testing.
     */
    fun choose(pick: Pick?, streams: List<StreamSource>): StreamSource? {
        if (pick == null) return null
        return streams.filter { it.providerId == pick.providerId }
            .maxByOrNull { s ->
                (if (s.host.equals(pick.host, ignoreCase = true)) 4 else 0) +
                    (if (s.language == pick.language) 2 else 0) +
                    (if (s.quality == pick.quality) 1 else 0)
            }
    }
}
