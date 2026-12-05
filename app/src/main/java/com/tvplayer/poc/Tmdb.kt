package com.tvplayer.poc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

data class SeasonInfo(val number: Int, val name: String, val episodeCount: Int)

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
    /** "movie" or "tv" - passed to providers as media_type. */
    val mediaType: String = "movie",
    /** TV only (filled by Tmdb.details): real seasons, without "specials" (season 0). */
    val seasons: List<SeasonInfo> = emptyList(),
) {
    val isTv get() = mediaType == "tv"
    val posterUrl get() = posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
    val backdropUrl get() = backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" }
}

enum class MediaKind(val mediaType: String) { MOVIE("movie"), TV("tv") }

/** A category chip: [endpoint] is a TMDb v3 path with query (page is appended). */
data class Category(val id: String, val label: String, val endpoint: String)

object Catalog {
    private fun movieGenre(id: String, label: String, genre: Int) = Category(
        id, label, "discover/movie?language=pl-PL&sort_by=popularity.desc&with_genres=$genre&vote_count.gte=100",
    )
    private fun tvGenre(id: String, label: String, genre: Int) = Category(
        id, label, "discover/tv?language=pl-PL&sort_by=popularity.desc&with_genres=$genre&vote_count.gte=50",
    )

    val movieCategories = listOf(
        Category("popular", "Popularne", "movie/popular?language=pl-PL"),
        Category("trending", "Na czasie", "trending/movie/week?language=pl-PL"),
        Category("top", "Najlepiej oceniane", "movie/top_rated?language=pl-PL"),
        Category("now", "W kinach", "movie/now_playing?language=pl-PL"),
        movieGenre("action", "Akcja", 28),
        movieGenre("comedy", "Komedia", 35),
        movieGenre("drama", "Dramat", 18),
        movieGenre("scifi", "Sci-Fi", 878),
        movieGenre("crime", "Kryminał", 80),
        movieGenre("thriller", "Thriller", 53),
        movieGenre("animation", "Animacja", 16),
        // Old films (public-domain era).
        Category(
            "classics", "Klasyki",
            "discover/movie?language=pl-PL&sort_by=vote_count.desc&primary_release_date.lte=1970-12-31&vote_count.gte=500",
        ),
    )

    // TMDb has no "Thriller" genre for TV: Mystery (9648) is the closest real one.
    val tvCategories = listOf(
        Category("popular", "Popularne", "tv/popular?language=pl-PL"),
        Category("trending", "Na czasie", "trending/tv/week?language=pl-PL"),
        Category("top", "Najlepiej oceniane", "tv/top_rated?language=pl-PL"),
        Category("onair", "Emitowane", "tv/on_the_air?language=pl-PL"),
        tvGenre("action", "Akcja i przygoda", 10759),
        tvGenre("comedy", "Komedia", 35),
        tvGenre("drama", "Dramat", 18),
        tvGenre("scifi", "Sci-Fi i fantasy", 10765),
        tvGenre("crime", "Kryminał", 80),
        tvGenre("mystery", "Tajemnica", 9648),
        tvGenre("animation", "Animacja", 16),
    )

    fun categories(kind: MediaKind) = if (kind == MediaKind.MOVIE) movieCategories else tvCategories
}

object Tmdb {
    private val client get() = Net.client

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

    /** [defaultType] is used when a result has no `media_type` (everything but trending/all and search/multi). */
    private fun parseItems(root: JSONObject, defaultType: String?): List<Movie> =
        parseArray(root.optJSONArray("results") ?: return emptyList(), defaultType)

