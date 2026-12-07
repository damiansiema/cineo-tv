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

/**
 * Local watch history in `<filesDir>/watch_history.json`, newest first. [entries] is Compose state, so the
 * "Kontynuuj oglądanie" row updates by itself. File writes happen on a background thread (atomic: tmp + rename).
 */
object WatchHistory {
    const val MIN_POSITION_MS = HistoryLogic.MIN_POSITION_MS
    const val FINISHED_FRACTION = HistoryLogic.FINISHED_FRACTION

    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor()
    /** Looks up the next episode / sequel in the background (TMDb). */
    private val lookups = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = HashSet<String>()

    var entries by mutableStateOf<List<WatchEntry>>(emptyList())
        private set

    /** Progress (0..1) of every episode ever played, key "tvId:season:episode"; drives the marks on the episode list. */
    var episodes by mutableStateOf<Map<String, Float>>(emptyMap())
        private set
    private var episodesFile: File? = null

    fun episodeKey(tvId: Int, season: Int, episode: Int) = HistoryLogic.episodeKey(tvId, season, episode)
    fun episodeProgress(tvId: Int, season: Int, episode: Int): Float? = episodes[episodeKey(tvId, season, episode)]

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
        val ef = File(filesDir, "watch_episodes.json").also { episodesFile = it }
        episodes = try {
            if (ef.isFile) JSONObject(ef.readText()).let { o -> o.keys().asSequence().associateWith { o.getDouble(it).toFloat() } } else emptyMap()
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "WatchHistory: unreadable ${ef.name}, starting empty", t)
            emptyMap()
        }
        Log.d(PythonBridge.TAG, "WatchHistory: loaded ${entries.size} entries, ${episodes.size} episodes")
        // episodes finished while TMDb was unreachable: try to find what comes next again
        entries.filter { it.isTv && it.finished }.forEach { findNextEpisode(it) }
    }

    fun resumePosition(movie: Movie, season: Int?, episode: Int?): Long? = HistoryLogic.resumePosition(entries, movie, season, episode)

    /** Records playback progress (see [HistoryLogic.record]). */
    @Synchronized
    fun record(info: PlaybackInfo, positionMs: Long, durationMs: Long) {
        val change = HistoryLogic.record(entries, info, positionMs, durationMs, System.currentTimeMillis()) ?: return
        val m = info.movie
        if (m.isTv && info.season != null && info.episode != null) {
            setEpisode(episodeKey(m.id, info.season, info.episode), positionMs.toFloat() / durationMs)
        }
        if (durationMs > 0 && positionMs.toFloat() / durationMs >= FINISHED_FRACTION) Taste.noteFinished(m) // "Bo obejrzałeś…"
        apply(change)
    }

    /** "Oznacz jako obejrzane" on a Continue card. */
    @Synchronized
    fun markWatched(e: WatchEntry) {
        if (e.isTv && e.season != null && e.episode != null) setEpisode(episodeKey(e.tmdbId, e.season, e.episode), 1f)
        Taste.noteFinished(e.toMovie())
        apply(HistoryLogic.markWatched(entries, e, System.currentTimeMillis()))
    }

    @Synchronized
    fun remove(tmdbId: Int, mediaType: String) {
        entries = entries.filterNot { it.tmdbId == tmdbId && it.mediaType == mediaType }
        persist()
    }

    private fun apply(change: HistoryLogic.Change) {
        entries = change.entries
        persist()
        change.findNextAfter?.let(::findNextEpisode)
        change.findSequelOf?.let(::findSequel)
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
                    val updated = HistoryLogic.applyNextEpisode(entries, e.tmdbId, s, ep, next) ?: return@synchronized
                    Log.d(PythonBridge.TAG, "WatchHistory: ${e.title} after S${s}E$ep -> ${next?.let { "S${it.first}E${it.second}" } ?: "up to date"}")
                    entries = updated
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
                    val updated = HistoryLogic.applySequel(entries, next, System.currentTimeMillis()) ?: return@synchronized
                    Log.d(PythonBridge.TAG, "WatchHistory: sequel of $movieId is ${next.title}")
                    entries = updated
                    persist()
                }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "WatchHistory: sequel lookup failed for $movieId", t)
            } finally {
                synchronized(this@WatchHistory) { pending.remove(job) }
            }
        }
    }

    private fun setEpisode(key: String, progress: Float) {
        val m = HistoryLogic.withEpisode(episodes, key, progress)
        episodes = m
        val f = episodesFile ?: return
        val json = JSONObject(m as Map<*, *>).toString()
        io.execute {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "WatchHistory: episodes write failed", t)
            }
        }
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
