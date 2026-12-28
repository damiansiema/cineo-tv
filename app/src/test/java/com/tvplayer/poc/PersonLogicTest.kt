package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PersonLogicTest {
    private val today = LocalDate.of(2026, 12, 28)

    @Test fun polishDateUsesGenitiveMonths() {
        assertEquals("24 września 1957", PersonLogic.polishDate(LocalDate.of(1957, 9, 24)))
        assertEquals("1 stycznia 2000", PersonLogic.polishDate(LocalDate.of(2000, 1, 1)))
        assertEquals("31 grudnia 1999", PersonLogic.polishDate(LocalDate.of(1999, 12, 31)))
    }

    @Test fun ageCountsOnlyFullYears() {
        assertEquals(69, PersonLogic.ageYears(LocalDate.of(1957, 9, 24), today))
        assertEquals(29, PersonLogic.ageYears(LocalDate.of(1996, 12, 29), today)) // birthday tomorrow
        assertEquals(30, PersonLogic.ageYears(LocalDate.of(1996, 12, 28), today)) // birthday today
    }

    @Test fun polishYearsWord() {
        assertEquals("1 rok", PersonLogic.yearsWord(1))
        assertEquals("22 lata", PersonLogic.yearsWord(22))
        assertEquals("12 lat", PersonLogic.yearsWord(12))
        assertEquals("14 lat", PersonLogic.yearsWord(14))
        assertEquals("69 lat", PersonLogic.yearsWord(69))
        assertEquals("104 lata", PersonLogic.yearsWord(104))
        assertEquals("112 lat", PersonLogic.yearsWord(112))
    }

    @Test fun livingManAndWoman() {
        assertEquals("Urodzony: 24 września 1957 (69 lat)", PersonLogic.lifeLine(2, "1957-09-24", "", today))
        assertEquals("Urodzona: 3 stycznia 1996 (30 lat)", PersonLogic.lifeLine(1, "1996-01-03", "", today))
        // unknown gender: the default form
        assertEquals("Urodzony: 2 marca 2004 (22 lata)", PersonLogic.lifeLine(0, "2004-03-02", "", today))
    }

    @Test fun deadManAndWoman() {
        assertEquals(
            "Urodzony: 4 marca 1958 · Zmarł: 10 maja 2020 (w wieku 62 lat)",
            PersonLogic.lifeLine(2, "1958-03-04", "2020-05-10", today),
        )
        assertEquals(
            "Urodzona: 1 czerwca 1926 · Zmarła: 5 sierpnia 1962 (w wieku 36 lat)",
            PersonLogic.lifeLine(1, "1926-06-01", "1962-08-05", today),
        )
    }

    @Test fun missingDates() {
        assertNull(PersonLogic.lifeLine(2, "", "", today))
        assertNull(PersonLogic.lifeLine(1, "1957", "", today)) // not a full date
        assertEquals("Zmarła: 5 sierpnia 1962", PersonLogic.lifeLine(1, "", "1962-08-05", today))
    }

    private fun m(id: Int, type: String) = Movie(id, "t$id", "", "/p.jpg", null, 0.0, "2020", mediaType = type)

    @Test fun filterAllMoviesSeries() {
        val list = listOf(m(1, "movie"), m(2, "tv"), m(3, "movie"))
        assertEquals(listOf(1, 2, 3), PersonLogic.filter(list, PersonFilter.ALL).map { it.id })
        assertEquals(listOf(1, 3), PersonLogic.filter(list, PersonFilter.MOVIES).map { it.id })
        assertEquals(listOf(2), PersonLogic.filter(list, PersonFilter.TV).map { it.id })
        assertEquals(listOf("Wszystko", "Filmy", "Seriale"), PersonFilter.entries.map { it.label })
    }

    private fun credit(id: Int, type: String, title: String, pop: Double, poster: Boolean = true, character: String = "Rola", genres: List<Int> = emptyList()) =
        JSONObject().put("id", id).put("media_type", type).put(if (type == "tv") "name" else "title", title)
            .put("popularity", pop).put("poster_path", if (poster) "/$id.jpg" else JSONObject.NULL)
            .put("character", character).put("genre_ids", JSONArray(genres))

    @Test fun creditsDeduplicatedMostPopularFirstWithoutGuestShows() {
        val combined = JSONObject()
            .put("cast", JSONArray()
                .put(credit(1, "movie", "Mniej znany", 5.0))
                .put(credit(2, "movie", "Hit", 80.0, character = "Rola A"))
                .put(credit(2, "movie", "Hit", 80.0, character = "Rola B"))  // two roles = one entry
                .put(credit(3, "tv", "Talk show", 99.0, genres = listOf(10767)))
                .put(credit(4, "tv", "Gala", 90.0, character = "Herself - Guest"))
                .put(credit(5, "movie", "Bez plakatu", 70.0, poster = false))
                .put(credit(6, "tv", "Serial", 20.0)))
            .put("crew", JSONArray()
                .put(JSONObject(credit(2, "movie", "Hit", 80.0).toString()).put("department", "Directing"))   // role + directing = once
                .put(JSONObject(credit(7, "movie", "Wyreżyserowany", 30.0).toString()).put("department", "Directing"))
                .put(JSONObject(credit(8, "movie", "Tylko produkcja", 95.0).toString()).put("department", "Production")))
        assertEquals(
            listOf("Hit", "Wyreżyserowany", "Serial", "Mniej znany", "Bez plakatu"),
            TmdbParse.personCredits(combined).map { it.title },
        )
    }

    @Test fun biographyPolishElseEnglishElseNone() {
        fun person(pl: String, en: String?) = JSONObject().put("id", 1).put("name", "X").put("gender", 1).put("biography", pl)
            .put("translations", JSONObject().put("translations", JSONArray().apply {
                put(JSONObject().put("iso_639_1", "en").put("iso_3166_1", "GB").put("data", JSONObject().put("biography", "british")))
                if (en != null) put(JSONObject().put("iso_639_1", "en").put("iso_3166_1", "US").put("data", JSONObject().put("biography", en)))
            }))
        assertEquals("polska", TmdbParse.person(person("polska", "english")).biography)
        assertEquals("english", TmdbParse.person(person("", "english")).biography)
        assertEquals("british", TmdbParse.person(person("", null)).biography)
        assertEquals("", TmdbParse.person(JSONObject().put("id", 1).put("name", "X").put("biography", "")).biography)
    }
}
