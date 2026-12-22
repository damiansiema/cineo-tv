package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderNotesTest {
    private fun info(file: String, cfg: Boolean = false, on: Boolean = true) = ProviderInfo("ext:$file", file, "external", file, on, cfg)

    private val local = listOf(
        info("zeta_provider.py"), info("alfa_provider.py"), info("maxi_provider.py", cfg = true),
        info("beta_provider.py", cfg = true), info("tb7_provider.py", cfg = true), info("omega_provider.py", on = false),
    )

    @Test fun loginProvidersFirstThenRestByNameAndOrderIgnoresSwitch() {
        val rows = buildProviderRows(local, signedIn = false, view = AccountView(), withLogin = setOf("maxi_provider.py"))
        assertEquals(listOf("beta", "maxi", "alfa", "omega", "tb7", "zeta"), rows.map { it.name })
        assertEquals(listOf("beta"), rows.filter { it.needsLogin }.map { it.name }) // maxi has a login, tb7 has its own panel
        val toggled = buildProviderRows(local.map { it.copy(enabled = !it.enabled) }, false, AccountView(), setOf("maxi_provider.py"))
        assertEquals(rows.map { it.name }, toggled.map { it.name })
    }

    @Test fun oneNotePerEnabledProviderWithPriorityAndAlphabetical() {
        val rows = buildProviderRows(local, false, AccountView(), emptySet())
        val notes = providerNoteList(
            rows,
            searchNotes = mapOf("maxi" to "chwilowo niedostępny w Twojej sieci", "omega" to "zgłosił problem przy wyszukiwaniu"),
            repoNotes = mapOf("beta_provider.py" to "z repo", "zeta_provider.py" to "przerwa techniczna", "maxi_provider.py" to "z repo"),
        )
        assertEquals(
            listOf(
                "beta" to "wymaga zalogowania do serwisu",        // missing login beats the repo note
                "maxi" to "chwilowo niedostępny w Twojej sieci",  // search error beats everything
                "zeta" to "przerwa techniczna",                    // repo note
            ),
            notes,
        ) // omega is switched off: no note
        assertEquals(emptyList<Pair<String, String>>(), providerNoteList(emptyList(), mapOf("x" to "y"), emptyMap()))
    }

    @Test fun polishMessageShownAsItIsAnd403IsNotALogin() {
        assertEquals("chwilowo niedostępny w Twojej sieci", providerNote("ProviderBlocked: chwilowo niedostępny w Twojej sieci"))
        assertEquals("chwilowo niedostępny w Twojej sieci", providerNote("HTTPError: 403 Forbidden"))
        assertEquals("wymaga zalogowania do serwisu", providerNote("HTTP 401"))
    }

    @Test fun repoNotesByFileOlderServerWithout() {
        val m = JSONObject("""{"providers":[{"url":"/providers/a_provider.py","note":"  krótka   uwaga "},{"url":"https://x.y/providers/b_provider.py"},{"url":"/providers/c_provider.py","note":"${"x".repeat(150)}"}]}""")
        val n = manifestNotes(m, "https://cineo-tv.pages.dev/repo.json")
        assertEquals("krótka uwaga", n["a_provider.py"])
        assertEquals(null, n["b_provider.py"])
        assertEquals(120, n["c_provider.py"]?.length)
        assertEquals(emptyMap<String, String>(), manifestNotes(JSONObject("""{"providers":[]}"""), "https://a.b/repo.json"))
    }
}
