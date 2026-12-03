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
    private fun parseItems(root: JSONObject, defaultType: String?): List<Movie> {
        val results = root.optJSONArray("results") ?: return emptyList()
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

    /** Fetches [pages] pages of an endpoint (concurrently) and merges them without duplicates. */
    suspend fun list(endpoint: String, pages: Int = 2): List<Movie> = coroutineScope {
        val type = defaultTypeOf(endpoint)
        val sep = if ('?' in endpoint) '&' else '?'
        (1..pages).map { p -> async { parseItems(get("$endpoint${sep}page=$p"), type) } }
            .awaitAll().flatten().distinctBy { it.mediaType to it.id }
    }

    suspend fun category(c: Category, pages: Int = 2) = list(c.endpoint, pages)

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
