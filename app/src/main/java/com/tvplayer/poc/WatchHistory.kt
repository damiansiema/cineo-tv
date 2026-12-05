package com.tvplayer.poc

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What is being played: the catalog item plus (for series) the chosen season/episode. */
data class PlaybackInfo(val movie: Movie, val season: Int?, val episode: Int?) {
    /** Player heading: "Incepcja" or "Mentalista S1E1". */
    val heading: String
        get() = if (movie.isTv && season != null && episode != null) "${movie.title} S${season}E${episode}" else movie.title
}

/**
 * One "continue watching" entry. A series has exactly one entry: the episode being watched, or - once that one is
 * finished - the next aired episode ([upNext]). A finished movie is replaced by its next released part ([upNext]).
 */
data class WatchEntry(
    val tmdbId: Int,
    val mediaType: String, // "movie" | "tv"
    val title: String,
    val originalTitle: String,
    val year: String,
    val posterPath: String?,
    val backdropPath: String?,
    val season: Int?,
    val episode: Int?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    /** Not started yet: the episode after the finished one, or the sequel of a finished movie. */
    val upNext: Boolean = false,
) {
    val isTv get() = mediaType == "tv"
    /** Watched to the end, and the next episode is not known yet (TMDb unreachable at that moment). */
    val finished get() = !upNext && durationMs > 0 && progress >= WatchHistory.FINISHED_FRACTION
    val progress get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val remainingMs get() = (durationMs - positionMs).coerceAtLeast(0)

    /** A catalog item good enough to open the sources screen (imdb_id is fetched there when needed). */
    fun toMovie() = Movie(
        id = tmdbId, title = title, overview = "", posterPath = posterPath, backdropPath = backdropPath,
        rating = 0.0, year = year, originalTitle = originalTitle, mediaType = mediaType,
    )

    fun toJson() = JSONObject().apply {
        put("tmdbId", tmdbId); put("mediaType", mediaType); put("title", title); put("originalTitle", originalTitle)
        put("year", year); put("posterPath", posterPath ?: JSONObject.NULL); put("backdropPath", backdropPath ?: JSONObject.NULL)
        put("season", season ?: JSONObject.NULL); put("episode", episode ?: JSONObject.NULL)
        put("positionMs", positionMs); put("durationMs", durationMs); put("updatedAt", updatedAt)
        put("upNext", upNext)
    }

    companion object {
        fun fromJson(o: JSONObject) = WatchEntry(
            tmdbId = o.getInt("tmdbId"),
            mediaType = o.getString("mediaType"),
            title = o.optString("title"),
            originalTitle = o.optString("originalTitle"),
            year = o.optString("year"),
            posterPath = if (o.isNull("posterPath")) null else o.optString("posterPath"),
            backdropPath = if (o.isNull("backdropPath")) null else o.optString("backdropPath"),
            season = if (o.isNull("season")) null else o.optInt("season"),
            episode = if (o.isNull("episode")) null else o.optInt("episode"),
            positionMs = o.optLong("positionMs"),
            durationMs = o.optLong("durationMs"),
            updatedAt = o.optLong("updatedAt"),
            upNext = o.optBoolean("upNext"),
        )
    }
}

/**
 * Local watch history in `<filesDir>/watch_history.json`, newest first. [entries] is Compose state, so the
 * "Kontynuuj oglądanie" row updates by itself. File writes happen on a background thread (atomic: tmp + rename).
 */
object WatchHistory {
    const val MIN_POSITION_MS = 5_000L   // shorter than this is not "started"
    const val FINISHED_FRACTION = 0.92f  // beyond this a movie is "watched" and leaves the list
    private const val MAX_ENTRIES = 30

    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor()
    /** Looks up the next episode / sequel in the background (TMDb). */
    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = HashSet<String>()

    var entries by mutableStateOf<List<WatchEntry>>(emptyList())
        private set

