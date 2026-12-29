package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingTest {
    private fun p(id: Int, name: String, prio: Int, logo: String? = "/$id.png") =
        JSONObject().put("provider_id", id).put("provider_name", name).put("display_priority", prio)
            .put("logo_path", logo ?: JSONObject.NULL)

    private fun details(vararg regions: Pair<String, JSONObject>) = JSONObject().put("watch/providers",
        JSONObject().put("results", JSONObject().apply { regions.forEach { (r, o) -> put(r, o) } }))

    @Test fun onlySubscriptionInPolandInDisplayOrder() {
        val pl = JSONObject()
            .put("flatrate", JSONArray().put(p(384, "Max", 5)).put(p(8, "Netflix", 1)).put(p(8, "Netflix", 1)))
            .put("rent", JSONArray().put(p(2, "Apple TV", 0)))
            .put("buy", JSONArray().put(p(3, "Google Play", 0)))
        val us = JSONObject().put("flatrate", JSONArray().put(p(15, "Hulu", 0)))
        val list = TmdbParse.streaming(details("US" to us, "PL" to pl))
        assertEquals(listOf("Netflix", "Max"), list.map { it.name })
        assertEquals("https://image.tmdb.org/t/p/w92/8.png", list.first().logoUrl)
    }

    @Test fun atMostSixWithLogos() {
        val arr = JSONArray()
        (1..9).forEach { arr.put(p(it, "S$it", it)) }
        arr.put(p(50, "Bez logo", 0, logo = null))
        val list = TmdbParse.streaming(details("PL" to JSONObject().put("flatrate", arr)))
        assertEquals(6, list.size)
        assertEquals((1..6).map { "S$it" }, list.map { it.name })
    }

    @Test fun nothingForPolandOrOnlyRentMeansEmpty() {
        assertTrue(TmdbParse.streaming(JSONObject()).isEmpty())
        assertTrue(TmdbParse.streaming(details("US" to JSONObject().put("flatrate", JSONArray().put(p(15, "Hulu", 0))))).isEmpty())
        assertTrue(TmdbParse.streaming(details("PL" to JSONObject().put("rent", JSONArray().put(p(2, "Apple TV", 0))))).isEmpty())
    }
}
