package com.tvplayer.poc

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseTest {
    private val today = LocalDate.of(2026, 12, 6)

    @Test fun formatsPolishDates() {
        assertEquals("12 gru 2026", Release.format("2026-12-12"))
        assertEquals("1 paź 2027", Release.format("2027-10-01"))
        assertEquals("", Release.format(""))
    }

    @Test fun upcomingByDateOrStatus() {
        assertTrue(Release.isUpcoming("2026-12-18", "", today))
        assertFalse(Release.isUpcoming("2026-12-06", "Released", today))
        assertFalse(Release.isUpcoming("2020-01-01", "In Production", today)) // premiere already happened
        assertTrue(Release.isUpcoming("", "In Production", today))
        assertTrue(Release.isUpcoming(null, "Planned", today))
        assertFalse(Release.isUpcoming("", "Released", today))
        assertFalse(Release.isUpcoming("", "", today))
    }

    @Test fun upcomingEpisodes() {
        assertTrue(Release.episodeUpcoming("2027-01-14", false, today))
        assertFalse(Release.episodeUpcoming("2026-11-01", true, today))
        assertTrue(Release.episodeUpcoming("", true, today))
        assertFalse(Release.episodeUpcoming("", false, today))
    }

    @Test fun aiLectorLabel() {
        fun s(lang: String, rd: String = "{}", title: String = "t") =
            StreamSource(title = title, url = "u", quality = "", headers = emptyMap(), language = lang, resolveData = rd)
        assertEquals("Lektor AI", audioLabel(s("PL Lektor AI")))
        assertEquals("Lektor AI", audioLabel(s("PL", """{"sound":"Lektor IVO"}""")))
        assertEquals("Lektor AI", audioLabel(s("AI")))
        assertEquals("PL Lektor", audioLabel(s("PL Lektor")))
        assertEquals("PL Dubbing", audioLabel(s("PL Dubbing")))
        assertEquals("PL Napisy", audioLabel(s("PL Napisy")))
        assertEquals("ENG", audioLabel(s("ENG", title = "Said")))
        assertEquals(0, audioRank(s("Lektor AI")))
    }
}
