package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * TMDb parsing used by "Kontynuuj oglądanie" and the details screen. Plain JVM tests, no device needed:
 *     ./gradlew :app:testDebugUnitTest
 */
class TmdbParseTest {
    private fun tv(vararg seasons: Pair<Int, Int>, lastAired: Pair<Int, Int>? = null) = JSONObject().apply {
        put("seasons", JSONArray().apply { seasons.forEach { (n, c) -> put(JSONObject().put("season_number", n).put("episode_count", c)) } })
        if (lastAired != null) put("last_episode_to_air", JSONObject().put("season_number", lastAired.first).put("episode_number", lastAired.second))
    }

    @Test fun nextEpisodeInSameSeason() {
        assertEquals(1 to 5, TmdbParse.nextEpisode(tv(1 to 10, 2 to 8), 1, 4))
    }

    @Test fun nextEpisodeCrossesToNextSeason() {
        assertEquals(2 to 1, TmdbParse.nextEpisode(tv(1 to 10, 2 to 8), 1, 10))
    }

    @Test fun nextEpisodeSkipsSpecialsAndEmptySeasons() {
        // season 0 = specials, season 2 announced with no episodes yet, seasons listed out of order
        assertEquals(3 to 1, TmdbParse.nextEpisode(tv(3 to 6, 0 to 4, 1 to 5, 2 to 0), 1, 5))
    }

    @Test fun lastEpisodeOfSeriesHasNoNext() {
        assertNull(TmdbParse.nextEpisode(tv(1 to 10, 2 to 8), 2, 8))
    }

    @Test fun unairedEpisodeIsNotOffered() {
        // TMDb already lists all 8 episodes of season 2, but only S2E3 has aired
        assertEquals(2 to 3, TmdbParse.nextEpisode(tv(1 to 10, 2 to 8, lastAired = 2 to 3), 2, 2))
        assertNull(TmdbParse.nextEpisode(tv(1 to 10, 2 to 8, lastAired = 2 to 3), 2, 3))
        assertNull(TmdbParse.nextEpisode(tv(1 to 10, 2 to 8, lastAired = 1 to 10), 1, 10))
    }

    @Test fun nextEpisodeWithoutSeasons() {
        assertNull(TmdbParse.nextEpisode(JSONObject(), 1, 1))
    }

    private fun part(id: Int, title: String, date: String?) =
        JSONObject().put("id", id).put("title", title).put("release_date", date ?: JSONObject.NULL)

    private val trilogy = JSONArray()
        .put(part(3, "Część 3", "2010-05-01"))   // out of order on purpose
        .put(part(1, "Część 1", "2001-01-01"))
        .put(part(2, "Część 2", "2005-03-01"))
        .put(part(9, "Bez daty", null))
        .put(part(4, "Część 4", "2030-01-01"))   // announced

    @Test fun sequelIsTheNextReleasedPart() {
        assertEquals(2, TmdbParse.sequel(1, trilogy, "2026-12-05")?.id)
        assertEquals("Część 3", TmdbParse.sequel(2, trilogy, "2026-12-05")?.title)
    }

    @Test fun unreleasedSequelIsNotOffered() {
        assertNull(TmdbParse.sequel(3, trilogy, "2026-12-05"))
        assertEquals(4, TmdbParse.sequel(3, trilogy, "2030-01-01")?.id)
    }

    @Test fun movieOutsideCollectionHasNoSequel() {
        assertNull(TmdbParse.sequel(42, trilogy, "2026-12-05"))
        assertNull(TmdbParse.sequel(9, trilogy, "2026-12-05")) // the undated part itself
    }

    @Test fun castFollowsBillingOrder() {
        val credits = JSONObject().put("cast", JSONArray()
            .put(JSONObject().put("id", 2).put("name", "B").put("order", 1))
            .put(JSONObject().put("id", 1).put("name", "A").put("order", 0).put("profile_path", "/a.jpg"))
            .put(JSONObject().put("id", 1).put("name", "A").put("order", 5))   // same actor, second role
            .put(JSONObject().put("id", 3).put("name", "").put("order", 2)))
        val cast = TmdbParse.cast(credits)
        assertEquals(listOf("A", "B"), cast.map { it.name })
        assertEquals("https://image.tmdb.org/t/p/w185/a.jpg", cast[0].profileUrl)
        assertEquals(emptyList<CastMember>(), TmdbParse.cast(null))
    }

