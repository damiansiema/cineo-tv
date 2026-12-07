package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime

class PlayerLogicTest {
    @Test fun seekStepGrowsWithHold() {
        assertEquals(15_000L, PlayerLogic.seekStepMs(0))
        assertEquals(15_000L, PlayerLogic.seekStepMs(999))
        assertEquals(30_000L, PlayerLogic.seekStepMs(1_000))
        assertEquals(60_000L, PlayerLogic.seekStepMs(2_500))
        assertEquals(120_000L, PlayerLogic.seekStepMs(5_000))
        assertEquals(300_000L, PlayerLogic.seekStepMs(8_000))
        assertEquals(300_000L, PlayerLogic.seekStepMs(60_000))
    }

    @Test fun aspectCyclesAndParses() {
        assertEquals(AspectMode.FIT, AspectMode.DEFAULT)
        assertEquals(AspectMode.FILL, AspectMode.FIT.next())
        assertEquals(AspectMode.STRETCH, AspectMode.FILL.next())
        assertEquals(AspectMode.FIT, AspectMode.STRETCH.next())
        assertEquals(AspectMode.FILL, AspectMode.parse("FILL"))
        assertEquals(AspectMode.DEFAULT, AspectMode.parse(null))
        assertEquals(AspectMode.DEFAULT, AspectMode.parse("ZOOM_200"))
    }

    @Test fun shortTapIsOneJumpAndNotHeld() {
        val h = SeekHold()
        assertTrue(h.keyDown(1, 1_000, 0))
        h.keyUp(1_090)
        assertFalse(h.held(1_000 + SeekHold.HOLD_DELAY_MS))
    }

    @Test fun keyRepeatsAreOneHold() {
        val h = SeekHold()
        assertTrue(h.keyDown(1, 1_000, 0))
        assertFalse(h.keyDown(1, 1_500, 1))
        assertFalse(h.keyDown(1, 1_550, 2))
        assertTrue(h.held(3_000))
        assertEquals(60_000L, h.stepMs(3_500))
        h.keyUp(3_100)
        assertFalse(h.held(3_100 + SeekHold.STREAM_WINDOW_MS + 1))
    }

    @Test fun singleDownWithoutRepeatsIsHeldUntilUp() {
        // some remotes send one down when pressed and one up when released, nothing in between
        val h = SeekHold()
        assertTrue(h.keyDown(-1, 1_000, 0))
        assertTrue(h.held(9_000))
        assertEquals(300_000L, h.stepMs(9_000))
        h.keyUp(9_100)
        assertFalse(h.held(9_500))
    }

    @Test fun streamOfSeparatePressesIsOneHold() {
        // IR remotes: down/up pairs every ~110 ms while held, each with repeatCount 0
        val h = SeekHold()
        assertTrue(h.keyDown(1, 1_000, 0))
        var t = 1_000L
        while (t < 6_000) {
            h.keyUp(t + 50)
            t += 110
            assertFalse("press at $t", h.keyDown(1, t, 0))
            assertTrue(h.held(t + 100))
        }
        assertEquals(120_000L, h.stepMs(t))
    }

    @Test fun deliberateSecondTapAndDirectionChangeStartNewPress() {
        val h = SeekHold()
        assertTrue(h.keyDown(1, 1_000, 0))
        h.keyUp(1_080)
        assertTrue(h.keyDown(1, 1_080 + SeekHold.REPRESS_GAP_MS + 60, 0)) // a real second tap: another 10 s
        assertTrue(h.keyDown(-1, 1_300, 0))
        h.end()
        assertFalse(h.held(1_310))
        assertTrue(h.keyDown(-1, 1_400, 0))
    }

    @Test fun clampKeepsTargetInsideVideo() {
        assertEquals(0L, PlayerLogic.clampTarget(-5_000, 100_000))
        assertEquals(99_000L, PlayerLogic.clampTarget(500_000, 100_000))
        assertEquals(500_000L, PlayerLogic.clampTarget(500_000, 0)) // unknown duration (live): no upper bound
    }

