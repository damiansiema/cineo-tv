package com.tvplayer.poc

import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class NavLayoutTest {
    @After fun back() = AppSettings.setNav(DefaultNavPosition)

    @Test fun sideDockKeepsTheOldInsets() {
        AppSettings.setNav(NavPosition.SIDE)
        assertEquals(RailMargin + RailCollapsed + 22.dp, ContentStart)
        assertEquals(0.dp, ContentTop)
    }

    @Test fun topIslandUsesFullWidthAndStartsBelowIt() {
        AppSettings.setNav(NavPosition.TOP)
        assertEquals(48.dp, ContentStart)
        assertEquals(TopNavDimens.contentTop, ContentTop)
        assertEquals(TopNavDimens.islandHeight, IslandCollapsedHeight)
    }
}
