package com.tvplayer.poc

import org.junit.Assert.*
import org.junit.Test

class SourceTabsTest {
    private fun src(providerId: String, host: String = "h", lang: String = "PL", quality: String = "1080p", label: String = providerId) =
        StreamSource(title = "", url = "https://$host/$providerId/$lang/$quality", quality = quality, headers = emptyMap(),
            language = lang, host = host, provider = label, providerId = providerId)
    private fun movie(tv: Boolean, id: Int = 1) = Movie(id, "T", "", null, null, 0.0, "2020", mediaType = if (tv) "tv" else "movie")
    private fun pick(providerId: String, host: String = "h", lang: String = "PL", quality: String = "1080p") = SourceMemory.Pick(providerId, host, lang, quality)

    // ---- classification: the single TorBox rule ----
    @Test fun torboxRecognisedById() {
        assertTrue(isTorBoxSource("torbox"))                 // native "Moje pliki"
        assertTrue(isTorBoxSource("ext:torbox_provider"))    // the plugin
        assertTrue(isTorBoxSource("torbox_provider"))
        assertTrue(isTorBoxSource("ext:torbox_provider.py"))
        assertTrue(isTorBoxSource("EXT:TorBox_Provider"))
        assertTrue(isTorBoxSource("", "torbox"))             // blank id -> label
    }

    @Test fun othersAreCineo() {
        for (id in listOf("ext:maxvod_provider", "ext:filman_provider", "maxvod_provider", "ext:torbox_clone_provider", "mytorbox", "ext:notorbox_provider"))
            assertFalse(id, isTorBoxSource(id))
        assertEquals(SourceTab.CINEO, sourceTab(src("ext:maxvod_provider")))
        assertEquals(SourceTab.TORBOX, sourceTab(src("ext:torbox_provider")))
        assertEquals(SourceTab.TORBOX, sourceTab(src("torbox")))
    }

    @Test fun filteringAndCounts() {
        val all = listOf(src("torbox"), src("ext:a_provider"), src("ext:torbox_provider"), src("ext:b_provider"), src("ext:c_provider"))
        assertEquals(2, streamsFor(SourceTab.TORBOX, all).size)
        assertEquals(3, streamsFor(SourceTab.CINEO, all).size)
        assertEquals(mapOf(SourceTab.CINEO to 3, SourceTab.TORBOX to 2, SourceTab.TB7 to 0), tabCounts(all))
        assertEquals("Cineo · 3", tabLabel(SourceTab.CINEO, 3)); assertEquals("TorBox · 58", tabLabel(SourceTab.TORBOX, 58))
    }

    // ---- default tab ----
    @Test fun defaultIsCineo() = assertEquals(SourceTab.CINEO, defaultSourceTab(listOf(src("ext:a_provider"), src("torbox"))))
    @Test fun torboxWhenCineoEmptyAndTorboxNot() = assertEquals(SourceTab.TORBOX, defaultSourceTab(listOf(src("torbox"))))
    @Test fun cineoWhenBothEmpty() = assertEquals(SourceTab.CINEO, defaultSourceTab(emptyList()))
    @Test fun preferredWinsOnlyWhenItHasSources() {
        val both = listOf(src("ext:a_provider"), src("torbox"))
        assertEquals(SourceTab.TORBOX, defaultSourceTab(both, SourceTab.TORBOX))
        assertEquals(SourceTab.CINEO, defaultSourceTab(listOf(src("ext:a_provider")), SourceTab.TORBOX)) // no TorBox this time
        assertEquals(SourceTab.TORBOX, defaultSourceTab(listOf(src("torbox")), SourceTab.CINEO))          // Cineo empty -> TorBox
    }

    @Test fun emptyMessages() {
        assertEquals("TorBox nie jest połączony", emptyTabMessage(SourceTab.TORBOX, false).first)
        assertEquals("Brak źródeł TorBox", emptyTabMessage(SourceTab.TORBOX, true).first)
        assertEquals("Brak źródeł Cineo", emptyTabMessage(SourceTab.CINEO, true).first)
    }

    // ---- autoplay stays within the category ----
    @Test fun autoplayFromTorboxPicksTorboxOnly() {
        val streams = listOf(src("ext:maxvod_provider", host = "voe"), src("torbox", host = "tb", quality = "720p"))
        assertEquals("torbox", chooseForAutoplay(pick("torbox", host = "tb"), streams)!!.providerId)
    }

