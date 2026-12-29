package com.tvplayer.poc

import org.json.JSONObject

/** What is being played: the catalog item plus (for series) the chosen season/episode. */
@androidx.compose.runtime.Immutable
data class PlaybackInfo(val movie: Movie, val season: Int?, val episode: Int?) {
    /** Player heading: "Incepcja" or "Mentalista S1E1". */
    val heading: String
        get() = if (movie.isTv && season != null && episode != null) "${movie.title} S${season}E${episode}" else movie.title
}

/**
 * One "continue watching" entry. A series has exactly one entry: the episode being watched, or - once that one is
 * finished - the next aired episode ([upNext]). A finished movie is replaced by its next released part ([upNext]).
 */
@androidx.compose.runtime.Immutable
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
    val finished get() = !upNext && durationMs > 0 && progress >= HistoryLogic.FINISHED_FRACTION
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
 * The rules of "Kontynuuj oglądanie" as pure functions over immutable lists (no files, no network, no Compose),
 * so they run in plain JVM unit tests. [WatchHistory] keeps the state, saves it and does the TMDb lookups.
 */
object HistoryLogic {
    const val MIN_POSITION_MS = 5_000L   // shorter than this is not "started"
    const val FINISHED_FRACTION = 0.92f  // beyond this a movie / episode counts as watched
    const val MAX_ENTRIES = 30
    const val MAX_EPISODES = 5000

    fun episodeKey(tvId: Int, season: Int, episode: Int) = "$tvId:$season:$episode"

    private fun List<WatchEntry>.without(tmdbId: Int, mediaType: String) = filterNot { it.tmdbId == tmdbId && it.mediaType == mediaType }

    /** Saved position to resume at for exactly this movie / episode, or null when there is nothing worth resuming. */
    fun resumePosition(entries: List<WatchEntry>, movie: Movie, season: Int?, episode: Int?): Long? {
        val e = entries.firstOrNull { it.tmdbId == movie.id && it.mediaType == movie.mediaType } ?: return null
        if (movie.isTv && (e.season != season || e.episode != episode)) return null
        if (e.durationMs <= 0 || e.positionMs < MIN_POSITION_MS || e.progress >= FINISHED_FRACTION) return null
        return e.positionMs
    }

    /** New list plus the lookups it asks for: the next episode after [findNextAfter], the sequel of [findSequelOf]. */
    data class Change(val entries: List<WatchEntry>, val findNextAfter: WatchEntry? = null, val findSequelOf: Int? = null)

    /**
     * Playback progress. Null (nothing changes) until [MIN_POSITION_MS] is watched and the duration is known.
     * A movie past [FINISHED_FRACTION] leaves the list (its sequel is looked up); a series entry moves to this
     * episode and, when it is finished, asks for the next one.
     */
    fun record(entries: List<WatchEntry>, info: PlaybackInfo, positionMs: Long, durationMs: Long, now: Long): Change? {
        if (durationMs <= 0 || positionMs < MIN_POSITION_MS) return null
        val m = info.movie
        val others = entries.without(m.id, m.mediaType)
        val done = positionMs.toFloat() / durationMs >= FINISHED_FRACTION
        if (!m.isTv && done) return Change(others, findSequelOf = m.id)
        val entry = WatchEntry(
            tmdbId = m.id, mediaType = m.mediaType, title = m.title, originalTitle = m.originalTitle,
            year = m.year, posterPath = m.posterPath, backdropPath = m.backdropPath,
            season = if (m.isTv) info.season else null, episode = if (m.isTv) info.episode else null,
            positionMs = positionMs.coerceAtMost(durationMs), durationMs = durationMs, updatedAt = now,
        )
        return Change((listOf(entry) + others).take(MAX_ENTRIES), findNextAfter = entry.takeIf { m.isTv && done })
    }

    /** "Oznacz jako obejrzane": like watching it to the end. */
    fun markWatched(entries: List<WatchEntry>, e: WatchEntry, now: Long): Change {
        val others = entries.without(e.tmdbId, e.mediaType)
        if (!e.isTv || e.season == null || e.episode == null) return Change(others, findSequelOf = e.tmdbId)
        val duration = e.durationMs.coerceAtLeast(1)
        val done = e.copy(positionMs = duration, durationMs = duration, upNext = false, updatedAt = now)
        return Change(listOf(done) + others, findNextAfter = done)
    }

