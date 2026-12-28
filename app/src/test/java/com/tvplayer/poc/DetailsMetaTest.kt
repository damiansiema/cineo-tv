package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsMetaTest {
    @Test fun fullPolishDate() {
        assertEquals("19 grudnia 2026", Release.fullDate("2026-12-19"))
        assertEquals("1 maja 2024", Release.fullDate("2024-05-01"))
        assertNull(Release.fullDate(""))
        assertNull(Release.fullDate("2026"))
        assertNull(Release.fullDate(null))
    }

    @Test fun genresJoinedBySlashAtMostTwo() {
        assertEquals("Dramat/Fantasy", Release.genreLabel(listOf("Dramat", "Fantasy", "Przygodowy"), 2))
        assertEquals("Dramat", Release.genreLabel(listOf("Dramat", "Fantasy"), 1))
        assertEquals("Dramat", Release.genreLabel(listOf("Dramat"), 2))
        assertEquals("Dramat/Fantasy", Release.genreLabel(listOf(" Dramat ", "", "Dramat", "Fantasy"), 2))
        assertNull(Release.genreLabel(emptyList(), 2))
        assertNull(Release.genreLabel(listOf(" "), 2))
    }

    @Test fun seasonsPlural() {
        assertEquals("1 sezon", Release.seasonsLabel(1))
        assertEquals("3 sezony", Release.seasonsLabel(3))
        assertEquals("5 sezonów", Release.seasonsLabel(5))
        assertEquals("12 sezonów", Release.seasonsLabel(12))
        assertEquals("22 sezony", Release.seasonsLabel(22))
    }

    @Test fun genresFromDetails() {
        val o = JSONObject().put("genres", JSONArray()
            .put(JSONObject().put("id", 18).put("name", "Dramat"))
            .put(JSONObject().put("id", 14).put("name", "Fantasy")))
        assertEquals(listOf("Dramat", "Fantasy"), TmdbParse.genres(o))
        assertEquals(emptyList<String>(), TmdbParse.genres(JSONObject()))
    }

    private fun dates(vararg byCountry: Pair<String, List<Pair<Int, String>>>) = JSONObject().put("results", JSONArray().apply {
        byCountry.forEach { (country, list) ->
            put(JSONObject().put("iso_3166_1", country).put("release_dates", JSONArray().apply {
                list.forEach { (type, date) -> put(JSONObject().put("type", type).put("release_date", "${date}T00:00:00.000Z")) }
            }))
        }
    })

    @Test fun moviePremierePolishCinemaFirst() {
        val o = JSONObject().put("release_date", "2026-12-15").put("release_dates", dates(
            "US" to listOf(3 to "2026-12-14"),
            "PL" to listOf(1 to "2026-12-01", 4 to "2027-03-01", 3 to "2026-12-19"),
        ))
        assertEquals("2026-12-19", TmdbParse.premiere(o, tv = false))
    }

    @Test fun moviePremiereLimitedThenMainDate() {
        val limited = JSONObject().put("release_date", "2026-12-15").put("release_dates", dates("PL" to listOf(2 to "2026-12-20")))
        assertEquals("2026-12-20", TmdbParse.premiere(limited, tv = false))
        val noPoland = JSONObject().put("release_date", "2026-12-15").put("release_dates", dates("US" to listOf(3 to "2026-12-14")))
        assertEquals("2026-12-15", TmdbParse.premiere(noPoland, tv = false))
        val onlyDigital = JSONObject().put("release_date", "2026-12-15").put("release_dates", dates("PL" to listOf(4 to "2027-02-01")))
        assertEquals("2026-12-15", TmdbParse.premiere(onlyDigital, tv = false))
        assertEquals("", TmdbParse.premiere(JSONObject(), tv = false))
    }

    @Test fun seriesPremiereIsFirstEpisode() {
        assertEquals("2026-12-25", TmdbParse.premiere(JSONObject().put("first_air_date", "2026-12-25"), tv = true))
        assertEquals("", TmdbParse.premiere(JSONObject().put("first_air_date", ""), tv = true))
    }
}
