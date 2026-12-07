package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeGenresTest {
    @Test fun neverChosenMeansDefaults() {
        assertEquals(HomeGenres.DEFAULT, HomeGenres.parse(null))
    }

    @Test fun emptyMeansAllOff() {
        assertTrue(HomeGenres.parse("").isEmpty())
    }

    @Test fun unknownKeysAndDuplicatesIgnored() {
        assertEquals(listOf("horror", "comedy"), HomeGenres.parse("horror, nope ,comedy,horror"))
    }

    @Test fun selectedFollowsCatalogOrder() {
        assertEquals(listOf("comedy", "horror"), HomeGenres.selected(listOf("horror", "comedy")).map { it.key })
    }

    @Test fun serializeRoundTrip() {
        val keys = listOf("western", "comedy")
        assertEquals(listOf("comedy", "western"), HomeGenres.parse(HomeGenres.serialize(keys)))
    }

    @Test fun toggle() {
        assertEquals(listOf("comedy", "war"), HomeGenres.toggle(listOf("comedy"), "war"))
        assertEquals(emptyList<String>(), HomeGenres.toggle(listOf("war"), "war"))
    }

    @Test fun endpointIsMovieDiscoverWithGenre() {
        val e = HomeGenres.endpoint(HomeGenres.ALL.first { it.key == "horror" })
        assertTrue(e.startsWith("discover/movie?"))
        assertTrue("with_genres=27" in e)
        assertTrue("language=pl-PL" in e)
    }

    @Test fun keysAndIdsAreUnique() {
        assertEquals(HomeGenres.ALL.size, HomeGenres.ALL.map { it.key }.toSet().size)
        assertEquals(HomeGenres.ALL.size, HomeGenres.ALL.map { it.id }.toSet().size)
        assertTrue(HomeGenres.DEFAULT.all { k -> HomeGenres.ALL.any { it.key == k } })
    }
}

class RecentSearchesTest {
    @Test fun addPutsNewestFirstAndCollapsesCase() {
        var l = RecentSearches.add(emptyList(), "Diuna")
        l = RecentSearches.add(l, "Matrix")
        l = RecentSearches.add(l, "  diuna ")
        assertEquals(listOf("diuna", "Matrix"), l)
    }

    @Test fun tooShortIgnoredAndCapped() {
        assertTrue(RecentSearches.add(emptyList(), " a ").isEmpty())
        var l = emptyList<String>()
        repeat(20) { l = RecentSearches.add(l, "q$it") }
        assertEquals(RecentSearches.MAX, l.size)
        assertEquals("q19", l.first())
    }

    @Test fun whitespaceNormalized() {
        assertEquals(listOf("Gra o tron"), RecentSearches.add(emptyList(), "Gra   o  tron"))
    }

    @Test fun suggestionsNeedTwoCharacters() {
        assertTrue(RecentSearches.suggestions(listOf("Gra o tron"), listOf("Gra Endera"), "g").isEmpty())
    }

    @Test fun suggestionsPreferRecentPrefixAndSkipQueryItself() {
        val out = RecentSearches.suggestions(
            recent = listOf("Wielka gra", "Gra o tron", "gra", "Matrix"),
            titles = listOf("Gra o tron", "Gra Endera", "GRA"),
            query = "gra",
        )
        assertEquals(listOf("Gra o tron", "Wielka gra", "Gra Endera"), out)
    }

    @Test fun suggestionsLimit() {
        assertEquals(5, RecentSearches.suggestions(emptyList(), (1..20).map { "Film $it" }, "fi").size)
    }

    @Test fun parseIsForgiving() {
        assertTrue(RecentSearches.parse(null).isEmpty())
        assertTrue(RecentSearches.parse("not json").isEmpty())
        assertEquals(listOf("a b"), RecentSearches.parse(RecentSearches.serialize(listOf("a b", ""))))
    }
}
