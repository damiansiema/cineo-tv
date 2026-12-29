package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A failure in the language rules gives "ENG" for that file, never an error for the whole TorBox list. */
class LanguageGuardTest {
    @Test fun failingRulesGiveNullAndLogOnce() {
        languageFailureLogged = false
        val logs = mutableListOf<String>()
        val boom: () -> String = { throw ExceptionInInitializerError(IllegalStateException("x")) }
        assertNull(safeLanguage(log = { logs += it }, block = boom))
        assertNull(safeLanguage(log = { logs += it }) { throw NoClassDefFoundError("SourceLanguage") })
        assertEquals("ENG", safeLanguage(log = { logs += it }, block = boom) ?: "ENG")
        assertEquals(1, logs.size)
        assertEquals(false, logs[0].contains("Film"))
    }

    @Test fun workingRulesPassThrough() {
        assertEquals("PL Lektor", safeLanguage(log = {}) { SourceLanguage.label("Film.2020.PL.Lektor.1080p", "") })
        assertEquals(true, safeLanguage(log = {}) { SourceLanguage.multiAudio("Film.2020.MULTi.1080p", "") })
    }
}
