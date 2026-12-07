package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteLogicTest {
    private fun m(id: Int, type: String = "movie") = Movie(id, "T$id", "", null, null, 7.0, "2020", mediaType = type)

    @Test fun rateAddsNewestFirstAndReplaces() {
        var all = TasteLogic.rate(emptyList(), m(1), 1, 10)
        all = TasteLogic.rate(all, m(2), -1, 20)
        all = TasteLogic.rate(all, m(1), -1, 30)
        assertEquals(listOf("movie:1", "movie:2"), all.map { it.key })
        assertEquals(-1, all.first().value)
    }

    @Test fun clearingRatingWithoutNoteRemovesEntry() {
        val all = TasteLogic.rate(TasteLogic.rate(emptyList(), m(1), 1, 1), m(1), 0, 2)
        assertTrue(all.isEmpty())
    }

    @Test fun noteKeepsRatingAndSurvivesClearingRating() {
        var all = TasteLogic.rate(emptyList(), m(1), 1, 1)
        all = TasteLogic.note(all, m(1), "  z dziećmi  ", 2)
        assertEquals(1, all.single().value)
        assertEquals("z dziećmi", all.single().note)
        all = TasteLogic.rate(all, m(1), 0, 3)
        assertEquals("z dziećmi", all.single().note) // only the thumbs were cleared
        all = TasteLogic.note(all, m(1), "", 4)
        assertTrue(all.isEmpty())
    }

    @Test fun noteIsCapped() {
        val all = TasteLogic.note(emptyList(), m(1), "x".repeat(500), 1)
        assertEquals(TasteLogic.MAX_NOTE, all.single().note.length)
    }

    @Test fun movieAndSeriesWithSameIdAreDifferent() {
        var all = TasteLogic.rate(emptyList(), m(5, "movie"), 1, 1)
        all = TasteLogic.rate(all, m(5, "tv"), -1, 2)
        assertEquals(2, all.size)
        assertEquals(listOf(5), TasteLogic.liked(all).map { it.id })
        assertEquals("tv", TasteLogic.disliked(all).single().mediaType)
    }

    @Test fun likedNewestFirst() {
        var all = TasteLogic.rate(emptyList(), m(1), 1, 100)
        all = TasteLogic.rate(all, m(2), 1, 300)
        all = TasteLogic.rate(all, m(3), 1, 200)
        assertEquals(listOf(2, 3, 1), TasteLogic.liked(all).map { it.id })
    }

    @Test fun forYouInterleavesDedupesAndFilters() {
        val a = listOf(m(10), m(11), m(12))
        val b = listOf(m(20), m(10), m(21))
        val out = TasteLogic.forYou(listOf(a, b), emptyList(), exclude = setOf("movie:12"))
        assertEquals(listOf(10, 20, 11, 21), out.map { it.id })
    }

    @Test fun forYouDropsWhatDislikedTitlesRecommend() {
        val liked = listOf(listOf(m(1), m(2), m(3)))
        val disliked = listOf(listOf(m(2), m(99)))
        assertEquals(listOf(1, 3), TasteLogic.forYou(liked, disliked, emptySet()).map { it.id })
    }

    @Test fun forYouRespectsLimitAndEmptyInput() {
        val many = listOf((1..100).map { m(it) })
        assertEquals(5, TasteLogic.forYou(many, emptyList(), emptySet(), limit = 5).size)
        assertTrue(TasteLogic.forYou(emptyList(), emptyList(), emptySet()).isEmpty())
    }

    @Test fun jsonRoundTrip() {
        var all = TasteLogic.rate(emptyList(), m(1, "tv"), 1, 5)
        all = TasteLogic.note(all, m(2), "notatka", 6)
        val back = TasteLogic.fromJson(TasteLogic.toJson(all, m(7)))
        assertEquals(all.map { it.key to it.value to it.note }, back.ratings.map { it.key to it.value to it.note })
        assertEquals(7, back.lastFinished?.id)
        assertNull(TasteLogic.fromJson(TasteLogic.toJson(emptyList(), null)).lastFinished)
    }

    @Test fun brokenEntriesAreSkipped() {
        val back = TasteLogic.fromJson("""{"ratings":[{"value":1},{"movie":{"id":3,"mediaType":"movie"},"value":5}]}""")
        assertEquals(1, back.ratings.size)
        assertEquals(1, back.ratings.single().value) // clamped to -1..1
    }
}
