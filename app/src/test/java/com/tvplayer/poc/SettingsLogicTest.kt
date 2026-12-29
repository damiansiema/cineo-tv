package com.tvplayer.poc

import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test

class SettingsLogicTest {
    private fun p(file: String, enabled: Boolean = true, cfg: Boolean = false) =
        ProviderInfo("ext:" + file.removeSuffix(".py"), file.removeSuffix(".py"), "external", file, enabled, cfg)

    @Test fun torboxRuleMatrix() {
        // signed out: the key decides
        assertEquals(true, torboxPluginDesired(false, true))
        assertEquals(false, torboxPluginDesired(false, false))
        // signed out: a leftover "account switched it off" flag is ignored
        assertEquals(true, torboxPluginDesired(false, true, accountDisabled = true))
        // signed in, key present: on when the account enables it or does not mention it, off only when it explicitly disabled it
        assertEquals(true, torboxPluginDesired(true, true, accountDisabled = false)) // enabled on the account / silent
        assertEquals(false, torboxPluginDesired(true, true, accountDisabled = true))
        // no key: off whatever the account says
        assertEquals(false, torboxPluginDesired(true, false, accountDisabled = false))
        assertEquals(false, torboxPluginDesired(true, false, accountDisabled = true))
    }

    @Test fun configIsSwitchedBothWaysByTheRule() {
        val off = withProviderEnabled(null, TorBoxPlugin.ID, false)!!
        assertNull(withProviderEnabled(off, TorBoxPlugin.ID, false))            // already off: nothing to write
        assertEquals("""{"disabled":[]}""", withProviderEnabled(off, TorBoxPlugin.ID, true))
    }

    @Test fun listHidesTorboxAndStripsSuffix() {
        val rows = buildProviderRows(listOf(p("maxvod_provider.py", cfg = true), p("torbox_provider.py"), p("a_provider.py", false)), false, AccountView())
        assertEquals(listOf("maxvod", "a"), rows.map { it.name }) // login providers first
        assertEquals(1, enabledCount(rows)); assertEquals("1 z 2 włączonych", enabledOfTotal(rows))
        assertTrue(rows.first { it.name == "maxvod" }.requiresConfig)
    }

    @Test fun loginNoteOnlyForLoginFieldsNotForSettingsOnly() {
        val login = ProviderInfo("ext:maxvod_provider", "maxvod_provider", "external", "maxvod_provider.py", true, true, requiresLogin = true)
        val domainOnly = ProviderInfo("ext:vodkong_provider", "vodkong_provider", "external", "vodkong_provider.py", true, true, requiresLogin = false)
        val rows = buildProviderRows(listOf(login, domainOnly), false, AccountView())
        val maxvod = rows.first { it.name == "maxvod" }; val vodkong = rows.first { it.name == "vodkong" }
        assertTrue(maxvod.needsLogin); assertTrue(maxvod.requiresConfig)
        assertFalse(vodkong.needsLogin); assertTrue(vodkong.requiresConfig) // gear stays, no note
        // a saved login removes the note
        assertFalse(buildProviderRows(listOf(login), false, AccountView(), withLogin = setOf("maxvod_provider.py")).single().needsLogin)
        // "Dostawcy z uwagami": only the login provider without a login
        assertEquals(listOf("maxvod" to "wymaga zalogowania do serwisu"), providerNoteList(rows, emptyMap(), emptyMap()))
        // an older runner without requires_login: as before (CREDENTIALS = login)
        assertTrue(buildProviderRows(listOf(p("old_provider.py", cfg = true)), false, AccountView()).single().needsLogin)
    }

