package com.tvplayer.poc

import androidx.compose.ui.unit.dp
import com.tvplayer.poc.ui.tileWidth
import com.tvplayer.poc.ui.windowStart
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TileWindowTest {
    @Test fun focusInsideWindowDoesNotScroll() {
        for (i in 0..6) assertNull(windowStart(0, i, 7))
    }

    @Test fun focusPastRightEdgeMovesOneTile() {
        assertEquals(1, windowStart(0, 7, 7))
        assertEquals(2, windowStart(1, 8, 7))
    }

    @Test fun focusPastLeftEdgeMovesBackOneTile() {
        assertEquals(1, windowStart(2, 1, 7))
    }

    @Test fun wholeTilesFillTheTopModeRow() {
        // 960 dp screen − 2 × 48 dp margins − 2 × 4 dp focus rim room
        val available = 960.dp - 96.dp - 8.dp
        val w = tileWidth(available, TopNavDimens.homeRowVisible, TopNavDimens.homeRowGap)
        assertEquals(available.value, (w * TopNavDimens.homeRowVisible + TopNavDimens.homeRowGap * (TopNavDimens.homeRowVisible - 1)).value, 0.01f)
        assert(w.value in 105f..118f) { "poster width $w" }
    }
}
