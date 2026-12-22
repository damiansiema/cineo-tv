package com.tvplayer.poc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagePrefsTest {
    @Test fun autoSubtitlesOnlyForEnglishLabels() {
        for (l in listOf("ENG", "EN", "English")) assertTrue(l, wantAutoSubtitles(l, enabled = true))
        for (l in listOf("PL Lektor", "PL Dubbing", "PL Napisy", "PL", "PL / EN", "Lektor AI", "", "DE", "MULTi"))
            assertFalse(l, wantAutoSubtitles(l, enabled = true))
        assertFalse(wantAutoSubtitles("ENG", enabled = false))
    }

    @Test fun subtitleLanguagesFollowSettings() {
        assertArrayEquals(SubLang.EN.codes, preferredTextLanguages("ENG", autoEnabled = true, subLang = SubLang.EN))
        assertArrayEquals(SubLang.PL.codes, preferredTextLanguages("ENG", autoEnabled = true, subLang = SubLang.PL))
        assertEquals(0, preferredTextLanguages("ENG", autoEnabled = false, subLang = SubLang.PL).size)
        assertEquals(0, preferredTextLanguages("PL Lektor", autoEnabled = true, subLang = SubLang.PL).size)
        assertEquals(0, preferredTextLanguages("PL / EN", autoEnabled = true, subLang = SubLang.PL).size)
        // a source sold as "subtitled" keeps its Polish subtitles on
        assertArrayEquals(SubLang.PL.codes, preferredTextLanguages("PL Napisy", autoEnabled = false, subLang = SubLang.EN))
    }

    @Test fun polishAudioOnlyForMultiLanguageFiles() {
        for (l in listOf("PL / EN", "MULTi", "ENG", "")) assertTrue(l, preferPolishAudio(l, AudioPref.POLISH))
        for (l in listOf("PL Lektor", "PL Dubbing", "PL", "PL Napisy")) assertFalse(l, preferPolishAudio(l, AudioPref.POLISH))
        assertFalse(preferPolishAudio("PL / EN", AudioPref.ORIGINAL))
    }

    @Test fun englishSubtitlesAreParsed() {
        val json = """{"subtitles":[{"lang":"eng","url":"https://e/1"},{"lang":"pol","url":"https://p/1"}]}"""
        assertEquals(listOf("https://e/1"), parseSubtitles(json, SubLang.EN).map { it.url })
        assertEquals("Angielski #1", parseSubtitles(json, SubLang.EN).first().label)
        assertEquals(listOf("https://p/1"), parseSubtitles(json, SubLang.PL).map { it.url })
    }
}
