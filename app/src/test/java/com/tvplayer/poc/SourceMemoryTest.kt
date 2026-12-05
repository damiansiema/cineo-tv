package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceMemoryTest {
    private fun src(provider: String, host: String, lang: String = "PL Lektor", quality: String = "1080p") =
        StreamSource(title = "", url = "https://$host/$provider/$lang/$quality", quality = quality, headers = emptyMap(),
            language = lang, host = host, provider = provider, providerId = provider)

    private val pick = SourceMemory.Pick("ext:a.py", "hostB", "PL Lektor", "1080p")

    @Test fun samePreferredHostWins() {
        val streams = listOf(src("ext:b.py", "hostB"), src("ext:a.py", "hostA"), src("ext:a.py", "hostB", quality = "720p"))
        assertEquals("hostB", SourceMemory.choose(pick, streams)?.host)
        assertEquals("ext:a.py", SourceMemory.choose(pick, streams)?.providerId)
    }

    @Test fun languageBeatsQualityOnOtherHosts() {
        val streams = listOf(src("ext:a.py", "x", lang = "ENG", quality = "1080p"), src("ext:a.py", "y", lang = "PL Lektor", quality = "720p"))
        assertEquals("y", SourceMemory.choose(pick, streams)?.host)
    }

    @Test fun nothingWhenProviderIsMissingOrNoMemory() {
        assertNull(SourceMemory.choose(pick, listOf(src("ext:b.py", "hostB"))))
        assertNull(SourceMemory.choose(null, listOf(src("ext:a.py", "hostB"))))
    }
}
