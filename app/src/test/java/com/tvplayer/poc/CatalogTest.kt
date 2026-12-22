package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class CatalogTest {
    private val today = LocalDate.of(2026, 12, 5)
    private fun movieCat(id: String) = Catalog.movieCategories.first { it.id == id }
    private fun tvCat(id: String) = Catalog.tvCategories.first { it.id == id }
    private fun params(endpoint: String) = endpoint.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=') }

    @Test fun noFiltersKeepsTheCategoryEndpoint() {
        assertEquals(movieCat("popular").endpoint, Catalog.endpoint(MediaKind.MOVIE, movieCat("popular"), Filters(), today))
        assertFalse(Filters().active)
    }

    @Test fun genreSurvivesFilters() {
        val e = Catalog.endpoint(MediaKind.MOVIE, movieCat("action"), Filters(decade = 1990), today)
        assertTrue(e.startsWith("discover/movie?"))
        val p = params(e)
        assertEquals("28", p["with_genres"])
        assertEquals("1990-01-01", p["primary_release_date.gte"])
        assertEquals("1999-12-31", p["primary_release_date.lte"])
        assertEquals("popularity.desc", p["sort_by"])
    }

    @Test fun romanceForMoviesByGenreForSeriesByKeyword() {
        assertTrue(movieCat("romance").endpoint.contains("with_genres=10749"))
        assertTrue(tvCat("romance").endpoint.contains("with_keywords=9840"))
        assertEquals("9840", params(Catalog.endpoint(MediaKind.TV, tvCat("romance"), Filters(decade = 2010), today))["with_keywords"])
    }

    @Test fun ratingSortNeedsEnoughVotes() {
        val p = params(Catalog.endpoint(MediaKind.TV, tvCat("drama"), Filters(sort = SortBy.RATING, minRating = 8), today))
        assertEquals("vote_average.desc", p["sort_by"])
        assertEquals("8", p["vote_average.gte"])
        assertEquals("100", p["vote_count.gte"])
        assertEquals("18", p["with_genres"])
    }

    @Test fun newestSkipsUnreleasedAndRespectsDecade() {
        val p = params(Catalog.endpoint(MediaKind.MOVIE, movieCat("popular"), Filters(sort = SortBy.NEWEST), today))
        assertEquals("primary_release_date.desc", p["sort_by"])
        assertEquals("2026-12-05", p["primary_release_date.lte"])
        val old = params(Catalog.endpoint(MediaKind.TV, tvCat("popular"), Filters(sort = SortBy.NEWEST, decade = 2010), today))
        assertEquals("first_air_date.desc", old["sort_by"])
        assertEquals("2019-12-31", old["first_air_date.lte"])
    }

    @Test fun classicsKeepTheirCutOff() {
        val p = params(Catalog.endpoint(MediaKind.MOVIE, movieCat("classics"), Filters(decade = 0), today))
        assertEquals("1970-12-31", p["primary_release_date.lte"])
        assertEquals("500", p["vote_count.gte"])
    }

    @Test fun nowPlayingBecomesAReleaseWindow() {
        val p = params(Catalog.endpoint(MediaKind.MOVIE, movieCat("now"), Filters(minRating = 7), today))
        assertEquals("2026-10-24", p["release_date.gte"])
        assertEquals("2026-12-05", p["release_date.lte"])
        assertEquals("PL", p["region"])
    }

    @Test fun labels() {
        assertEquals("2000–09", Filters.decadeLabel(2000))
        assertEquals("1990–99", Filters.decadeLabel(1990))
        assertEquals("Przed 1980", Filters.decadeLabel(0))
        assertEquals(2, Filters(sort = SortBy.RATING, minRating = 7).count)
    }
}
