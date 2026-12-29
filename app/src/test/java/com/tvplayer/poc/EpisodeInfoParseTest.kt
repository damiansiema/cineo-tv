package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeInfoParseTest {
    private fun tr(lang: String, country: String, name: String) =
        """{"iso_639_1":"$lang","iso_3166_1":"$country","data":{"name":"$name","overview":""}}"""

    @Test
    fun polishAndEnglishTitleAndAirDate() {
        val json = """{"name":"Proszony obiad","air_date":"2008-04-10","season_number":4,"episode_number":9,
            "translations":{"translations":[${tr("pl", "PL", "Proszony obiad")},${tr("en", "GB", "Dinner Party (UK)")},${tr("en", "US", "Dinner Party")}]}}"""
        assertEquals(EpisodeInfo("Proszony obiad", "Dinner Party", "2008-04-10"), EpisodeInfoParse.parse(JSONObject(json)))
    }

    @Test
    fun genericNamesAndBadDateAreDropped() {
        val json = """{"name":"Odcinek 9","air_date":"2008","translations":{"translations":[${tr("en", "US", "Episode 9")}]}}"""
        val info = EpisodeInfoParse.parse(JSONObject(json))
        assertEquals(EpisodeInfo(), info)
        assertTrue(info.isEmpty)
    }

    @Test
    fun englishFromAnyCountryWhenNoUs() {
        val json = """{"name":"","air_date":"","translations":{"translations":[${tr("en", "GB", "Dinner Party")}]}}"""
        assertEquals(EpisodeInfo(titleEn = "Dinner Party"), EpisodeInfoParse.parse(JSONObject(json)))
    }

    @Test
    fun noTranslationsBlock() {
        assertEquals(EpisodeInfo("Proszony obiad", "", "2008-04-10"),
            EpisodeInfoParse.parse(JSONObject("""{"name":"Proszony obiad","air_date":"2008-04-10"}""")))
    }
}
