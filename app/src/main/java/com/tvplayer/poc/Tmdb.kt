package com.tvplayer.poc

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

@androidx.compose.runtime.Immutable
data class SeasonInfo(val number: Int, val name: String, val episodeCount: Int)

@androidx.compose.runtime.Immutable
data class Episode(
    val number: Int,
    val name: String,
    val overview: String,
    val stillPath: String?,
    val runtime: Int?,
    val airDate: String,
) {
    val stillUrl get() = stillPath?.let { "https://image.tmdb.org/t/p/w300$it" }
}

/** A catalog item: a movie or a TV series (`mediaType` = "movie" | "tv"). */
@androidx.compose.runtime.Immutable
/** A streaming service (TMDb watch/providers, data from JustWatch). */
data class WatchProvider(val id: Int, val name: String, val logoPath: String) {
    val logoUrl get() = "https://image.tmdb.org/t/p/w92$logoPath"
}

data class Movie(
    val id: Int,
    val title: String,
    val overview: String,
    val posterPath: String?,
    val backdropPath: String?,
    val rating: Double,
    val year: String,
    val originalTitle: String = "",
    val imdbId: String = "",
    /** TMDb original_language ("pl" = a Polish production; "" = unknown): passed to the plugins that take it. */
    val originalLanguage: String = "",
    /** "movie" or "tv" - passed to providers as media_type. */
    val mediaType: String = "movie",
    /** TV only (filled by Tmdb.details): real seasons, without "specials" (season 0). */
    val seasons: List<SeasonInfo> = emptyList(),
    /** Full TMDb release_date / first_air_date ("" when unknown). */
    val releaseDate: String = "",
    /** TMDb status ("Released", "In Production", "Returning Series"…); only known after Tmdb.details. */
    val status: String = "",
    /** Genre names in Polish (TMDb order); only known after Tmdb.details. */
    val genres: List<String> = emptyList(),
    /** Movie: the Polish cinema premiere, else TMDb's main date; series: the first episode ("" = unknown). After Tmdb.details. */
    val premiere: String = "",
    /** Streaming services with the title in their subscription in Poland (TMDb / JustWatch). After Tmdb.details. */
    val streaming: List<WatchProvider> = emptyList(),
) {
    val isUpcoming get() = Release.isUpcoming(releaseDate, status)
    val isTv get() = mediaType == "tv"
    val posterUrl get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
    val backdropUrl get() = backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
}

object Tmdb {
    private val client get() = Net.tmdb

