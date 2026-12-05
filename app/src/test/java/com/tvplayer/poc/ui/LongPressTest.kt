package com.tvplayer.poc.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** OK on the remote: short press = click, held = menu, never both. */
class LongPressTest {
    @Test fun shortPressClicks() {
        val lp = LongPress(600)
        assertEquals(LongPress.Action.NONE, lp.down(0, 1000))
        assertEquals(LongPress.Action.CLICK, lp.up())
    }

    @Test fun shortPressWithAFewRepeatsStillClicks() {
        val lp = LongPress(600)
        lp.down(0, 1000)
        assertEquals(LongPress.Action.NONE, lp.down(1, 1400))
        assertEquals(LongPress.Action.CLICK, lp.up())
    }

    @Test fun holdOpensMenuOnceAndReleaseDoesNotClick() {
        val lp = LongPress(600)
        lp.down(0, 1000)
        assertEquals(LongPress.Action.NONE, lp.down(1, 1500))
        assertEquals(LongPress.Action.LONG_CLICK, lp.down(2, 1600))
        assertEquals(LongPress.Action.NONE, lp.down(3, 1650))
        assertEquals(LongPress.Action.NONE, lp.down(4, 2500))
        assertEquals(LongPress.Action.NONE, lp.up())
    }

    @Test fun nextPressAfterLongPressWorksAgain() {
        val lp = LongPress(600)
        lp.down(0, 0); lp.down(1, 700); lp.up()
        lp.down(0, 5000)
        assertEquals(LongPress.Action.CLICK, lp.up())
    }

    @Test fun releaseWithoutPressDoesNothing() {
        // the KeyDown went to another screen (e.g. OK pressed on the previous screen)
        assertEquals(LongPress.Action.NONE, LongPress(600).up())
    }

    @Test fun repeatsWithoutTheFirstDownStartTheTimer() {
        // focus arrived while OK was already held: do not open the menu instantly
        val lp = LongPress(600)
        assertEquals(LongPress.Action.NONE, lp.down(7, 10_000))
        assertEquals(LongPress.Action.NONE, lp.down(8, 10_300))
        assertEquals(LongPress.Action.LONG_CLICK, lp.down(9, 10_650))
    }

    @Test fun cancelForgetsThePress() {
        val lp = LongPress(600)
        lp.down(0, 0)
        lp.cancel()
        assertEquals(LongPress.Action.NONE, lp.up())
    }

    @Test fun dialogIgnoresTheHeldPressThatOpenedIt() {
        val gate = FreshPressGate()
        assertFalse(gate.allow(down = true, repeatCount = 5))  // still held
        assertFalse(gate.allow(down = false, repeatCount = 0)) // its release
        assertTrue(gate.allow(down = true, repeatCount = 0))   // a new press
        assertTrue(gate.allow(down = false, repeatCount = 0))
        assertTrue(gate.allow(down = true, repeatCount = 3))
    }
}