    @Synchronized
    fun init(filesDir: File) {
        if (file != null) return
        val f = File(filesDir, "watch_history.json").also { file = it }
        entries = try {
            if (f.isFile) {
                val arr = JSONArray(f.readText())
                List(arr.length()) { WatchEntry.fromJson(arr.getJSONObject(it)) }.sortedByDescending { it.updatedAt }
            } else emptyList()
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "WatchHistory: unreadable ${f.name}, starting empty", t)
            emptyList()
        }
        Log.d(PythonBridge.TAG, "WatchHistory: loaded ${entries.size} entries")
        // episodes finished while TMDb was unreachable: try to find what comes next again
        entries.filter { it.isTv && it.finished }.forEach { findNextEpisode(it) }
    }

    /** Saved position to resume at for exactly this movie / episode, or null when there is nothing worth resuming. */
    fun resumePosition(movie: Movie, season: Int?, episode: Int?): Long? {
        val e = entries.firstOrNull { it.tmdbId == movie.id && it.mediaType == movie.mediaType } ?: return null
        if (movie.isTv && (e.season != season || e.episode != episode)) return null
        if (e.durationMs <= 0 || e.positionMs < MIN_POSITION_MS || e.progress >= FINISHED_FRACTION) return null
        return e.positionMs
    }

    /**
     * Record playback progress. Ignored until the user watched [MIN_POSITION_MS] and the duration is known.
     * Past [FINISHED_FRACTION] a movie is removed and its sequel (if released) takes its place; a series stays and
     * moves on to the next aired episode (or leaves the list when the user has seen everything aired so far).
     */
    @Synchronized
    fun record(info: PlaybackInfo, positionMs: Long, durationMs: Long) {
        if (durationMs <= 0 || positionMs < MIN_POSITION_MS) return
        val m = info.movie
        val others = entries.filterNot { it.tmdbId == m.id && it.mediaType == m.mediaType }
        val fraction = positionMs.toFloat() / durationMs
        val done = fraction >= FINISHED_FRACTION
        entries = if (!m.isTv && done) {
            findSequel(m.id)
            others
        } else {
            listOf(
                WatchEntry(
                    tmdbId = m.id, mediaType = m.mediaType, title = m.title, originalTitle = m.originalTitle,
                    year = m.year, posterPath = m.posterPath, backdropPath = m.backdropPath,
                    season = if (m.isTv) info.season else null, episode = if (m.isTv) info.episode else null,
                    positionMs = positionMs.coerceAtMost(durationMs), durationMs = durationMs,
                    updatedAt = System.currentTimeMillis(),
                ),
            ) + others
        }.take(MAX_ENTRIES)
        persist()
        if (m.isTv && done) entries.firstOrNull()?.let(::findNextEpisode)
    }

    private fun findNextEpisode(e: WatchEntry) {
        val s = e.season ?: return
        val ep = e.episode ?: return
        val job = "tv:${e.tmdbId}:$s:$ep"
        synchronized(this) { if (!pending.add(job)) return }
        lookups.launch {
            try {
                val next = Tmdb.nextEpisode(e.tmdbId, s, ep)
                synchronized(this@WatchHistory) {
                    // apply only if the entry is still this finished episode (not replaced by newer playback)
                    val cur = entries.firstOrNull { it.tmdbId == e.tmdbId && it.mediaType == "tv" }
                    if (cur == null || !cur.finished || cur.season != s || cur.episode != ep) return@synchronized
                    val others = entries.filterNot { it === cur }
                    entries = if (next == null) {
                        Log.d(PythonBridge.TAG, "WatchHistory: ${e.title} is up to date after S${s}E$ep")
                        others
                    } else {
                        Log.d(PythonBridge.TAG, "WatchHistory: ${e.title} next is S${next.first}E${next.second}")
                        (listOf(cur.copy(season = next.first, episode = next.second, positionMs = 0, durationMs = 0, upNext = true)) + others)
                            .sortedByDescending { it.updatedAt }
                    }
                    persist()
                }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "WatchHistory: next episode lookup failed for ${e.title}", t) // kept; retried at start
            } finally {
                synchronized(this@WatchHistory) { pending.remove(job) }
            }
        }
    }

    private fun findSequel(movieId: Int) {
        val job = "movie:$movieId"
        synchronized(this) { if (!pending.add(job)) return }
        lookups.launch {
            try {
                val next = Tmdb.sequel(movieId) ?: return@launch
                synchronized(this@WatchHistory) {
                    if (entries.any { it.tmdbId == next.id && it.mediaType == "movie" }) return@synchronized
                    Log.d(PythonBridge.TAG, "WatchHistory: sequel of $movieId is ${next.title}")
                    entries = (listOf(
                        WatchEntry(
                            tmdbId = next.id, mediaType = "movie", title = next.title, originalTitle = next.originalTitle,
                            year = next.year, posterPath = next.posterPath, backdropPath = next.backdropPath,
                            season = null, episode = null, positionMs = 0, durationMs = 0,
                            updatedAt = System.currentTimeMillis(), upNext = true,
                        ),
                    ) + entries).take(MAX_ENTRIES)
                    persist()
                }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "WatchHistory: sequel lookup failed for $movieId", t)
            } finally {
                synchronized(this@WatchHistory) { pending.remove(job) }
            }
        }
    }

    @Synchronized
    fun remove(tmdbId: Int, mediaType: String) {
        entries = entries.filterNot { it.tmdbId == tmdbId && it.mediaType == mediaType }
        persist()
    }

    private fun persist() {
        val f = file ?: return
        val json = JSONArray().also { a -> entries.forEach { a.put(it.toJson()) } }.toString()
        io.execute {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "WatchHistory: write failed", t)
            }
        }
    }
}
