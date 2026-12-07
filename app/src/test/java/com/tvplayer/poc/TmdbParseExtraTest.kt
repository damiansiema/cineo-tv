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
