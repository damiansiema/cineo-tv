package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Kontynuuj oglądanie": what happens to the list when something is played, finished, marked or looked up. */
class HistoryLogicTest {
    private val film = Movie(id = 10, title = "Film", overview = "", posterPath = "/p.jpg", backdropPath = null, rating = 7.0, year = "2001")
    private val series = Movie(id = 20, title = "Serial", overview = "", posterPath = null, backdropPath = "/b.jpg", rating = 8.0, year = "2010", mediaType = "tv")
    private val other = Movie(id = 30, title = "Inny", overview = "", posterPath = null, backdropPath = null, rating = 0.0, year = "")
    private val H = HistoryLogic
    private val MIN = 60_000L

    private fun play(list: List<WatchEntry>, m: Movie, pos: Long, dur: Long, s: Int? = null, e: Int? = null, now: Long = 1000) =
        H.record(list, PlaybackInfo(m, s, e), pos, dur, now)

    @Test fun tooShortOrUnknownDurationIsIgnored() {
        assertNull(play(emptyList(), film, 4_000, 100 * MIN))
        assertNull(play(emptyList(), film, 10 * MIN, 0))
    }

    @Test fun startedMovieGoesToTheFrontOnce() {
        val a = play(emptyList(), other, 5 * MIN, 100 * MIN, now = 1)!!.entries
        val b = play(a, film, 5 * MIN, 100 * MIN, now = 2)!!.entries
        val c = play(b, film, 7 * MIN, 100 * MIN, now = 3)!!.entries
        assertEquals(listOf(10, 30), c.map { it.tmdbId })
        assertEquals(7 * MIN, c.first().positionMs)
    }

    @Test fun finishedMovieLeavesAndAsksForSequel() {
        val list = play(emptyList(), film, 50 * MIN, 100 * MIN)!!.entries
        val done = play(list, film, 95 * MIN, 100 * MIN)!!
        assertTrue(done.entries.isEmpty())
        assertEquals(10, done.findSequelOf)
        assertNull(done.findNextAfter)
    }

    @Test fun finishedEpisodeStaysAndAsksForNext() {
        val change = play(emptyList(), series, 43 * MIN, 45 * MIN, s = 1, e = 4)!!
        assertEquals(1, change.entries.size)
        assertTrue(change.entries.first().finished)
        assertEquals(4, change.findNextAfter?.episode)
        assertNull(change.findSequelOf)
    }

    @Test fun startedEpisodeDoesNotAskForNext() {
        assertNull(play(emptyList(), series, 10 * MIN, 45 * MIN, s = 1, e = 4)!!.findNextAfter)
    }

    @Test fun positionIsClampedToDuration() {
        assertEquals(45 * MIN, play(emptyList(), series, 50 * MIN, 45 * MIN, s = 1, e = 1)!!.entries.first().positionMs)
    }

    @Test fun listIsCapped() {
        var list = emptyList<WatchEntry>()
        repeat(H.MAX_ENTRIES + 5) { i -> list = play(list, film.copy(id = 100 + i), 5 * MIN, 100 * MIN)!!.entries }
        assertEquals(H.MAX_ENTRIES, list.size)
        assertEquals(100 + H.MAX_ENTRIES + 4, list.first().tmdbId) // newest kept
    }

    @Test fun resumeOnlyForTheSameEpisodeAndNotWhenFinished() {
        val list = play(emptyList(), series, 10 * MIN, 45 * MIN, s = 2, e = 3)!!.entries
        assertEquals(10 * MIN, H.resumePosition(list, series, 2, 3))
        assertNull(H.resumePosition(list, series, 2, 4))
        val done = play(emptyList(), series, 44 * MIN, 45 * MIN, s = 2, e = 3)!!.entries
        assertNull(H.resumePosition(done, series, 2, 3))
        assertNull(H.resumePosition(list, film, null, null))
    }

    @Test fun nextEpisodeAnswerMovesTheCardOn() {
        val list = play(emptyList(), series, 44 * MIN, 45 * MIN, s = 1, e = 4)!!.entries
        val moved = H.applyNextEpisode(list, 20, 1, 4, 1 to 5)!!
        val e = moved.single()
        assertTrue(e.upNext)
        assertEquals(1 to 5, e.season to e.episode)
        assertEquals(0L, e.positionMs)
        assertFalse(e.finished)
        // nothing aired after it: the series leaves the list
        assertTrue(H.applyNextEpisode(list, 20, 1, 4, null)!!.isEmpty())
    }