    @Test fun signedInAddsDisabledFromAccountAndTheyWinOverLocal() {
        val view = AccountView(mapOf("a_provider.py" to "a", "b_provider.py" to "b"),
            listOf(SyncDisabled("b", "B", "b_provider.py", "x"), SyncDisabled("c", "C", "c_provider.py", "x"), SyncDisabled("t", "T", "torbox_provider.py", "x")))
        val rows = buildProviderRows(listOf(p("a_provider.py"), p("b_provider.py")), true, view)
        assertEquals(listOf("a", "b", "c"), rows.map { it.name })
        assertEquals(listOf(true, false, false), rows.map { it.enabled })
        assertNull(rows.first { it.name == "c" }.localId)
        assertEquals("c", rows.first { it.name == "c" }.accountId)
        assertEquals("1 z 3 włączonych", enabledOfTotal(rows))
        // signed out: account data ignored
        assertEquals(2, buildProviderRows(listOf(p("a_provider.py"), p("b_provider.py")), false, view).size)
    }

    @Test fun subtitles() {
        assertEquals("Nie zalogowano  ·  6 dostawców wykrytych", settingsSubtitle(false, List(6) { ProviderRow("f$it", null, null, "n", true, false) }))
        assertEquals("Konto Cineo połączone  ·  1 aktywny dostawca", settingsSubtitle(true, listOf(ProviderRow("f", null, "a", "n", true, false))))
    }

    @Test fun toggleSendsPutWithBearerAndBody() {
        var req: Request? = null
        val r = sendProviderToggle("https://x.test/", "tok", "own-3", true) { req = it; 200 to "{}" }
        assertEquals(ToggleResult.Ok, r)
        assertEquals("PUT", req!!.method); assertEquals("https://x.test/api/app/providers/own-3", req!!.url.toString())
        assertEquals("Bearer tok", req!!.header("Authorization"))
        val b = okio.Buffer().also { req!!.body!!.writeTo(it) }.readUtf8()
        assertEquals("{\"enabled\":true}", b)
    }

    @Test fun toggleResults() {
        fun r(code: Int) = sendProviderToggle("https://x.test", "t", "a", false) { code to "" }
        assertEquals(ToggleResult.Unauthorized, r(401)); assertEquals(ToggleResult.NotOnAccount, r(404))
        assertEquals(ToggleResult.RateLimited, r(429)); assertEquals(ToggleResult.Failed, r(500))
        assertEquals(ToggleResult.Failed, sendProviderToggle("https://x.test", "t", "a", false) { throw java.io.IOException("x") })
        assertEquals("Nie udało się zapisać na koncie", toggleFailureMessage(ToggleResult.Failed))
    }

    @Test fun configEdit() {
        assertEquals("{\"disabled\":[\"ext:torbox_provider\"]}", withProviderEnabled(null, "ext:torbox_provider", false))
        assertNull(withProviderEnabled(null, "ext:torbox_provider", true))
        assertNull(withProviderEnabled("{\"disabled\":[\"ext:torbox_provider\"]}", "ext:torbox_provider", false))
        assertEquals("{\"disabled\":[\"ext:a\"]}", withProviderEnabled("{\"disabled\":[\"ext:a\",\"ext:torbox_provider\"]}", "ext:torbox_provider", true))
    }

    @Test fun syncParsesDisabled() {
        val l = parseSync("""{"ok":true,"providers":[],"own":[],"disabled":[{"id":"x","name":"X","filename":"x_provider.py","section":"s"},{"id":"","filename":"bad"}]}""")
        assertEquals(listOf("x"), l.disabled.map { it.id })
    }

    @Test fun viewRoundTrip() {
        val v = AccountView(mapOf("a.py" to "a"), listOf(SyncDisabled("b", "B", "b.py", "s")))
        assertEquals(v, AccountView.fromJson(v.toJson()))
    }

    @Test fun disabledOnlyProviderGetsAccountIdAndToggleUpdatesView() {
        val view = AccountView(emptyMap(), listOf(SyncDisabled("z", "Z", "z_provider.py", "s")))
        val row = buildProviderRows(listOf(p("z_provider.py", true)), true, view).single()
        assertEquals("z", row.accountId); assertFalse(row.enabled)
        val after = view.withToggled("z", "z_provider.py", "z", true)
        assertTrue(buildProviderRows(listOf(p("z_provider.py")), true, after).single().enabled)
        assertEquals(1, after.withToggled("z", "z_provider.py", "z", false).disabled.size)
    }
}
