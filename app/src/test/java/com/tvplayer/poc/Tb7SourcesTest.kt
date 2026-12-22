package com.tvplayer.poc

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pills (Cineo / TorBox / TB7), the size on a row, the purchase question and the source memory. All data is made up. */
class Tb7SourcesTest {
    private fun src(providerId: String, host: String = "h", lang: String = "PL", quality: String = "1080p", size: String = "", owned: Boolean? = null) =
        StreamSource(title = "Film.2020.1080p.mkv", url = "https://$host/$providerId/$lang/$quality/$size", quality = quality, headers = emptyMap(),
            language = lang, host = host, provider = providerId.removePrefix("ext:"), providerId = providerId, size = size, owned = owned)

    // ---------- classification ----------
    @Test fun tb7RecognisedById() {
        for (id in listOf("ext:tb7_provider", "tb7_provider", "ext:tb7_provider.py", "EXT:TB7_Provider", "tb7")) assertTrue(id, isTb7Source(id))
        assertTrue(isTb7Source("", "tb7"))
        for (id in listOf("ext:torbox_provider", "ext:maxvod_provider", "ext:mytb7_provider", "ext:tb7x_provider")) assertFalse(id, isTb7Source(id))
        assertEquals(SourceTab.TB7, sourceTab(src("ext:tb7_provider")))
        assertEquals(SourceTab.TORBOX, sourceTab(src("ext:torbox_provider")))
        assertEquals(SourceTab.CINEO, sourceTab(src("ext:filman_provider")))
        assertEquals(SourceTab.TB7, tabOfProvider("ext:tb7_provider"))
    }

    // ---------- which pills are on offer ----------
    @Test fun cineoIsAlwaysThere() = assertEquals(listOf(SourceTab.CINEO), availableTabs(false, false, true))

    @Test fun torboxOnlyWithAKey() {
        assertEquals(listOf(SourceTab.CINEO, SourceTab.TORBOX), availableTabs(true, false, true))
        assertFalse(SourceTab.TORBOX in availableTabs(false, true, true))
    }

    @Test fun tb7NeedsLoginAndThePluginOn() {
        assertEquals(listOf(SourceTab.CINEO, SourceTab.TB7), availableTabs(false, true, true))
        assertEquals(listOf(SourceTab.CINEO), availableTabs(false, true, false)) // plugin switched off
        assertEquals(listOf(SourceTab.CINEO), availableTabs(false, false, true)) // no login
    }

    @Test fun allThreeInOrder() = assertEquals(SourceTab.entries, availableTabs(true, true, true))

    @Test fun aCategoryWithSourcesIsNeverHidden() {
        assertTrue(SourceTab.TB7 in availableTabs(false, false, false, listOf(src("ext:tb7_provider"))))
        assertTrue(SourceTab.TORBOX in availableTabs(false, false, true, listOf(src("torbox"))))
    }

    @Test fun oneCategoryMeansNoRowOfPills() {
        assertFalse(showTabRow(availableTabs(false, false, true)))
        assertTrue(showTabRow(availableTabs(true, false, true)))
        assertTrue(showTabRow(availableTabs(false, true, true)))
    }

    @Test fun visiblePillWithoutResultsShowsZeroAndAMessage() {
        val streams = listOf(src("ext:maxvod_provider"))
        assertEquals(0, tabCounts(streams)[SourceTab.TB7])
        assertEquals("TB7 · 0", tabLabel(SourceTab.TB7, 0))
        val (title, text) = emptyTabMessage(SourceTab.TB7, hasTorBoxKey = false)
        assertEquals("Brak źródeł TB7", title); assertTrue(text.isNotBlank())
    }

    // ---------- the tab shown first ----------
    private val all = SourceTab.entries
    @Test fun defaultIsCineo() = assertEquals(SourceTab.CINEO, defaultSourceTab(listOf(src("ext:a_provider"), src("ext:tb7_provider")), null, all))
    @Test fun rememberedCategoryWinsWhenItHasSources() =
        assertEquals(SourceTab.TB7, defaultSourceTab(listOf(src("ext:a_provider"), src("ext:tb7_provider")), SourceTab.TB7, all))
    @Test fun rememberedCategoryNotOnOfferFallsBackToCineo() {
        val streams = listOf(src("ext:a_provider"), src("ext:tb7_provider"))
        assertEquals(SourceTab.CINEO, defaultSourceTab(streams, SourceTab.TB7, listOf(SourceTab.CINEO))) // TB7 pill not on offer
        assertEquals(SourceTab.CINEO, defaultSourceTab(streams, SourceTab.TORBOX, listOf(SourceTab.CINEO, SourceTab.TB7)))
    }
    @Test fun otherCategoryWhenCineoIsEmpty() {
        assertEquals(SourceTab.TB7, defaultSourceTab(listOf(src("ext:tb7_provider")), null, all))
        assertEquals(SourceTab.TORBOX, defaultSourceTab(listOf(src("torbox"), src("ext:tb7_provider")), null, all))
    }
    @Test fun anEarlierPickedTabStaysOnlyWhileOnOffer() {
        assertEquals(SourceTab.TB7, validTab(SourceTab.TB7, all))
        assertNull(validTab(SourceTab.TB7, listOf(SourceTab.CINEO)))
        assertNull(validTab(null, all))
    }
    @Test fun focusSwitchesTheCategory() { assertTrue(shouldSwitchTab(SourceTab.CINEO, SourceTab.TB7)); assertFalse(shouldSwitchTab(SourceTab.TB7, SourceTab.TB7)) }

