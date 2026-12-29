package com.tvplayer.poc

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

/** TMDb original_language reaches Movie (lists); Moje pliki use it with the same rules as the plugins. */
class OriginalLanguageTest {
    @Test fun listItemsCarryOriginalLanguage() {
        val arr = JSONArray(
            """[{"id": 1, "media_type": "movie", "title": "Seksmisja", "original_title": "Seksmisja", "original_language": "pl"},
                {"id": 2, "media_type": "tv", "name": "Biuro", "original_name": "The Office"}]"""
        )
        val items = TmdbParse.items(arr, null)
        assertEquals("pl", items[0].originalLanguage)
        assertEquals("", items[1].originalLanguage)   // missing = unknown, old behaviour
    }

    @Test fun myFilesRulesUseTheContext() {
        val name = "Seksmisja.1984.1080p.BluRay.x264.mkv"
        assertEquals("ENG", SourceLanguage.label(name, "Seksmisja 1984"))
        assertEquals("PL Audio", SourceLanguage.label(name, "Seksmisja 1984", "Seksmisja", "Seksmisja", "pl"))
        assertEquals("ENG", SourceLanguage.label("Seksmisja.1984.FRENCH.DVDRip.mkv", "", "Seksmisja", "Seksmisja", "pl"))
    }
}