    @Test fun staleNextEpisodeAnswerIsIgnored() {
        val finished = play(emptyList(), series, 44 * MIN, 45 * MIN, s = 1, e = 4)!!.entries
        // meanwhile the user started S1E5
        val newer = play(finished, series, 3 * MIN, 45 * MIN, s = 1, e = 5)!!.entries
        assertNull(H.applyNextEpisode(newer, 20, 1, 4, 1 to 5))
        assertNull(H.applyNextEpisode(emptyList(), 20, 1, 4, 1 to 5))
    }

    @Test fun sequelGoesToTheFrontUnlessListed() {
        val list = play(emptyList(), other, 5 * MIN, 100 * MIN)!!.entries
        val sequel = film.copy(id = 11, title = "Film 2")
        val withSequel = H.applySequel(list, sequel, now = 5)!!
        assertEquals(listOf(11, 30), withSequel.map { it.tmdbId })
        assertTrue(withSequel.first().upNext)
        assertNull(H.applySequel(withSequel, sequel, now = 6))
    }

    @Test fun markWatched() {
        val started = play(emptyList(), series, 10 * MIN, 45 * MIN, s = 1, e = 2)!!.entries
        val change = H.markWatched(started, started.first(), now = 9)
        assertTrue(change.entries.first().finished)
        assertEquals(2, change.findNextAfter?.episode)
        // an "up next" card without a duration can be marked too
        val up = started.first().copy(positionMs = 0, durationMs = 0, upNext = true)
        assertTrue(H.markWatched(listOf(up), up, now = 9).entries.first().finished)
        val movie = play(emptyList(), film, 10 * MIN, 100 * MIN)!!.entries
        val m = H.markWatched(movie, movie.first(), now = 9)
        assertTrue(m.entries.isEmpty())
        assertEquals(10, m.findSequelOf)
    }

    @Test fun episodeTicksSurviveRewatchAndMapIsCapped() {
        var map = H.withEpisode(emptyMap(), "20:1:1", 0.5f)
        assertEquals(0.5f, map["20:1:1"])
        map = H.withEpisode(map, "20:1:1", 0.95f)
        assertEquals(1f, H.withEpisode(map, "20:1:1", 0.1f)["20:1:1"]) // rewatching keeps the tick
        assertEquals(1f, H.withEpisode(emptyMap(), "k", 3f)["k"])
        var big = emptyMap<String, Float>()
        repeat(H.MAX_EPISODES + 3) { big = H.withEpisode(big, "k$it", 0.2f) }
        assertEquals(H.MAX_EPISODES, big.size)
        assertFalse("k0" in big)
    }

    @Test fun entryJsonRoundTrip() {
        val e = play(emptyList(), series, 10 * MIN, 45 * MIN, s = 3, e = 7, now = 1234)!!.entries.first().copy(upNext = true)
        assertEquals(e, WatchEntry.fromJson(JSONObject(e.toJson().toString())))
        val m = play(emptyList(), film, 10 * MIN, 100 * MIN)!!.entries.first()
        assertEquals(m, WatchEntry.fromJson(m.toJson()))
    }

    @Test fun progressAndRemaining() {
        val e = play(emptyList(), film, 25 * MIN, 100 * MIN)!!.entries.first()
        assertEquals(0.25f, e.progress, 0.0001f)
        assertEquals(75 * MIN, e.remainingMs)
        assertEquals(0f, e.copy(durationMs = 0).progress)
    }

    @Test fun headings() {
        assertEquals("Serial S2E5", PlaybackInfo(series, 2, 5).heading)
        assertEquals("Film", PlaybackInfo(film, null, null).heading)
    }

    @Test fun nextEpisodeCard() {
        val r = NextEpisodeRules
        assertTrue(r.showCard(true, false, false, 20_000, false, 30_000))
        assertFalse(r.showCard(true, false, false, 60_000, false, 30_000))
        assertTrue(r.showCard(true, false, false, Long.MAX_VALUE, true, 30_000))  // ended, duration unknown
        assertFalse(r.showCard(false, false, false, 1_000, true, 30_000))
        assertFalse(r.showCard(true, true, false, 1_000, false, 30_000))
        assertFalse(r.showCard(true, false, true, 1_000, false, 30_000))
    }
}