    /**
     * The lookup for the episode after S[season]E[episode] came back with [next] (null = up to date). Returns the
     * new list, or null when the entry has changed meanwhile (newer playback) and the answer no longer applies.
     */
    fun applyNextEpisode(entries: List<WatchEntry>, tvId: Int, season: Int, episode: Int, next: Pair<Int, Int>?): List<WatchEntry>? {
        val cur = entries.firstOrNull { it.tmdbId == tvId && it.mediaType == "tv" } ?: return null
        if (!cur.finished || cur.season != season || cur.episode != episode) return null
        val others = entries.filterNot { it === cur }
        if (next == null) return others
        val up = cur.copy(season = next.first, episode = next.second, positionMs = 0, durationMs = 0, upNext = true)
        return (listOf(up) + others).sortedByDescending { it.updatedAt }
    }

    /** The sequel lookup found [sequel]: it goes to the front as "Następna część" (unless it is already listed). */
    fun applySequel(entries: List<WatchEntry>, sequel: Movie, now: Long): List<WatchEntry>? {
        if (entries.any { it.tmdbId == sequel.id && it.mediaType == "movie" }) return null
        val e = WatchEntry(
            tmdbId = sequel.id, mediaType = "movie", title = sequel.title, originalTitle = sequel.originalTitle,
            year = sequel.year, posterPath = sequel.posterPath, backdropPath = sequel.backdropPath,
            season = null, episode = null, positionMs = 0, durationMs = 0, updatedAt = now, upNext = true,
        )
        return (listOf(e) + entries).take(MAX_ENTRIES)
    }

    /**
     * Episode progress map after playing [key] to [progress]. A watched episode keeps its tick when rewatched;
     * the map keeps the [MAX_EPISODES] most recent episodes.
     */
    fun withEpisode(episodes: Map<String, Float>, key: String, progress: Float): Map<String, Float> {
        val m = LinkedHashMap(episodes)
        m.remove(key) // re-insert as the newest, the oldest go first when the map is full
        val wasWatched = (episodes[key] ?: 0f) >= FINISHED_FRACTION
        m[key] = if (wasWatched) 1f else progress.coerceIn(0f, 1f)
        while (m.size > MAX_EPISODES) m.remove(m.keys.first())
        return m
    }
}

/** When the "next episode" countdown card is shown. Visible for testing. */
internal object NextEpisodeRules {
    fun showCard(hasNext: Boolean, cancelled: Boolean, failed: Boolean, remainingMs: Long, ended: Boolean, beforeEndMs: Long) =
        hasNext && !cancelled && !failed && (ended || remainingMs <= beforeEndMs)
}

/** Kept in the Details screen entry while the user is in Sources / Player: what was started from it, and when. */
class DetailsMemory {
    var played: Pair<Int, Int>? = null
    var playedAt = 0L
    /** The cast member whose page was opened: coming back, the focus returns to them. */
    var person: Int? = null
    /** First visible tile of the cast row then (the same part of the row comes back). */
    var personRowStart = 0
}

/**
 * Where the series screen lands after coming back from the player: the episode that played last ([latest] when it was
 * saved after [DetailsMemory.playedAt], e.g. the next episode started by itself, otherwise what was started here).
 * Watched to the end ([HistoryLogic.FINISHED_FRACTION]) -> the next episode; the last one of a season -> the first of
 * the next season; the last one of the series stays. An "up next" entry already is the next episode.
 */
internal fun returnTarget(memory: DetailsMemory, latest: WatchEntry?, progressOf: (Int, Int) -> Float?, seasons: List<SeasonInfo>): Pair<Int, Int>? {
    val started = memory.played ?: return null
    val fresh = latest?.takeIf { it.updatedAt >= memory.playedAt && it.season != null && it.episode != null }
    if (fresh != null && fresh.upNext) return fresh.season!! to fresh.episode!!
    val (s, e) = if (fresh != null) fresh.season!! to fresh.episode!! else started
    val progress = if (fresh != null) fresh.progress else progressOf(s, e) ?: 0f
    if (progress < HistoryLogic.FINISHED_FRACTION) return s to e
    val count = seasons.firstOrNull { it.number == s }?.episodeCount ?: 0
    if (e < count) return s to e + 1
    val next = seasons.map { it.number }.filter { it > s }.minOrNull() ?: return s to e
    return next to 1
}
