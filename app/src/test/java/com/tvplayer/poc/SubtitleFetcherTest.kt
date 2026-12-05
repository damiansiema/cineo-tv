package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleFetcherTest {
    private fun entry(lang: String, url: String) = """{"id":"1","lang":"$lang","url":"$url"}"""

    @Test fun keepsOnlyPolishUniqueAndLimitsToFive() {
        val items = listOf(entry("eng", "https://s/e.srt"), entry("pol", "https://s/1.srt"), entry("pl", "https://s/2.srt"),
            entry("POL", "https://s/1.srt"), entry("pol", "https://s/3.srt"), entry("pol", "https://s/4.srt"),
            entry("pol", "https://s/5.srt"), entry("pol", "https://s/6.srt"), entry("pol", "https://s/7.srt"))
        val out = parsePolishSubtitles("""{"subtitles":[${items.joinToString(",")}]}""")
        assertEquals(listOf("https://s/1.srt", "https://s/2.srt", "https://s/3.srt", "https://s/4.srt", "https://s/5.srt"), out.map { it.url })
        assertEquals(listOf("Polski #1", "Polski #2", "Polski #3", "Polski #4", "Polski #5"), out.map { it.label })
        assertTrue(out.all { it.lang == "pl" })
    }

    @Test fun skipsBadEntriesAndSurvivesBrokenJson() {
        assertTrue(parsePolishSubtitles("not json").isEmpty())
        assertTrue(parsePolishSubtitles("{}").isEmpty())
        assertTrue(parsePolishSubtitles("""{"subtitles":[1,null,{"lang":"pol"},{"lang":"pol","url":"ftp://x"},{"lang":"eng","url":"https://e"}]}""").isEmpty())
    }

    @Test fun englishSourceDetection() {
        for (l in listOf("ENG", "EN", "eng", "English", "Oryginał", "Oryginal", "Original")) assertTrue(l, isEnglishSource(l))
        for (l in listOf("PL", "PL Lektor", "PL Dubbing", "PL Napisy", "Polski", "", "DE")) assertFalse(l, isEnglishSource(l))
    }

    @Test fun mimeByExtension() {
        assertEquals("text/vtt", subtitleMime("https://s/a.vtt"))
        assertEquals("text/vtt", subtitleMime("https://s/a.VTT?x=1"))
        assertEquals("application/x-subrip", subtitleMime("https://s/a.srt"))
        assertEquals("application/x-subrip", subtitleMime("https://s/download/12345"))
    }

    @Test fun urlsForMoviesAndSeries() {
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/movie/tt123.json", subtitlesUrl("tt123", false, null, null))
        assertEquals("https://opensubtitles-v3.strem.io/subtitles/series/tt123:2:5.json", subtitlesUrl("tt123", true, 2, 5))
        assertNull(subtitlesUrl("", false, null, null))
        assertNull(subtitlesUrl("tt123", true, null, null))
    }
}
