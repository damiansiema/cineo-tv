package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as the plugins' cineresolvers.language_info (site repo: tests/fixtures/language_cases.json). */
class SourceLanguageTest {
    private val cases by lazy {
        val text = javaClass.classLoader!!.getResource("language_cases.json")!!.readText()
        val arr = JSONObject(text).getJSONArray("cases")
        List(arr.length()) { arr.getJSONObject(it) }
    }

    @Test fun sharedCases() {
        assertTrue(cases.size >= 60)
        val wrong = cases.mapNotNull { c ->
            val name = c.getString("name"); val desc = c.getString("description")
            val ti = c.optString("title"); val ot = c.optString("original_title"); val ol = c.optString("original_language")
            val got = SourceLanguage.label(name, desc, ti, ot, ol) to SourceLanguage.multiAudio(name, desc, ti, ot, ol)
            val want = c.getString("language") to c.getBoolean("multi_audio")
            if (got != want) "${c.getString("note")}: $name -> $got, oczekiwano $want" else null
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun plainPlLabelIsPolishAudio() {
        assertEquals(0, languageRank("PL"))
        assertEquals(0, languageRank("PL Audio"))
        assertFalse(wantAutoSubtitles("PL Audio", enabled = true))
        assertFalse(preferPolishAudio("PL Audio", AudioPref.POLISH))
        assertTrue(preferPolishAudio("PL Audio", AudioPref.POLISH, multiAudio = true))
        assertFalse(wantAutoSubtitles("PL", enabled = true))
        assertFalse(preferPolishAudio("PL", AudioPref.POLISH))
        // a MULTi file: the "Język dźwięku w plikach MULTi" choice applies
        assertTrue(preferPolishAudio("PL", AudioPref.POLISH, multiAudio = true))
        assertTrue(preferPolishAudio("PL Lektor", AudioPref.POLISH, multiAudio = true))
        assertFalse(preferPolishAudio("PL", AudioPref.ORIGINAL, multiAudio = true))
    }

    @Test fun multiAudioParsedFromSource() {
        val o = JSONObject().put("title", "t").put("url", "u").put("language", "PL").put("multi_audio", true)
        assertTrue(parseSource(o).multiAudio)
        assertFalse(parseSource(JSONObject().put("title", "t").put("url", "u")).multiAudio)
        val viaResolveData = JSONObject().put("title", "t").put("url", "u").put("resolve_data", JSONObject().put("multi_audio", true))
        assertTrue(parseSource(viaResolveData).multiAudio)
    }

    @Test fun torrentHashesMaskedInLogs() {
        val hash = "0123456789abcdef0123456789abcdef01234567"
        val masked = LogMask.mask("""{"magnet": "magnet:?xt=urn:btih:$hash&dn=Film", "h": "$hash"}""")
        assertFalse(hash in masked)
        assertTrue("dn=Film" in masked)
    }
}
