package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Language labels of the TorBox plugin (new: "PL Dubbing", "Lektor AI"; the old plugin sends only the others). */
class TorBoxLabelsTest {
    private fun src(lang: String) = StreamSource(title = "Film", url = "", quality = "1080p", headers = emptyMap(), language = lang, provider = "ext:torbox_provider")

    @Test fun polishLabelsNeverGetAutoSubtitlesAndRankAsPolish() {
        for (l in listOf("PL Lektor", "PL Dubbing", "Lektor AI", "PL Napisy")) {
            assertFalse(l, isEnglishSource(l))
            assertEquals(l, 0, audioRank(src(l)))
        }
        assertTrue(isEnglishSource("ENG"))
        assertFalse(isEnglishSource("RUS"))
    }

    @Test fun lookOnTheList() {
        assertTrue(isAiLector(src("Lektor AI")))   // its own warning colour
        assertFalse(isAiLector(src("PL Dubbing")))   // the Polish (green) tag, like PL Lektor
        assertEquals("PL Dubbing", audioLabel(src("PL Dubbing")))
        assertEquals(SubLang.PL.codes.toList(), preferredTextLanguages("PL Napisy", true, SubLang.EN).toList())
        assertEquals(0, preferredTextLanguages("PL Dubbing", true, SubLang.PL).size)
        assertEquals(0, preferredTextLanguages("Lektor AI", true, SubLang.PL).size)
        assertEquals(SubLang.PL.codes.toList(), preferredTextLanguages("ENG", true, SubLang.PL).toList())
    }
}
