package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesReturnTest {
    private val seasons = listOf(SeasonInfo(1, "Sezon 1", 8), SeasonInfo(2, "Sezon 2", 10))
    private fun mem(s: Int, e: Int) = DetailsMemory().apply { played = s to e; playedAt = 1_000 }
    private fun entry(s: Int, e: Int, pos: Long, dur: Long = 100, at: Long = 2_000, upNext: Boolean = false) =
        WatchEntry(7, "tv", "Serial", "Serial", "2020", null, null, s, e, pos, dur, at, upNext)

    @Test fun notFromThePlayerNothingChanges() = assertNull(returnTarget(DetailsMemory(), null, { _, _ -> null }, seasons))

    @Test fun stoppedHalfwaySameEpisode() = assertEquals(1 to 3, returnTarget(mem(1, 3), entry(1, 3, 40), { _, _ -> null }, seasons))

    @Test fun watchedToTheEndNextEpisode() = assertEquals(1 to 4, returnTarget(mem(1, 3), entry(1, 3, 95), { _, _ -> null }, seasons))

    @Test fun lastOfSeasonFirstOfNext() = assertEquals(2 to 1, returnTarget(mem(1, 8), entry(1, 8, 99), { _, _ -> null }, seasons))

    @Test fun lastOfSeriesStays() = assertEquals(2 to 10, returnTarget(mem(2, 10), entry(2, 10, 99), { _, _ -> null }, seasons))

    @Test fun nextEpisodeStartedByItselfCounts() = assertEquals(1 to 5, returnTarget(mem(1, 3), entry(1, 5, 20), { _, _ -> null }, seasons))

    @Test fun upNextEntryIsAlreadyTheNext() = assertEquals(1 to 4, returnTarget(mem(1, 3), entry(1, 4, 0, upNext = true), { _, _ -> null }, seasons))

    @Test fun olderHistoryIgnoredUsesEpisodeProgress() {
        val old = entry(1, 1, 50, at = 500)
        assertEquals(1 to 3, returnTarget(mem(1, 3), old, { _, _ -> null }, seasons))       // left before saving anything
        assertEquals(1 to 4, returnTarget(mem(1, 3), old, { s, e -> if (s == 1 && e == 3) 0.97f else null }, seasons))
    }
}
