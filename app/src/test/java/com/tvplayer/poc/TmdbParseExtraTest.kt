package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The player's pause screen. */
class TmdbParseExtraTest {
    @Test fun pauseInfoForEpisodeUsesOrderThenGuests() {
        val ep = JSONObject("""{"name":"Pilot","overview":" Opis odcinka. ",
            "credits":{"cast":[{"name":"B","order":1},{"name":"A","order":0}],"guest_stars":[{"name":"Gość","order":0},{"name":"A","order":5}]}}""")
        val p = TmdbParse.pauseInfo(ep, isEpisode = true)
        assertEquals("Pilot", p.episodeName)
        assertEquals("Opis odcinka.", p.overview)
        assertEquals(listOf("A", "B", "Gość"), p.cast)
    }

    @Test fun pauseInfoForMovieHasNoEpisodeNameAndLimit() {
        val cast = JSONArray()
        repeat(10) { cast.put(JSONObject().put("name", "Aktor $it").put("order", it)) }
        val movie = JSONObject().put("title", "Film").put("overview", "O filmie").put("credits", JSONObject().put("cast", cast))
        val p = TmdbParse.pauseInfo(movie, isEpisode = false, castLimit = 3)
        assertEquals("", p.episodeName)
        assertEquals(listOf("Aktor 0", "Aktor 1", "Aktor 2"), p.cast)
    }

    @Test fun pauseInfoWithoutCredits() {
        val p = TmdbParse.pauseInfo(JSONObject("{}"), isEpisode = true)
        assertTrue(p.cast.isEmpty())
        assertEquals("", p.overview)
    }
}

/** The title logo shown instead of the text title. */
class TmdbLogoTest {
    private fun logos(vararg l: String) = JSONObject("""{"logos":[${l.joinToString(",")}]}""")

    @Test fun polishBeatsEnglishBeatsNoLanguage() {
        val o = logos(
            """{"file_path":"/none.png","iso_639_1":null,"vote_average":9}""",
            """{"file_path":"/en.png","iso_639_1":"en","vote_average":8}""",
            """{"file_path":"/pl.png","iso_639_1":"pl","vote_average":1}""",
        )
        assertEquals("/pl.png", TmdbParse.logoPath(o))
    }

    @Test fun bestVotedWithinLanguageAndSvgSkipped() {
        val o = logos(
            """{"file_path":"/en-low.png","iso_639_1":"en","vote_average":2}""",
            """{"file_path":"/en-svg.svg","iso_639_1":"en","vote_average":10}""",
            """{"file_path":"/en-high.png","iso_639_1":"en","vote_average":5}""",
        )
        assertEquals("/en-high.png", TmdbParse.logoPath(o))
    }

    @Test fun otherLanguagesOnlyMeansNoLogo() {
        assertEquals(null, TmdbParse.logoPath(logos("""{"file_path":"/ja.png","iso_639_1":"ja","vote_average":9}""")))
        assertEquals(null, TmdbParse.logoPath(JSONObject("{}")))
        assertEquals(null, TmdbParse.logoPath(null))
    }

    @Test fun noLanguageUsedWhenNothingBetter() {
        assertEquals("/x.png", TmdbParse.logoPath(logos("""{"file_path":"/x.png","iso_639_1":null}""")))
    }
}