    // ---------- autoplay stays in its category ----------
    @Test fun autoplayFromTb7StaysInTb7() {
        val streams = listOf(src("ext:maxvod_provider", host = "voe"), src("ext:tb7_provider", host = "POBIERAJ"))
        val got = chooseForAutoplay(SourceMemory.Pick("ext:tb7_provider", "POBIERAJ", "PL", "1080p"), streams)
        assertEquals("ext:tb7_provider", got!!.providerId)
        assertNull(chooseForAutoplay(SourceMemory.Pick("ext:tb7_provider", "POBIERAJ", "PL", "1080p"), listOf(src("ext:maxvod_provider"))))
    }

    // ---------- the size on a row ----------
    @Test fun rowLineShowsTheSizeAfterTheHost() {
        val (main, extra) = rowSubtitleParts("tb7 · POBIERAJ", "9.74 GB")
        assertEquals("tb7 · POBIERAJ", main)
        assertEquals(" · 9,74 GB", extra)
        assertEquals("tb7 · POBIERAJ · 9,74 GB", main + extra)
    }
    @Test fun noSizeMeansNoSuffix() { assertNull(rowSubtitleParts("tb7 · POBIERAJ", "").second); assertNull(rowSubtitleParts("x", "   ").second) }
    @Test fun sizeTextsAreNormalised() {
        assertEquals("9,74 GB", normalizeSize("9.74 GB")); assertEquals("700 MB", normalizeSize(" 700  mb ")); assertEquals("1,5 GB", normalizeSize("1,5GiB"))
        assertEquals("coś", normalizeSize("coś"))
    }
    @Test fun sizeInGb() {
        assertEquals(9.74, sizeGb("9,74 GB")!!, 1e-9); assertEquals(0.5, sizeGb("512 MB")!!, 1e-9); assertEquals(2048.0, sizeGb("2 TB")!!, 1e-9)
        assertNull(sizeGb("")); assertNull(sizeGb("duży")); assertNull(sizeGb("12"))
    }
    @Test fun sizeAndOwnedAreReadFromTheProvider() {
        val s = parseSource(JSONObject("""{"title":"a","url":"https://h/x","size":"9.74 GB","owned":false}"""))
        assertEquals("9,74 GB", s.size); assertEquals(false, s.owned)
        val bytes = parseSource(JSONObject("""{"title":"a","url":"https://h/x","size":10459283456,"owned":true}"""))
        assertEquals("9,74 GB", bytes.size); assertEquals(true, bytes.owned)
        val none = parseSource(JSONObject("""{"title":"a","url":"https://h/x"}"""))
        assertEquals("", none.size); assertNull(none.owned)
        assertEquals("", parseSource(JSONObject("""{"title":"a","url":"https://h/x","size":null}""")).size)
    }
    @Test fun sizeDoesNotChangeTheSubtitleLabelOrDuplicates() {
        val list = listOf(src("ext:tb7_provider", host = "POBIERAJ", size = "1 GB"), src("ext:tb7_provider", host = "POBIERAJ", size = "9 GB"))
        assertEquals(listOf("tb7_provider · POBIERAJ", "tb7_provider · POBIERAJ #2"), sourceSubtitles(list))
    }

    // ---------- source memory ignores the size ----------
    @Test fun memoryDoesNotStoreOrMatchOnSize() {
        val picked = src("ext:tb7_provider", host = "POBIERAJ", size = "9,74 GB", owned = false)
        val pick = SourceMemory.pickOf(picked)
        assertEquals(SourceMemory.Pick("ext:tb7_provider", "POBIERAJ", "PL", "1080p"), pick.copy(title = "")) // no size in the pick (the file name is kept for "the same source")
        val small = src("ext:tb7_provider", host = "POBIERAJ", size = "1 GB")
        val big = src("ext:tb7_provider", host = "POBIERAJ", size = "90 GB")
        assertEquals(small, SourceMemory.choose(pick, listOf(small, big))) // equal score: the first, whatever the size
        assertEquals(big, SourceMemory.choose(pick, listOf(big, small)))
        val otherHost = src("ext:tb7_provider", host = "INNY", size = "9,74 GB")
        assertEquals(small, SourceMemory.choose(pick, listOf(otherHost, small))) // the host still decides
    }