    @Test fun autoplayFromCineoNeverPicksTorbox() {
        val streams = listOf(src("torbox", host = "tb"), src("ext:maxvod_provider", host = "voe"))
        assertEquals("ext:maxvod_provider", chooseForAutoplay(pick("ext:maxvod_provider", host = "voe"), streams)!!.providerId)
    }

    @Test fun autoplayKeepsTheSameRulesWithinTheCategory() {
        val streams = listOf(src("ext:maxvod_provider", host = "a", quality = "720p"), src("ext:maxvod_provider", host = "b", quality = "1080p"))
        assertEquals("b", chooseForAutoplay(pick("ext:maxvod_provider", host = "b"), streams)!!.host) // same host preferred, as before
    }

    @Test fun autoplayNoFallbackToTheOtherCategory() {
        // previous episode came from TorBox, now only Cineo sources exist -> null: the list opens (on the TorBox tab) instead
        assertNull(chooseForAutoplay(pick("torbox"), listOf(src("ext:maxvod_provider"))))
        // and the other way round
        assertNull(chooseForAutoplay(pick("ext:maxvod_provider"), listOf(src("torbox"))))
        // same provider as before missing in the category -> still null (as before the change: the list is shown)
        assertNull(chooseForAutoplay(pick("ext:filman_provider"), listOf(src("ext:maxvod_provider"))))
        assertNull(chooseForAutoplay(null, listOf(src("ext:maxvod_provider"))))
    }

    // ---- session memory: the category of the last watched episode, in memory only ----
    @Test fun sessionRemembersSeriesOnly() {
        SourceTabSession.clear()
        val tv = movie(true, 7); val film = movie(false, 8)
        SourceTabSession.remember(tv, src("torbox")); SourceTabSession.remember(film, src("torbox"))
        assertEquals(SourceTab.TORBOX, SourceTabSession.last(tv))
        assertNull(SourceTabSession.last(film))
        SourceTabSession.remember(tv, src("ext:a_provider"))
        assertEquals(SourceTab.CINEO, SourceTabSession.last(tv))
        assertNull(SourceTabSession.last(movie(true, 9)))
        SourceTabSession.clear()
    }

    @Test fun nextEpisodeOpensOnThePreviousCategory() {
        SourceTabSession.clear()
        val tv = movie(true, 3)
        SourceTabSession.remember(tv, src("torbox"))                      // episode 1 played from TorBox
        val ep2 = listOf(src("ext:maxvod_provider"), src("torbox", host = "x"))
        assertEquals(SourceTab.TORBOX, defaultSourceTab(ep2, SourceTabSession.last(tv)))
        SourceTabSession.clear()
    }

    @Test fun rememberedPickUsesTheListedHostNotTheResolvedOne() {
        val listed = src("ext:maxvod_provider", host = "voe.sx", quality = "1080p")
        val resolved = listed.copy(host = "Latencywriter-uplink", quality = "720p", listed = listed)
        assertEquals(SourceMemory.Pick("ext:maxvod_provider", "voe.sx", "PL", "1080p"), SourceMemory.pickOf(resolved))
        // a source that never went through resolve is remembered as it is
        assertEquals(SourceMemory.Pick("torbox", "h", "PL", "1080p"), SourceMemory.pickOf(src("torbox")))
    }

    @Test fun autoplayThenPicksTheSameHostAgain() {
        val listed = src("ext:maxvod_provider", host = "voe.sx")
        val pick = SourceMemory.pickOf(listed.copy(host = "Latencywriter-uplink", listed = listed))
        val next = listOf(src("ext:maxvod_provider", host = "doodstream"), src("ext:maxvod_provider", host = "voe.sx"))
        assertEquals("voe.sx", chooseForAutoplay(pick, next)!!.host)
    }
}

class SourceTabFocusTest {
    @org.junit.Test fun focusOnOtherPillSwitchesCategory() {
        assert(shouldSwitchTab(SourceTab.CINEO, SourceTab.TORBOX))
        assert(shouldSwitchTab(SourceTab.TORBOX, SourceTab.CINEO))
    }
    @org.junit.Test fun focusOnActivePillChangesNothing() {
        assert(!shouldSwitchTab(SourceTab.CINEO, SourceTab.CINEO))
        assert(!shouldSwitchTab(SourceTab.TORBOX, SourceTab.TORBOX))
    }
}
