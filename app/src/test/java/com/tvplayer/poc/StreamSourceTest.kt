package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Sources from the Python runner: parsing, ordering and the labels on the sources screen. */
class StreamSourceTest {
    private fun src(provider: String, lang: String, quality: String, host: String = "h", title: String = "t", url: String = "u") =
        StreamSource(title = title, url = url, quality = quality, headers = emptyMap(), language = lang, host = host, provider = provider)

    @Test fun languageRanks() {
        assertEquals(0, languageRank("PL Lektor"))
        assertEquals(0, languageRank("Polski dubbing"))
        assertEquals(0, languageRank("napisy PL"))
        assertEquals(1, languageRank("ENG"))
        assertEquals(1, languageRank("English"))
        assertEquals(2, languageRank("DE"))
        assertEquals(2, languageRank("Deplorable")) // "pl" inside a word is not Polish
        assertEquals(2, languageRank(""))
    }

    @Test fun qualityRanks() {
        assertEquals(0, qualityRank("4K"))
        assertEquals(0, qualityRank("2160p"))
        assertEquals(1, qualityRank(" 1080p "))
        assertEquals(2, qualityRank("720p"))
        assertEquals(3, qualityRank("480p"))
        assertEquals(4, qualityRank("360p"))
        assertEquals(5, qualityRank("HD"))
    }

    @Test fun sortsByLanguageThenQualityThenProvider() {
        val sorted = sortSources(listOf(
            src("b", "ENG", "1080p"),
            src("a", "PL", "720p"),
            src("z", "PL", "1080p"),
            src("a", "PL", "1080p"),
            src("x", "FR", "4K"),
        ))
        assertEquals(listOf("a:PL:1080p", "z:PL:1080p", "a:PL:720p", "b:ENG:1080p", "x:FR:4K"), sorted.map { "${it.provider}:${it.language}:${it.quality}" })
    }

    @Test fun sortIsDeterministic() {
        val list = listOf(src("a", "PL", "1080p", url = "2"), src("a", "PL", "1080p", url = "1"), src("A", "PL", "1080p", host = "a", url = "3"))
        assertEquals(sortSources(list), sortSources(list.reversed()))
    }

    @Test fun parsesRunnerOutput() {
        val json = """{"ok": true,
            "streams": [
              {"title": "B", "url": "https://b", "quality": "720p", "language": "ENG", "provider": "p2", "provider_id": "ext:p2.py"},
              {"title": "A", "url": "https://a", "quality": "1080p", "language": "PL", "provider": "p1", "host": "h",
               "headers": {"Referer": "https://r"}, "needs_resolve": true, "resolve_data": {"id": 5}, "episode_aware": false}
            ],
            "errors": [{"provider": "p3", "error": "timeout"}]}"""
        val r = parseStreamsResult(json)
        assertEquals(listOf("A", "B"), r.streams.map { it.title })
        val a = r.streams.first()
        assertEquals(mapOf("Referer" to "https://r"), a.headers)
        assertTrue(a.needsResolve)
        assertFalse(a.episodeAware)
        assertEquals(5, org.json.JSONObject(a.resolveData).getInt("id"))
        assertEquals("ext:p2.py", r.streams[1].providerId)
        assertEquals(listOf(ProviderError("p3", "timeout")), r.errors)
    }

    @Test fun runnerFailureCarriesTheTraceback() {
        try {
            parseStreamsResult("""{"ok": false, "error": "boom", "traceback": "Traceback: line 1"}""")
            fail("expected an exception")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("boom"))
            assertTrue(e.message!!.contains("Traceback"))
        }
    }

    @Test fun subtitlesShowTheProvidersOwnHostLabel() {
        val streams = listOf(
            src("maxvod", "PL", "1080p", host = "Voe", title = "maxvod · voe.sx"),
            src("maxvod", "PL", "1080p", host = "CDN", title = "maxvod · CDN"),
            src("zaluknij", "PL", "720p", host = "", title = "zaluknij · vidmoly #2"),
        )
        assertEquals(listOf("maxvod · voe.sx", "maxvod · CDN", "zaluknij · vidmoly #2"), sourceSubtitles(streams))
    }

    @Test fun subtitlesBuildTheLabelFromTheHostAndNumberOnlyDuplicates() {
        val streams = listOf(
            src("Alpha", "PL", "1080p", host = "voe.sx"),
            src("Alpha", "PL", "1080p", host = "voe.sx"),
            src("Alpha", "ENG", "1080p", host = "voe.sx"),
            src("Alpha", "PL", "1080p", host = "vidmoly", title = "y (embed)"),
        )
        assertEquals(
            listOf("alpha · voe.sx", "alpha · voe.sx #2", "alpha · voe.sx", "alpha · vidmoly (embed)"),
            sourceSubtitles(streams),
        )
    }

    @Test fun subtitlesWithoutHostNumberSourcesPerProvider() {
        val streams = listOf(
            src("Alpha", "PL", "1080p", host = "", title = "x"),
            src("Alpha", "PL", "720p", host = "", title = "y (embed)"),
            src("Beta", "PL", "720p", host = "", title = "Beta #7"),
            src("", "PL", "720p", host = "", title = "z").copy(providerId = "ext:gamma.py"),
            src("alpha", "PL", "480p", host = "", title = "w"),
        )
        assertEquals(listOf("alpha #1", "alpha #2 (embed)", "beta #7", "gamma.py #1", "alpha #3"), sourceSubtitles(streams))
    }

    @Test fun providerErrorsAreHumanized() {
        assertTrue(humanizeProviderError("HTTP 401 Unauthorized").startsWith("Brak logowania"))
        assertEquals("Przekroczono czas oczekiwania.", humanizeProviderError("ReadTimeout: timeout after 8s"))
        assertTrue(humanizeProviderError("resolveurl failed\nmore").startsWith("Błąd hostera: resolveurl failed"))
        assertEquals("first line", humanizeProviderError("first line\nsecond"))
    }
}