    private fun parseArray(results: org.json.JSONArray, defaultType: String?): List<Movie> {
        val out = ArrayList<Movie>(results.length())
        for (i in 0 until results.length()) {
            val o = results.getJSONObject(i)
            val type = o.optString("media_type").clean() ?: defaultType ?: continue
            if (type != "movie" && type != "tv") continue // people etc.
            val tv = type == "tv"
            out += Movie(
                id = o.getInt("id"),
                title = o.optString(if (tv) "name" else "title"),
                overview = o.optString("overview"),
                posterPath = o.optString("poster_path").clean(),
                backdropPath = o.optString("backdrop_path").clean(),
                rating = o.optDouble("vote_average", 0.0),
                year = o.optString(if (tv) "first_air_date" else "release_date").take(4),
                originalTitle = o.optString(if (tv) "original_name" else "original_title"),
                mediaType = type,
            )
        }
        return out
    }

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

    /** Movie: original_title + imdb_id. TV: original_name + imdb_id (external_ids) + seasons. */
    suspend fun details(item: Movie): Movie {
        if (item.isTv) {
            val o = get("tv/${item.id}?language=pl-PL&append_to_response=external_ids")
            val imdb = o.optJSONObject("external_ids")?.optString("imdb_id").clean() ?: o.optString("imdb_id").clean() ?: ""
            val arr = o.optJSONArray("seasons")
            val seasons = if (arr == null) emptyList() else List(arr.length()) { i ->
                val s = arr.getJSONObject(i)
                SeasonInfo(s.optInt("season_number"), s.optString("name"), s.optInt("episode_count"))
            }.filter { it.number > 0 && it.episodeCount > 0 }
            return item.copy(
                originalTitle = o.optString("original_name", item.title),
                imdbId = imdb,
                seasons = seasons,
            )
        }
        val o = get("movie/${item.id}?language=pl-PL&append_to_response=external_ids")
        val imdb = o.optString("imdb_id").clean()
            ?: o.optJSONObject("external_ids")?.optString("imdb_id").clean()
            ?: ""
        return item.copy(originalTitle = o.optString("original_title", item.title), imdbId = imdb)
    }

    /**
     * The episode after S[season]E[episode] that has already aired, or null when the user is up to date.
     * Uses the real seasons (no specials) and TMDb's last_episode_to_air, so announced-but-unaired episodes are skipped.
     */
    suspend fun nextEpisode(tvId: Int, season: Int, episode: Int): Pair<Int, Int>? {
        val o = get("tv/$tvId?language=pl-PL")
        val arr = o.optJSONArray("seasons") ?: return null
        val counts = List(arr.length()) { arr.getJSONObject(it) }
            .map { it.optInt("season_number") to it.optInt("episode_count") }
            .filter { it.first > 0 && it.second > 0 }
            .sortedBy { it.first }
        val inSeason = counts.firstOrNull { it.first == season }?.second ?: 0
        val next = if (episode < inSeason) season to episode + 1
        else counts.firstOrNull { it.first > season }?.let { it.first to 1 } ?: return null
        val last = o.optJSONObject("last_episode_to_air") ?: return next
        val lastAired = last.optInt("season_number") to last.optInt("episode_number")
        val aired = next.first < lastAired.first || (next.first == lastAired.first && next.second <= lastAired.second)
        return if (aired) next else null
    }

    /** The next released part of the movie's collection (e.g. the sequel), or null when there is none. */
    suspend fun sequel(movieId: Int): Movie? {
        val collection = get("movie/$movieId?language=pl-PL").optJSONObject("belongs_to_collection")?.optInt("id") ?: return null
        val parts = get("collection/$collection?language=pl-PL").optJSONArray("parts") ?: return null
        val dates = HashMap<Int, String>()
        for (i in 0 until parts.length()) parts.getJSONObject(i).let { dates[it.optInt("id")] = it.optString("release_date") }
        val today = java.time.LocalDate.now().toString() // ISO yyyy-MM-dd compares correctly as text
        val ordered = parseArray(parts, "movie")
            .filter { dates[it.id].orEmpty().isNotBlank() }
            .sortedBy { dates[it.id] }
        val i = ordered.indexOfFirst { it.id == movieId }
        if (i < 0) return null
        return ordered.getOrNull(i + 1)?.takeIf { dates[it.id]!! <= today }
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
