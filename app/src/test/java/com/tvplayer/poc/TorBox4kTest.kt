package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Pokazuj źródła 4K" (TorBox). Fictional file names, no stream addresses. */
class TorBox4kTest {
    private fun tb(title: String, q: String, lang: String = "PL Lektor") =
        StreamSource(title = title, url = "", quality = q, headers = emptyMap(), language = lang, provider = "torbox", providerId = "torbox")
    private fun other(q: String) = StreamSource(title = "Film", url = "", quality = q, headers = emptyMap(), language = "PL Lektor", provider = "ext:a_provider", providerId = "ext:a_provider")

    @Test fun recognises4k() {
        assertTrue(isUhdSource(tb("Film.2023.2160p.WEB-DL.PL", "")))
        assertTrue(isUhdSource(tb("Film.2023.PL.4K.HDR", "")))
        assertTrue(isUhdSource(tb("Film 2023 uhd BluRay PL", "")))
        assertTrue(isUhdSource(tb("Film.2023.PL", "4K")))
        assertTrue(isUhdSource(tb("Film.2023.PL", "2160p")))
        assertFalse(isUhdSource(tb("Film.2023.1080p.PL", "1080p")))
        assertFalse(isUhdSource(tb("Film.4Kids.2023.720p", "720p")))   // not a separate word
        assertFalse(isUhdSource(tb("Film.2023.21600kbps.1080p", "1080p")))
    }

    @Test fun filterOnlyHidesTorBox4kWhenOff() {
        val list = listOf(tb("Film.2160p", "4K"), tb("Film.1080p", "1080p"), other("4K"))
        val r = StreamsResult(list, emptyList())
        assertEquals(list, withoutTorBox4k(r, hide = false).streams)
        assertEquals(listOf(list[1], list[2]), withoutTorBox4k(r, hide = true).streams) // other providers stay
        val onlyUhd = StreamsResult(listOf(tb("Film.2160p", "4K")), emptyList())
        assertEquals(emptyList<StreamSource>(), withoutTorBox4k(onlyUhd, hide = true).streams) // nothing breaks
    }

    @Test fun defaultFollowsTheScreenUserChoiceWins() {
        assertTrue(supports4k(listOf(1920 to 1080, 3840 to 2160)))
        assertFalse(supports4k(listOf(1280 to 720, 1920 to 1080)))
        assertFalse(supports4k(listOf(1440 to 3200)))  // a phone held upright: 1440 lines
        assertTrue(torBox4kSetting(null, screen4k = true))
        assertFalse(torBox4kSetting(null, screen4k = false))
        assertTrue(torBox4kSetting(true, screen4k = false))
        assertFalse(torBox4kSetting(false, screen4k = true))
    }

    @Test fun continueWithRemembered4kPicksLowerQuality() {
        val pick = SourceMemory.Pick("torbox", "h", "PL Lektor", "4K", "Film.2160p")
        val streams = withoutTorBox4k(StreamsResult(listOf(tb("Film.2160p", "4K"), tb("Film.720p", "720p"), tb("Film.1080p", "1080p")), emptyList()), hide = true).streams
        val (src, match) = chooseResume(pick, streams, exact = true)!!
        assertEquals("1080p", src.quality)
        assertEquals(ResumeMatch.SAME_LANGUAGE, match)
    }

    @Test fun qualityLimitHandedToThePlugin() {
        assertEquals(1080, torboxMaxQuality(show4k = false))
        assertEquals(0, torboxMaxQuality(show4k = true))
    }
}
