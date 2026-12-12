package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Autoplay never buys, the expired-link banner and what stays in the list. All data is made up. */
class SourceFlowTest {
    private fun src(host: String, owned: Boolean?, providerId: String = "ext:tb7_provider") =
        StreamSource(title = "Film.mkv", url = "https://x/$host", quality = "1080p", headers = emptyMap(), language = "PL", host = host,
            provider = "tb7", providerId = providerId, owned = owned, needsResolve = true)

    // 2. autoplay
    @Test fun autoplayOnlyForFreeOrUnknownSources() {
        assertTrue(mayAutoplay(src("a", true)))
        assertTrue(mayAutoplay(src("a", null)))
        assertFalse(mayAutoplay(src("a", false)))
        assertFalse(mayAutoplay(null))
    }

    @Test fun autoplayOfARememberedPaidHostShowsTheListInstead() {
        val pick = SourceMemory.Pick("ext:tb7_provider", "Rapidgator", "PL", "1080p")
        val chosen = chooseForAutoplay(pick, listOf(src("Rapidgator", false), src("Nitroflare", true)))
        assertEquals("Rapidgator", chosen?.host)   // the memory picks by host...
        assertFalse(mayAutoplay(chosen))           // ...but the screen does not start a paid file by itself
        assertNull(chooseForAutoplay(pick, emptyList()))
    }

    // 3. expired link
    @Test fun expiredLinkGivesPlainRedText() {
        val msg = "ValueError: [LINK WYGASŁ] Zakupiony link wygasł lub nie da się go otworzyć – wybierz inne źródło"
        assertTrue(isExpiredLink(msg))
        assertEquals("Link wygasł", resolveFailureText(src("a", true), msg))
    }

    @Test fun otherErrorsKeepTheGenericText() {
        val msg = "ValueError: [BRAK TRANSFERU] Za mało transferu na koncie tb7"
        assertFalse(isExpiredLink(msg))
        assertEquals("Nie udało się rozwiązać źródła (tb7): $msg", resolveFailureText(src("a", true), msg))
        assertFalse(isExpiredLink(null))
    }

    @Test fun expiredSourceStaysInTheListAndAsksNextTime() {
        val a = src("a", true); val b = src("b", true)
        val after = markNotOwned(listOf(a, b), a)
        assertEquals(2, after.size)
        assertEquals(listOf(false, true), after.map { it.owned })
        assertEquals(listOf("a", "b"), after.map { it.host })
        assertTrue(needsPurchaseConfirm(after[0]))     // the ordinary confirmation window
        assertFalse(needsPurchaseConfirm(after[1]))
    }
}