    private fun video(key: String, type: String, official: Boolean, lang: String, site: String = "YouTube") =
        JSONObject().put("key", key).put("type", type).put("official", official).put("iso_639_1", lang).put("site", site)

    @Test fun trailerPrefersOfficialPolishTrailer() {
        val videos = JSONObject().put("results", JSONArray()
            .put(video("teaser", "Teaser", true, "pl"))
            .put(video("fan", "Trailer", false, "pl"))
            .put(video("en", "Trailer", true, "en"))
            .put(video("pl", "Trailer", true, "pl"))
            .put(video("vimeo", "Trailer", true, "pl", site = "Vimeo"))
            .put(video("clip", "Clip", true, "pl")))
        assertEquals("pl", TmdbParse.trailerKey(videos))
    }

    @Test fun teaserWhenNoTrailer() {
        val videos = JSONObject().put("results", JSONArray().put(video("t", "Teaser", false, "en")).put(video("c", "Featurette", true, "pl")))
        assertEquals("t", TmdbParse.trailerKey(videos))
        assertNull(TmdbParse.trailerKey(JSONObject().put("results", JSONArray())))
    }

    @Test fun personCreditsSortedByPopularityWithoutPeopleOrDuplicates() {
        val combined = JSONObject().put("cast", JSONArray()
            .put(JSONObject().put("id", 1).put("media_type", "movie").put("title", "Mało znany").put("popularity", 1.5))
            .put(JSONObject().put("id", 2).put("media_type", "tv").put("name", "Hit").put("popularity", 90.0))
            .put(JSONObject().put("id", 2).put("media_type", "tv").put("name", "Hit").put("popularity", 90.0))
            .put(JSONObject().put("id", 1).put("media_type", "tv").put("name", "Inny serial o id 1").put("popularity", 10.0)))
        assertEquals(listOf("Hit", "Inny serial o id 1", "Mało znany"), TmdbParse.personCredits(combined).map { it.title })
    }

    @Test fun itemsSkipPeopleAndBrokenRows() {
        val results = JSONArray()
            .put(JSONObject().put("id", 1).put("media_type", "movie").put("title", "Film").put("release_date", "1999-03-31").put("poster_path", "/p.jpg"))
            .put(JSONObject().put("id", 2).put("media_type", "tv").put("name", "Serial").put("first_air_date", "2008-01-20").put("poster_path", JSONObject.NULL))
            .put(JSONObject().put("id", 3).put("media_type", "person").put("name", "Aktor"))
            .put(JSONObject().put("title", "bez id"))
        val items = TmdbParse.items(results, null)
        assertEquals(listOf("Film", "Serial"), items.map { it.title })
        assertEquals("1999", items[0].year)
        assertEquals("https://image.tmdb.org/t/p/w342/p.jpg", items[0].posterUrl)
        assertEquals("tv", items[1].mediaType)
        assertNull(items[1].posterPath) // JSON null is not the string "null"
        // endpoints without media_type use the default
        assertEquals("tv", TmdbParse.items(JSONArray().put(JSONObject().put("id", 9).put("name", "X")), "tv").single().mediaType)
        assertEquals(0, TmdbParse.items(JSONArray().put(JSONObject().put("id", 9)), null).size)
    }

    @Test fun movieJsonRoundTrip() {
        val m = Movie(id = 5, title = "Tytuł", overview = "Opis", posterPath = "/p.jpg", backdropPath = null, rating = 7.5,
            year = "2020", originalTitle = "Title", mediaType = "tv", seasons = listOf(SeasonInfo(1, "S1", 8)))
        val back = TmdbParse.movieFromJson(JSONObject(TmdbParse.movieToJson(m).toString()))
        assertEquals(m.copy(seasons = emptyList()), back)
    }
}
