package com.tvplayer.poc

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
        movieGenre("romance", "Romans", 10749),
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
        // TMDb has no Romance genre for TV: the "romance" keyword (9840), one query like any other category
        Category("romance", "Romans", "discover/tv?language=pl-PL&sort_by=popularity.desc&with_keywords=9840&vote_count.gte=50"),
    )

    fun categories(kind: MediaKind) = if (kind == MediaKind.MOVIE) movieCategories else tvCategories

    /**
     * The endpoint of [category] with [filters] applied. Without filters it is the category's own endpoint; with
     * filters every category becomes a `discover` query that keeps what defines it (genre, release window...).
     */
    fun endpoint(kind: MediaKind, category: Category, filters: Filters, today: java.time.LocalDate): String {
        if (!filters.active) return category.endpoint
        val movie = kind == MediaKind.MOVIE
        val dateKey = if (movie) "primary_release_date" else "first_air_date"
        val p = LinkedHashMap<String, String>()
        p["language"] = "pl-PL"
        var minVotes = 50
        // what the category itself means
        Regex("""with_genres=(\d+)""").find(category.endpoint)?.let { p["with_genres"] = it.groupValues[1] }
        Regex("""with_keywords=(\d+)""").find(category.endpoint)?.let { p["with_keywords"] = it.groupValues[1] }
        when (category.id) {
            "top" -> minVotes = if (movie) 300 else 150
            "classics" -> { p["$dateKey.lte"] = "1970-12-31"; minVotes = 500 }
            "now" -> {
                p["region"] = "PL"; p["with_release_type"] = "2|3"
                p["release_date.gte"] = today.minusDays(42).toString(); p["release_date.lte"] = today.toString()
            }
            "onair" -> { p["air_date.gte"] = today.toString(); p["air_date.lte"] = today.plusDays(7).toString() }
        }
        // the filters
        filters.decade?.let { d ->
            if (d == 0) p["$dateKey.lte"] = minOf(p["$dateKey.lte"] ?: "9999", "${Filters.OLDEST_DECADE - 1}-12-31")
            else { p["$dateKey.gte"] = "$d-01-01"; p["$dateKey.lte"] = minOf(p["$dateKey.lte"] ?: "9999", "${d + 9}-12-31") }
        }
        filters.minRating?.let { p["vote_average.gte"] = "$it" }
        when (filters.sort) {
            SortBy.POPULAR -> p["sort_by"] = "popularity.desc"
            SortBy.RATING -> { p["sort_by"] = "vote_average.desc"; minVotes = maxOf(minVotes, if (movie) 200 else 100) }
            SortBy.NEWEST -> {
                p["sort_by"] = "$dateKey.desc"
                p["$dateKey.lte"] = minOf(p["$dateKey.lte"] ?: "9999", today.toString()) // nothing unreleased
                minVotes = maxOf(minVotes, 20)
            }
        }
        p["vote_count.gte"] = "$minVotes"
        return "discover/${kind.mediaType}?" + p.entries.joinToString("&") { "${it.key}=${it.value}" }
    }
}

enum class SortBy(val label: String) { POPULAR("Popularność"), RATING("Ocena"), NEWEST("Najnowsze") }

/** Browse-tab filters. [decade]: 2020, 2010... or 0 for everything before [OLDEST_DECADE]; [minRating]: 6, 7, 8. */
data class Filters(val sort: SortBy = SortBy.POPULAR, val decade: Int? = null, val minRating: Int? = null) {
    val active get() = this != Filters()
    val count get() = listOf(sort != SortBy.POPULAR, decade != null, minRating != null).count { it }

    companion object {
        const val OLDEST_DECADE = 1980
        val DECADES = listOf(2020, 2010, 2000, 1990, 1980, 0)
        val RATINGS = listOf(6, 7, 8)
        fun decadeLabel(d: Int) = if (d == 0) "Przed $OLDEST_DECADE" else "$d–" + "${(d + 9) % 100}".padStart(2, '0')
    }
}