    // ---------- the purchase question ----------
    @Test fun onlyOwnedFalseAsks() {
        assertTrue(needsPurchaseConfirm(src("ext:tb7_provider", owned = false)))
        assertFalse(needsPurchaseConfirm(src("ext:tb7_provider", owned = true)))
        assertFalse(needsPurchaseConfirm(src("ext:tb7_provider", owned = null))) // no field = no window
    }
    @Test fun questionWithTransferLeft() {
        val s = src("ext:tb7_provider", size = "9,74 GB", owned = false)
        assertEquals("Po pobraniu tego pliku zostanie Ci: 40,26 GB. Kontynuować?", purchaseQuestion(s, 50.0))
        assertEquals("Po pobraniu tego pliku zostanie Ci: 0 GB. Kontynuować?", purchaseQuestion(s, 5.0)) // never negative
    }
    @Test fun questionFallsBackToTheFileSize() {
        val s = src("ext:tb7_provider", size = "9,74 GB", owned = false)
        assertEquals("Ten plik zużyje 9,74 GB transferu. Kontynuować?", purchaseQuestion(s, null)) // transfer_info gave nothing
        assertEquals("Ten plik zużyje 0,5 GB transferu. Kontynuować?", purchaseQuestion(src("ext:tb7_provider", size = "512 MB", owned = false), null))
        assertEquals("Ten plik zużyje transfer. Kontynuować?", purchaseQuestion(src("ext:tb7_provider", owned = false), 50.0)) // size unknown: cannot subtract
    }
    @Test fun gbFormatting() { assertEquals("12,5", formatGb(12.5)); assertEquals("9,74", formatGb(9.74)); assertEquals("0", formatGb(0.0)); assertEquals("3", formatGb(3.0)) }
    @Test fun transferInfoAnswers() {
        assertEquals(12.5, parseTransferInfo("""{"ok":true,"remaining_gb":12.5}""")!!, 1e-9)
        assertNull(parseTransferInfo("""{"ok":true,"remaining_gb":null}"""))
        assertNull(parseTransferInfo("""{"ok":false}""")); assertNull(parseTransferInfo("zepsute")); assertNull(parseTransferInfo("""{"ok":true,"remaining_gb":-3}"""))
    }

    // ---------- the window: Tak, Anuluj, no answer ----------
    @Test fun takMeansGo() = runBlocking { val d = CompletableDeferred<Boolean>(); d.complete(true); assertTrue(awaitDecision(d, 1_000)) }
    @Test fun anulujMeansNoGo() = runBlocking { val d = CompletableDeferred<Boolean>(); d.complete(false); assertFalse(awaitDecision(d, 1_000)) }
    @Test fun noAnswerIsAnuluj() = runBlocking {
        val d = CompletableDeferred<Boolean>()
        val t0 = System.currentTimeMillis()
        assertFalse(awaitDecision(d, 80))
        assertTrue(System.currentTimeMillis() - t0 < 2_000)
    }
    @Test fun lateAnswerAfterTheTimeoutChangesNothing() = runBlocking {
        val d = CompletableDeferred<Boolean>()
        assertFalse(awaitDecision(d, 30)); d.complete(true); Unit // too late: the decision was already "no"
    }
    @Test fun answerArrivingWhileWaiting() = runBlocking {
        val d = CompletableDeferred<Boolean>()
        launch { kotlinx.coroutines.delay(20); d.complete(true) }
        assertTrue(awaitDecision(d, 2_000))
    }
    @Test fun timeoutIsThirtySeconds() = assertEquals(30_000L, CONFIRM_TIMEOUT_MS)

    // ---------- plugin on / off in providers_config.json ----------
    @Test fun providerEnabledInConfig() {
        assertTrue(isProviderEnabledInConfig(null, "ext:tb7_provider"))
        assertTrue(isProviderEnabledInConfig("""{"disabled":[]}""", "ext:tb7_provider"))
        assertTrue(isProviderEnabledInConfig("zepsute", "ext:tb7_provider"))
        assertFalse(isProviderEnabledInConfig("""{"disabled":["ext:tb7_provider"]}""", "ext:tb7_provider"))
        assertFalse(isProviderEnabledInConfig("""{"disabled":["EXT:TB7_PROVIDER"]}""", "ext:tb7_provider"))
        assertTrue(isProviderEnabledInConfig("""{"disabled":["ext:filman_provider"]}""", "ext:tb7_provider"))
        assertNotNull(withProviderEnabled(null, "ext:tb7_provider", false))
    }
}