    @Test fun endsAt() {
        val now = LocalTime.of(21, 30, 10)
        assertEquals("22:47", PlayerLogic.endsAt(now, positionMs = 10 * 60_000L, durationMs = 87 * 60_000L))
        assertEquals("00:15", PlayerLogic.endsAt(LocalTime.of(23, 45), 0, 30 * 60_000L)) // over midnight
        assertNull(PlayerLogic.endsAt(now, 0, 0))
        assertEquals("21:30", PlayerLogic.endsAt(now, 5_000, 1_000)) // past the end: now
    }

    @Test fun clockPadsZeros() {
        assertEquals("07:05", PlayerLogic.clock(LocalTime.of(7, 5)))
    }
}

class OmdbParseTest {
    @Test fun parsesAllScores() {
        val r = OmdbParse.ratings(JSONObject("""{"Response":"True","imdbRating":"8.0","Metascore":"74",
            "Ratings":[{"Source":"Internet Movie Database","Value":"8.0/10"},{"Source":"Rotten Tomatoes","Value":"93%"},{"Source":"Metacritic","Value":"74/100"}]}"""))!!
        assertEquals("8.0", r.imdb)
        assertEquals("93%", r.rottenTomatoes)
        assertEquals("74", r.metacritic)
    }

    @Test fun naValuesAreNull() {
        val r = OmdbParse.ratings(JSONObject("""{"Response":"True","imdbRating":"N/A","Metascore":"N/A","Ratings":[]}"""))!!
        assertNull(r.imdb); assertNull(r.rottenTomatoes); assertNull(r.metacritic)
        assertTrue(r.isEmpty)
    }

    @Test fun metascoreFallback() {
        assertEquals("61", OmdbParse.ratings(JSONObject("""{"Response":"True","Metascore":"61"}"""))!!.metacritic)
    }

    @Test fun errorResponseIsNull() {
        assertNull(OmdbParse.ratings(JSONObject("""{"Response":"False","Error":"Invalid API key!"}""")))
    }

    @Test fun diskEntryRoundTrip() {
        val r = ExternalRatings("8.0", "93%", "74")
        assertEquals(r, OmdbParse.decode(OmdbParse.encode(r, 1_000L), 2_000L))
        val partial = ExternalRatings("7.1", null, null)
        assertEquals(partial, OmdbParse.decode(OmdbParse.encode(partial, 1_000L), 2_000L))
    }

    @Test fun diskEntryExpiresAfterAWeek() {
        val r = ExternalRatings("8.0", null, null)
        val saved = 1_000_000L
        assertEquals(r, OmdbParse.decode(OmdbParse.encode(r, saved), saved + OmdbParse.DISK_TTL_MS))
        assertNull(OmdbParse.decode(OmdbParse.encode(r, saved), saved + OmdbParse.DISK_TTL_MS + 1))
        assertNull(OmdbParse.decode(OmdbParse.encode(r, saved), saved - 1)) // clock went back: ask again
    }

    @Test fun brokenDiskEntryIsIgnored() {
        assertNull(OmdbParse.decode(null, 0L))
        assertNull(OmdbParse.decode("", 0L))
        assertNull(OmdbParse.decode("not json", 0L))
        assertNull(OmdbParse.decode("""{"i":"8.0"}""", 0L)) // no time
    }
}

class RatingsLogicTest {
    @Test fun rottenTomatoesFreshFromSixty() {
        assertTrue(RatingsLogic.rtFresh("60%"))
        assertTrue(RatingsLogic.rtFresh(" 93 % "))
        assertFalse(RatingsLogic.rtFresh("59%"))
        assertFalse(RatingsLogic.rtFresh("N/A"))
    }

    @Test fun metacriticBands() {
        assertEquals(2, RatingsLogic.metacriticLevel("61"))
        assertEquals(1, RatingsLogic.metacriticLevel("60"))
        assertEquals(1, RatingsLogic.metacriticLevel("40"))
        assertEquals(0, RatingsLogic.metacriticLevel("39"))
        assertEquals(2, RatingsLogic.metacriticLevel("74/100"))
        assertEquals(1, RatingsLogic.metacriticLevel("?"))
    }
}