    private suspend fun get(pathWithQuery: String): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.themoviedb.org/3/$pathWithQuery")
            .header("Authorization", "Bearer ${BuildConfig.TMDB_TOKEN}")
            .header("accept", "application/json")
            .build()
        client.newCall(request).execute().use { resp ->
            val body = resp.body.string()
            if (!resp.isSuccessful) error("TMDb ${resp.code}: $body")
            JSONObject(body)
        }
    }

    private fun String?.clean() = this?.takeIf { it.isNotEmpty() && it != "null" }

    private fun parseItems(root: JSONObject, defaultType: String?): List<Movie> =
        TmdbParse.items(root.optJSONArray("results") ?: return emptyList(), defaultType)

    private fun defaultTypeOf(endpoint: String): String? = when {
        endpoint.startsWith("trending/all") || endpoint.startsWith("search/multi") -> null
        endpoint.contains("/tv") || endpoint.startsWith("tv/") -> "tv"
        else -> "movie"
    }

    /** One page of a list endpoint plus how many pages TMDb has (TMDb never serves more than 500). */
    data class Page(val items: List<Movie>, val totalPages: Int)

    suspend fun page(endpoint: String, page: Int): Page {
        val sep = if ('?' in endpoint) '&' else '?'
        val root = get("$endpoint${sep}page=$page")
        return Page(parseItems(root, defaultTypeOf(endpoint)), root.optInt("total_pages", 1).coerceIn(1, 500))
    }

    /** Fetches [pages] pages of an endpoint (concurrently) and merges them without duplicates. */
    suspend fun list(endpoint: String, pages: Int = 2): List<Movie> = coroutineScope {
        (1..pages).map { p -> async { page(endpoint, p).items } }
            .awaitAll().flatten().distinctBy { it.mediaType to it.id }
    }

    /** type: null = movies and series, "movie" or "tv". */
    suspend fun search(query: String, type: String? = null): List<Movie> {
        val q = java.net.URLEncoder.encode(query, "UTF-8")
        val path = when (type) {
            "movie" -> "search/movie"
            "tv" -> "search/tv"
            else -> "search/multi"
        }
        return parseItems(get("$path?language=pl-PL&include_adult=false&query=$q"), type)
    }

    private val episodeInfoCache = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, EpisodeInfo>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, EpisodeInfo>?) = size > 200
        },
    )

    /**
     * Polish + English episode title and air date: one request per episode (translations appended), kept in memory.
     * Never throws: null when TMDb does not answer (providers then search by numbers only, as before).
     */
    suspend fun episodeInfo(tvId: Int, season: Int, episode: Int): EpisodeInfo? {
        val key = "$tvId/$season/$episode"
        episodeInfoCache[key]?.let { return it }
        return try {
            EpisodeInfoParse.parse(get("tv/$tvId/season/$season/episode/$episode?language=pl-PL&append_to_response=translations"))
                .also { episodeInfoCache[key] = it }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /** TMDb recommendations for one title (first page), empty on failure. */
    suspend fun recommendations(m: Movie): List<Movie> = runCatching {
        page("${m.mediaType}/${m.id}/recommendations?language=pl-PL", 1).items
    }.getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else emptyList() }

    /** "Polecane dla Ciebie" (see [TasteLogic.forYou]). */
    suspend fun forYou(liked: List<Movie>, disliked: List<Movie>, exclude: Set<String>): List<Movie> = coroutineScope {
        val l = liked.take(TasteLogic.SEED_LIKED).map { async { recommendations(it) } }
        val d = disliked.take(TasteLogic.SEED_DISLIKED).map { async { recommendations(it) } }
        TasteLogic.forYou(l.awaitAll(), d.awaitAll(), exclude)
    }

    /** The player's pause screen: episode name / overview / cast of what is playing. */
    suspend fun pauseInfo(info: PlaybackInfo): PauseInfo {
        val m = info.movie
        return if (m.isTv && info.season != null && info.episode != null) {
            TmdbParse.pauseInfo(get("tv/${m.id}/season/${info.season}/episode/${info.episode}?language=pl-PL&append_to_response=credits"), isEpisode = true)
        } else {
            TmdbParse.pauseInfo(get("${m.mediaType}/${m.id}?language=pl-PL&append_to_response=credits"), isEpisode = false)
        }
    }

    /** Movie: original_title + imdb_id. TV: original_name + imdb_id (external_ids) + seasons. */
    suspend fun details(item: Movie): Movie {
        // already fetched by the details screen (one combined request): no second trip to TMDb
        cachedFull(item)?.let { return parseDetails(item, it) }
        val type = if (item.isTv) "tv" else "movie"
        return parseDetails(item, get("$type/${item.id}?language=pl-PL&append_to_response=external_ids,watch/providers${if (item.isTv) "" else ",release_dates"}"))
    }

    private fun parseDetails(item: Movie, o: JSONObject): Movie {
        if (item.isTv) {
            val imdb = o.optJSONObject("external_ids")?.optString("imdb_id").clean() ?: o.optString("imdb_id").clean() ?: ""
            val arr = o.optJSONArray("seasons")
            val seasons = if (arr == null) emptyList() else List(arr.length()) { i ->
                val s = arr.getJSONObject(i)
                SeasonInfo(s.optInt("season_number"), s.optString("name"), s.optInt("episode_count"))
            }.filter { it.number > 0 && it.episodeCount > 0 }
            return item.copy(
                originalTitle = o.optString("original_name", item.title),
                originalLanguage = o.optString("original_language").ifBlank { item.originalLanguage },
                imdbId = imdb,
                seasons = seasons,
                releaseDate = o.optString("first_air_date").ifBlank { item.releaseDate },
                status = o.optString("status"),
                genres = TmdbParse.genres(o),
                premiere = TmdbParse.premiere(o, tv = true),
                streaming = TmdbParse.streaming(o),
            )
        }
        val imdb = o.optString("imdb_id").clean()
            ?: o.optJSONObject("external_ids")?.optString("imdb_id").clean()
            ?: ""
        return item.copy(
            originalTitle = o.optString("original_title", item.title), imdbId = imdb,
            originalLanguage = o.optString("original_language").ifBlank { item.originalLanguage },
            releaseDate = o.optString("release_date").ifBlank { item.releaseDate }, status = o.optString("status"),
            genres = TmdbParse.genres(o), premiere = TmdbParse.premiere(o, tv = false), streaming = TmdbParse.streaming(o),
        )
    }

    /** The last few full answers (details + cast + videos + recommendations), so the sources screen gets imdb_id at once. */
    private val fullCache = object : LinkedHashMap<String, JSONObject>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JSONObject>?) = size > FULL_CACHE_SIZE
    }
    private const val FULL_CACHE_SIZE = 20

    private fun fullKey(item: Movie) = "${item.mediaType}:${item.id}"
    private fun cachedFull(item: Movie): JSONObject? = synchronized(fullCache) { fullCache[fullKey(item)] }

    /** The details screen's data in ONE request (before: two). [details] reuses it afterwards. */
    suspend fun detailsAndExtras(item: Movie): Pair<Movie, Extras> {
        val type = if (item.isTv) "tv" else "movie"
        // movies: + release_dates (the Polish cinema premiere on the info line)
        val dates = if (item.isTv) "" else ",release_dates"
        val o = get("$type/${item.id}?language=pl-PL&append_to_response=external_ids,credits,videos,recommendations,watch/providers$dates&include_video_language=pl,en")
        synchronized(fullCache) { fullCache[fullKey(item)] = o }
        return parseDetails(item, o) to parseExtras(item, o)
    }

    /** The next aired episode after S[season]E[episode], or null when the user is up to date (see [TmdbParse.nextEpisode]). */
    suspend fun nextEpisode(tvId: Int, season: Int, episode: Int): Pair<Int, Int>? =
        TmdbParse.nextEpisode(get("tv/$tvId?language=pl-PL"), season, episode)

    /** The next released part of the movie's collection (e.g. the sequel), or null when there is none. */
    suspend fun sequel(movieId: Int): Movie? {
        val collection = get("movie/$movieId?language=pl-PL").optJSONObject("belongs_to_collection")?.optInt("id") ?: return null
        val parts = get("collection/$collection?language=pl-PL").optJSONArray("parts") ?: return null
        return TmdbParse.sequel(movieId, parts, java.time.LocalDate.now().toString())
    }

    /** What the details screen shows under the main info: cast, a YouTube trailer and similar titles. */
    @androidx.compose.runtime.Immutable
    data class Extras(val cast: List<CastMember>, val trailerKey: String?, val similar: List<Movie>)

    suspend fun extras(item: Movie): Extras {
        val type = if (item.isTv) "tv" else "movie"
        return parseExtras(item, get("$type/${item.id}?language=pl-PL&append_to_response=credits,videos,recommendations&include_video_language=pl,en"))
    }

    private suspend fun parseExtras(item: Movie, o: JSONObject): Extras {
        val type = if (item.isTv) "tv" else "movie"
        var similar = o.optJSONObject("recommendations")?.optJSONArray("results")?.let { TmdbParse.items(it, type) }.orEmpty()
        if (similar.isEmpty()) similar = runCatching { page("$type/${item.id}/similar?language=pl-PL", 1).items }.getOrDefault(emptyList())
        return Extras(TmdbParse.cast(o.optJSONObject("credits")), TmdbParse.trailerKey(o.optJSONObject("videos")), similar)
    }

    private val logos = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var logoPrefs: android.content.SharedPreferences? = null

    /** Logo paths found earlier are kept on disk, so a title's logo is known at once next time. */
    fun initLogoCache(context: android.content.Context) {
        if (logoPrefs != null) return
        val p = context.getSharedPreferences("cineo_logos_v2", android.content.Context.MODE_PRIVATE).also { logoPrefs = it }
        if (p.all.size > 3_000) p.edit().clear().apply() // keep it small; it simply refills
        p.all.forEach { (k, v) -> if (v is String) logos[k] = v }
    }

    /** URL of the title's official logo (Polish, else English), or null when TMDb has none. */
    suspend fun logoUrl(item: Movie): String? {
        val key = "${item.mediaType}:${item.id}"
        val known = logos[key] ?: run {
            val path = try {
                TmdbParse.logoPath(get("${if (item.isTv) "tv" else "movie"}/${item.id}/images?include_image_language=pl,en,null"))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "Tmdb: logo lookup failed for $key", t)
                return null // offline / TMDb error: the text title, try again next time
            }
            Log.d(PythonBridge.TAG, "Tmdb: logo for $key -> ${path ?: "none"}")
            // "none" is remembered only for this session: TMDb may get a logo later
            path.orEmpty().also { logos[key] = it; if (it.isNotEmpty()) logoPrefs?.edit()?.putString(key, it)?.apply() }
        }
        return known.ifEmpty { null }?.let { "https://image.tmdb.org/t/p/w500$it" }
    }

    /** The last few person pages (going back and forth between a title and its cast costs no request). */
    private val personCache = object : LinkedHashMap<Int, PersonDetails>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PersonDetails>?) = size > 20
    }

    /** A person's page in ONE request: details, biography (Polish, else English) and filmography. */
    suspend fun person(personId: Int): PersonDetails {
        synchronized(personCache) { personCache[personId] }?.let { return it }
        val p = TmdbParse.person(get("person/$personId?language=pl-PL&append_to_response=combined_credits,translations"))
        synchronized(personCache) { personCache[personId] = p }
        return p
    }

    suspend fun episodes(tvId: Int, season: Int): List<Episode> {
        val arr = get("tv/$tvId/season/$season?language=pl-PL").optJSONArray("episodes") ?: return emptyList()
        return List(arr.length()) { i ->
            val e = arr.getJSONObject(i)
            Episode(
                number = e.optInt("episode_number"),
                name = e.optString("name"),
                overview = e.optString("overview"),
                stillPath = e.optString("still_path").clean(),
                runtime = if (e.isNull("runtime")) null else e.optInt("runtime"),
                airDate = e.optString("air_date"),
            )
        }
    }
}
