package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonBioDedupeTest {
    @Test fun everyWordDoubledIsFixed() {
        assertEquals(
            "Macaulay Culkin (ur. 26 sierpnia 1980 jako Macaulay Carson Culkin) to amerykański aktor",
            TmdbParse.dedupeName("Macaulay Macaulay Culkin Culkin (ur. 26 sierpnia 1980 jako Macaulay Carson Culkin) to amerykański aktor", "Macaulay Culkin"),
        )
    }

    @Test fun wholeNameTwiceIsFixed() {
        assertEquals("Jan Kowalski to aktor.", TmdbParse.dedupeName("Jan Kowalski Jan Kowalski to aktor.", "Jan Kowalski"))
    }

    @Test fun correctBioAndOtherRepeatsStay() {
        val ok = "Macaulay Culkin zagrał Kevina. Bardzo bardzo znany."
        assertEquals(ok, TmdbParse.dedupeName(ok, "Macaulay Culkin"))
        assertEquals("", TmdbParse.dedupeName("", "Macaulay Culkin"))
        assertEquals("Tekst", TmdbParse.dedupeName("Tekst", ""))
        // a longer word that only starts with the name is not touched
        assertEquals("Anna Annabelle", TmdbParse.dedupeName("Anna Annabelle", "Anna"))
    }

    @Test fun personParsingUsesIt() {
        val o = JSONObject().put("id", 1).put("name", "Macaulay Culkin")
            .put("biography", "Macaulay Macaulay Culkin Culkin (ur. 1980) to aktor.")
        assertEquals("Macaulay Culkin (ur. 1980) to aktor.", TmdbParse.person(o).biography)
    }
}
