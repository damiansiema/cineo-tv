package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Kontynuuj oglądanie": which source starts again (no stream addresses: url is a placeholder). */
class ResumeSourceTest {
    private fun s(provider: String, lang: String, q: String, title: String = "Film.2020.$q.$lang") =
        StreamSource(title = title, url = "", quality = q, headers = emptyMap(), language = lang, host = "h", providerId = provider, provider = provider)
    private fun pick(provider: String, lang: String, q: String, title: String = "") = SourceMemory.Pick(provider, "h", lang, q, title)

    private val sameFile = s("ext:a_provider", "PL Lektor", "1080p", "Plik.A.1080p")
    private val other = s("ext:a_provider", "PL Lektor", "1080p", "Plik.B.1080p")
    private val eng = s("ext:a_provider", "ENG", "1080p")

    @Test fun a_sameSource() {
        val r = chooseResume(pick("ext:a_provider", "PL Lektor", "1080p", "Plik.A.1080p"), listOf(other, eng, sameFile), exact = true)
        assertEquals(sameFile to ResumeMatch.SAME, r)
    }

    @Test fun a_notForAnotherEpisode() {
        val r = chooseResume(pick("ext:a_provider", "PL Lektor", "1080p", "Plik.A.1080p"), listOf(other, sameFile), exact = false)
        assertEquals(other to ResumeMatch.SAME_PROVIDER, r) // the first fitting one, no file name match
    }

    @Test fun b_sameProviderLanguageQuality() {
        val r = chooseResume(pick("ext:a_provider", "PL Lektor", "1080p", "Zniknął"), listOf(eng, s("ext:b_provider", "PL Lektor", "1080p"), other), exact = true)
        assertEquals(other to ResumeMatch.SAME_PROVIDER, r)
    }

    @Test fun c_anyProviderLanguageQuality() {
        val b = s("ext:b_provider", "PL Lektor", "1080p")
        val r = chooseResume(pick("ext:a_provider", "PL Lektor", "1080p"), listOf(eng, s("ext:a_provider", "PL Lektor", "720p"), b), exact = false)
        assertEquals(b to ResumeMatch.SAME_LANGUAGE_QUALITY, r)
    }

    @Test fun d_sameLanguageNearestQuality() {
        val q720 = s("ext:b_provider", "PL Dubbing", "720p")
        val q480 = s("ext:c_provider", "PL Dubbing", "480p")
        val r = chooseResume(pick("ext:a_provider", "PL Dubbing", "1080p"), listOf(q480, s("ext:a_provider", "ENG", "1080p"), q720), exact = false)
        assertEquals(q720 to ResumeMatch.SAME_LANGUAGE, r)
    }

    @Test fun e_oldChoiceWhenNothingSimilar() {
        val p = pick("ext:a_provider", "ENG", "1080p")
        val pl = s("ext:a_provider", "PL Lektor", "720p")
        assertNull(chooseResume(p, listOf(pl), exact = false))
        assertEquals(pl to null, resumeOrDefault(p, listOf(pl), exact = false)) // the old choice (same provider)
    }

    @Test fun polishNeverLosesToEnglish() {
        val p = pick("ext:a_provider", "PL Lektor", "1080p")
        assertNull(resumeOrDefault(p, listOf(eng, s("ext:b_provider", "ENG", "1080p")), exact = false)) // the list, not English
        val lektorAi = s("ext:b_provider", "Lektor AI", "1080p")
        assertNull(chooseResume(p, listOf(eng, lektorAi), exact = false)) // another label is not "the same language"
    }

    @Test fun noFingerprintOldBehaviour() {
        assertNull(resumeOrDefault(null, listOf(eng, other), exact = true))
        assertNull(chooseResume(null, listOf(eng), exact = true))
    }

    @Test fun notices() {
        assertEquals("To samo źródło: PL Lektor 1080p", resumeNotice(ResumeMatch.SAME, sameFile))
        assertEquals("Poprzednie źródło niedostępne, wybrano podobne: PL Lektor 1080p", resumeNotice(ResumeMatch.SAME_LANGUAGE, other))
        assertNull(resumeNotice(null, other))
    }
}
