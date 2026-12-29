package com.tvplayer.poc

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The language rules on Android's own regex engine (ICU), which differs from the JVM's: a pattern the JVM accepts can
 * fail here when the SourceLanguage object is created (1.8.0-beta: the (?U) flag -> ExceptionInInitializerError in
 * TorBox "Moje pliki"). Runs the same shared cases as the JVM test.
 */
@RunWith(AndroidJUnit4::class)
class SourceLanguageDeviceTest {
    private val cases by lazy {
        val ctx = InstrumentationRegistry.getInstrumentation().context
        val arr = JSONObject(ctx.assets.open("language_cases.json").bufferedReader().readText()).getJSONArray("cases")
        List(arr.length()) { arr.getJSONObject(it) }
    }

    @Test fun allPatternsCompileOnAndroid() {
        // touching the object compiles every pattern; an unsupported one throws here
        assertEquals("ENG", SourceLanguage.label("Film.2020.1080p.WEB-DL", ""))
        assertEquals("PL Lektor", SourceLanguage.label("Film.2020.PL.Lektor.1080p", ""))
    }

    @Test fun sharedCasesOnAndroid() {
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
}
