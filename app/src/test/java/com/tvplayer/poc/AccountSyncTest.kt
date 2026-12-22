package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Cineo account: sync list parsing, what to switch off, the http rule in debug, device-code responses. */
class AccountSyncTest {
    private val sha = "a".repeat(64)
    private val sha2 = "b".repeat(64)

    // ---------- parseSync ----------

    @Test fun syncMaskedEmailOptional() {
        assertEquals("j***i@example.com", parseSync("""{"ok":true,"providers":[],"own":[],"email":"j***i@example.com"}""").email)
        assertEquals(null, parseSync("""{"ok":true,"providers":[],"own":[]}""").email)          // older server
        assertEquals(null, parseSync("""{"ok":true,"providers":[],"own":[],"email":null}""").email)
        assertEquals(null, parseSync("""{"ok":true,"providers":[],"own":[],"email":"bez-malpy"}""").email)
        val v = AccountView(email = "j***i@example.com")
        assertEquals("j***i@example.com", AccountView.fromJson(v.toJson()).email)
        assertEquals(null, AccountView.fromJson(AccountView().toJson()).email)
    }

    private val sample = """
        {"ok":true,"providers":[
          {"id":"filman_provider","name":"Filman","version":5,"url":"https://cineo-tv.pages.dev/providers/filman_provider.py","sha256":"$sha"},
          {"id":"cineresolvers","name":"cineresolvers","version":6,"url":"https://cineo-tv.pages.dev/providers/cineresolvers.py","sha256":"$sha2","library":true}
        ],"own":[
          {"id":"own-1","kind":"file","filename":"moj.py","sha256":"$sha","url":"http://10.0.2.2:8788/api/app/repos/1/code"},
          {"id":"own-2","kind":"url","url":"https://example.com/repo.json"}
        ]}
    """.trimIndent()

    @Test fun parsesProvidersLibrariesAndOwn() {
        val l = parseSync(sample)
        assertEquals(listOf("filman_provider", "cineresolvers"), l.providers.map { it.id })
        assertFalse(l.providers[0].library)
        assertTrue(l.providers[1].library)
        assertEquals(5, l.providers[0].version)
        assertEquals(listOf("file", "url"), l.own.map { it.kind })
        assertEquals("moj.py", l.own[0].filename)
        assertNull(l.own[1].sha256)
        assertTrue(l.skipped.isEmpty())
    }

    @Test fun emptyListsAreFine() {
        val l = parseSync("""{"ok":true,"providers":[],"own":[]}""")
        assertTrue(l.providers.isEmpty() && l.own.isEmpty())
    }

    @Test fun pluginWithoutValidSha256IsSkippedNotInstalled() {
        val l = parseSync("""{"ok":true,"providers":[
            {"id":"a_provider","url":"https://h/a_provider.py"},
            {"id":"b_provider","url":"https://h/b_provider.py","sha256":"XYZ"},
            {"id":"c_provider","url":"https://h/c_provider.py","sha256":"${sha.uppercase()}"}
        ],"own":[]}""")
        assertEquals(listOf("c_provider"), l.providers.map { it.id }) // an upper-case sum is normalised
        assertEquals(sha, l.providers[0].sha256)
        assertEquals(2, l.skipped.size)
    }

    @Test fun badFileNamesAreSkipped() {
        val l = parseSync("""{"ok":true,"providers":[
            {"id":"x","url":"https://h/providers/../x.txt","sha256":"$sha"},
            {"id":"y","url":"https://h/providers/","sha256":"$sha"}
        ],"own":[
            {"id":"own-1","kind":"file","filename":"../evil.py","sha256":"$sha","url":"https://h/c"},
            {"id":"own-2","kind":"file","filename":"ok.py","url":"https://h/c"},
            {"id":"own-3","kind":"weird","url":"https://h/c"},
            {"id":"own-4","kind":"url"}
        ]}""")
        assertTrue(l.providers.isEmpty())
        assertTrue(l.own.isEmpty())
        assertEquals(6, l.skipped.size)
    }

    @Test fun errorBodiesThrow() {
        for (body in listOf("not json", """{"ok":false,"error":"Brak ważnego tokenu urządzenia."}""", "")) {
            try { parseSync(body); fail("expected an exception for: $body") } catch (e: IllegalArgumentException) { /* ok */ }
        }
        try { parseSync("""{"ok":false,"error":"Brak ważnego tokenu urządzenia."}""") } catch (e: IllegalArgumentException) {
            assertEquals("Brak ważnego tokenu urządzenia.", e.message)
        }
    }

    @Test fun fileNameFromUrl() {
        assertEquals("filman_provider.py", pluginFileName("https://cineo-tv.pages.dev/providers/filman_provider.py"))
        assertEquals("a.py", pluginFileName("https://h/x/a.py?v=2"))
        assertNull(pluginFileName("https://h/x/.hidden.py"))
        assertNull(pluginFileName("https://h/x/a.txt"))
        assertNull(pluginFileName("not a url"))
    }

    // ---------- planSync: what to switch off ----------

    @Test fun planSwitchesOffOnlyWhatTheAccountDroppedAndKeepsHandInstalled() {
        // before: the account provided a, b, c; now only a and c. "manual.py" never was in managed, so it cannot appear anywhere.
        val p = planSync(setOf("a.py", "b.py", "c.py"), emptySet(), setOf("a.py", "c.py"), applyRemovals = true)
        assertEquals(setOf("b.py"), p.toDisable)
        assertEquals(emptySet<String>(), p.toEnable)
        assertEquals(setOf("a.py", "c.py"), p.managed)
        assertEquals(setOf("b.py"), p.disabledBySync)
        assertFalse("manual.py" in p.toDisable || "manual.py" in p.managed)
    }

    @Test fun planReEnablesOnlyWhatSyncSwitchedOff() {
        // b came back on the list: re-enabled. "local.py" was switched off by the user by hand: not in disabledBySync, untouched.
        val p = planSync(setOf("a.py"), setOf("b.py"), setOf("a.py", "b.py", "local.py"), applyRemovals = true)
        assertEquals(setOf("b.py"), p.toEnable)
        assertEquals(emptySet<String>(), p.toDisable)
        assertEquals(emptySet<String>(), p.disabledBySync)
        assertEquals(setOf("a.py", "b.py", "local.py"), p.managed)
    }

    @Test fun planIsIdempotent() {
        val first = planSync(setOf("a.py", "b.py"), emptySet(), setOf("a.py"), true)
        val second = planSync(first.managed, first.disabledBySync, setOf("a.py"), true)
        assertEquals(emptySet<String>(), second.toDisable) // b is already off, nothing more to do
        assertEquals(emptySet<String>(), second.toEnable)
        assertEquals(setOf("b.py"), second.disabledBySync) // still remembered, so it can come back
    }

    @Test fun planWithErrorsSwitchesNothingOff() {
        // a download failed: we do not know what is really gone, so nothing is switched off and everything known is kept
        val p = planSync(setOf("a.py", "b.py"), setOf("x.py"), setOf("a.py"), applyRemovals = false)
        assertEquals(emptySet<String>(), p.toDisable)
        assertEquals(setOf("a.py", "b.py"), p.managed)
        assertEquals(setOf("x.py"), p.disabledBySync)
    }

    @Test fun planEmptyAccountSwitchesOffEverythingItProvided() {
        val p = planSync(setOf("a.py", "b.py"), emptySet(), emptySet(), true)
        assertEquals(setOf("a.py", "b.py"), p.toDisable)
        assertEquals(emptySet<String>(), p.managed)
    }

    // ---------- TorBox is owned by the key rule, not by the account list ----------

    private val TB = "torbox_provider.py"

    @Test fun accountSilentAboutTorboxNeverSwitchesItOff() {
        // TorBox was provided by an earlier sync, now the account does not mention it at all (not in providers, not in disabled)
        val p = planSync(setOf("a.py", TB), emptySet(), setOf("a.py"), applyRemovals = true, exempt = setOf(TB))
        assertFalse(TB in p.toDisable)
        assertFalse(TB in p.managed || TB in p.disabledBySync)
        assertEquals(emptySet<String>(), p.toDisable)
    }

    @Test fun accountProvidingTorboxDoesNotReEnableItEither() {
        // a previous sync had switched it off; it is back on the list, but the key rule decides (no key = stays off)
        val p = planSync(setOf("a.py"), setOf(TB), setOf("a.py", TB), applyRemovals = true, exempt = setOf(TB))
        assertFalse(TB in p.toEnable)
        assertFalse(TB in p.managed)
        assertEquals(emptySet<String>(), p.disabledBySync)
    }

    @Test fun otherPluginsStillFollowTheAccountWhenTorboxIsExempt() {
        val p = planSync(setOf("a.py", "b.py", TB), emptySet(), setOf("a.py"), applyRemovals = true, exempt = setOf(TB))
        assertEquals(setOf("b.py"), p.toDisable)
        assertEquals(setOf("a.py"), p.managed)
    }

    @Test fun planWithErrorsAlsoKeepsTorboxOut() {
        val p = planSync(setOf("a.py", TB), emptySet(), setOf("a.py"), applyRemovals = false, exempt = setOf(TB))
        assertEquals(emptySet<String>(), p.toDisable)
        assertFalse(TB in p.managed)
    }

    @Test fun accountStateRemembersWhetherTheAccountSwitchedTorboxOff() {
        val f = java.io.File.createTempFile("acct", ".json")
        try {
            AccountState(setOf("a.py"), emptySet(), 5L, torboxDisabled = true).save(f)
            assertTrue(AccountState.load(f).torboxDisabled)
            AccountState(setOf("a.py"), emptySet(), 6L).save(f)
            assertFalse(AccountState.load(f).torboxDisabled)
            f.delete()
            assertFalse(AccountState.load(f).torboxDisabled) // no file / old file: not disabled
        } finally { f.delete() }
    }

    // ---------- the http rule ----------

    private val dev = "http://10.0.2.2:8788"
    private val prod = "https://cineo-tv.pages.dev"

    @Test fun httpsIsAlwaysAllowed() {
        assertTrue(isUrlAllowed("https://example.com/x.py", debug = false, serverUrl = prod))
        assertTrue(isUrlAllowed("https://example.com/x.py", debug = true, serverUrl = dev))
        assertTrue(isUrlAllowed("HTTPS://Example.com/x.py", debug = false, serverUrl = prod))
    }

    @Test fun httpIsRejectedInRelease() {
        assertFalse(isUrlAllowed("http://10.0.2.2:8788/api/app/sync", debug = false, serverUrl = dev))
        assertFalse(isUrlAllowed("http://cineo-tv.pages.dev/x.py", debug = false, serverUrl = prod))
        assertFalse(isUrlAllowed("http://example.com/x.py", debug = false, serverUrl = "http://example.com"))
    }

    @Test fun httpInDebugOnlyForTheServerHost() {
        assertTrue(isUrlAllowed("http://10.0.2.2:8788/api/app/repos/1/code", debug = true, serverUrl = dev))
        assertTrue(isUrlAllowed("http://10.0.2.2:8788", debug = true, serverUrl = "http://10.0.2.2:8788/"))
        assertFalse(isUrlAllowed("http://example.com/x.py", debug = true, serverUrl = dev))
        assertFalse(isUrlAllowed("http://10.0.2.2:9999/x.py", debug = true, serverUrl = dev)) // another port
        assertFalse(isUrlAllowed("http://10.0.2.20:8788/x.py", debug = true, serverUrl = dev))
        assertFalse(isUrlAllowed("http://10.0.2.2:8788@evil.example/x.py", debug = true, serverUrl = dev)) // user-info trick
        assertFalse(isUrlAllowed("http://evil.example/?h=10.0.2.2:8788", debug = true, serverUrl = dev))
        assertFalse(isUrlAllowed("http://10.0.2.2:8788.evil.example/x.py", debug = true, serverUrl = dev))
    }

    @Test fun httpInDebugNotAllowedWhenTheServerItselfIsHttps() {
        assertFalse(isUrlAllowed("http://cineo-tv.pages.dev/x.py", debug = true, serverUrl = prod))
    }

    @Test fun otherSchemesAndGarbageAreRejected() {
        for (u in listOf("ftp://h/x.py", "file:///x.py", "javascript:alert(1)", "//h/x.py", "h/x.py", "", "https://", "http://")) {
            assertFalse("should reject: $u", isUrlAllowed(u, debug = true, serverUrl = dev))
        }
    }

    /** Runs in both variants (testDebugUnitTest / testReleaseUnitTest) and checks the real BuildConfig of that variant. */
    @Test fun buildVariantServerUrlAndHttpRule() {
        val server = BuildConfig.CINEO_SERVER_URL
        val host = java.net.URI(server).host
        if (BuildConfig.DEBUG) {
            assertEquals("http://10.0.2.2:8788", server) // default; fails only if -PcineoServerUrl overrides it
            requireHttps("http://$host:8788/api/app/sync") // dev server over http: allowed in debug
        } else {
            assertEquals("https://cineo-tv.pages.dev", server)
            for (u in listOf("http://$host/api/app/sync", "http://10.0.2.2:8788/x.py", "http://example.com/x.py")) {
                try { requireHttps(u); fail("release must reject: $u") } catch (e: IllegalStateException) { /* ok */ }
            }
        }
        try { requireHttps("http://example.com/x.py"); fail("other hosts over http are rejected in every variant") } catch (e: IllegalStateException) { /* ok */ }
        requireHttps("https://example.com/x.py")
    }

    // ---------- the token goes only to the server ----------

    @Test fun tokenOnlyForTheServerOrigin() {
        assertTrue(sameOrigin("http://10.0.2.2:8788/api/app/repos/1/code", dev))
        assertTrue(sameOrigin("https://cineo-tv.pages.dev/api/app/sync", prod))
        assertTrue(sameOrigin("https://CINEO-TV.pages.dev:443/x", prod))
        assertFalse(sameOrigin("https://cineo-tv.pages.dev/providers/x.py", dev)) // debug: manifest files are on the prod host
        assertFalse(sameOrigin("https://evil.example/x.py", prod))
        assertFalse(sameOrigin("http://cineo-tv.pages.dev/x.py", prod)) // scheme differs
        assertFalse(sameOrigin("https://cineo-tv.pages.dev.evil.example/x", prod))
        assertFalse(sameOrigin("https://cineo-tv.pages.dev@evil.example/x", prod))
        assertFalse(sameOrigin("garbage", prod))
    }

    // ---------- device-code responses ----------

    @Test fun parsesDeviceStart() {
        val s = parseDeviceStart("""{"ok":true,"device_code":"abc","user_code":"ABCD-2345","verification_url":"http://10.0.2.2:8788/link?code=ABCD-2345","interval":3,"expires_in":600}""")
        assertEquals("abc", s.deviceCode)
        assertEquals("ABCD-2345", s.userCode)
        assertEquals("http://10.0.2.2:8788/link?code=ABCD-2345", s.verificationUrl)
        assertEquals(3, s.interval)
        assertEquals(600, s.expiresIn)
    }

    @Test fun deviceStartRejectsIncompleteOrErrorBodies() {
        for (b in listOf("""{"ok":false,"error":"Za dużo prób."}""", """{"ok":true,"device_code":"abc"}""", "nope")) {
            try { parseDeviceStart(b); fail("expected an exception for: $b") } catch (e: IllegalArgumentException) { /* ok */ }
        }
    }

    @Test fun deviceStartClampsAbsurdIntervals() {
        assertEquals(2, parseDeviceStart("""{"ok":true,"device_code":"a","user_code":"b","verification_url":"u","interval":0,"expires_in":600}""").interval)
        assertEquals(15, parseDeviceStart("""{"ok":true,"device_code":"a","user_code":"b","verification_url":"u","interval":999,"expires_in":600}""").interval)
    }

    @Test fun parsesPollStatuses() {
        assertEquals(DevicePoll.Pending, parseDevicePoll(200, """{"ok":true,"status":"pending"}"""))
        assertEquals(DevicePoll.Denied, parseDevicePoll(200, """{"ok":true,"status":"denied"}"""))
        assertEquals(DevicePoll.Expired, parseDevicePoll(200, """{"ok":true,"status":"expired"}"""))
        val a = parseDevicePoll(200, """{"ok":true,"status":"approved","token":"tok123"}""")
        assertEquals("tok123", (a as DevicePoll.Approved).token)
    }

    @Test fun slowDownIsHttp429() {
        assertEquals(DevicePoll.SlowDown, parseDevicePoll(429, """{"ok":false,"error":"slow_down"}"""))
    }

    @Test fun approvedWithoutTokenAndUnknownStatusThrow() {
        for (b in listOf("""{"ok":true,"status":"approved"}""", """{"ok":true,"status":"???"}""", """{"ok":false,"error":"x"}""", "")) {
            try { parseDevicePoll(200, b); fail("expected an exception for: $b") } catch (e: IllegalArgumentException) { /* ok */ }
        }
    }

    // ---------- small helpers ----------

    @Test fun deviceName() {
        assertEquals("Chromecast", deviceDisplayName("Chromecast"))
        assertEquals("Telewizor", deviceDisplayName(null))
        assertEquals("Telewizor", deviceDisplayName("   "))
        assertEquals("Telewizor", deviceDisplayName("<>"))
        assertEquals(40, deviceDisplayName("x".repeat(100)).length)
    }

    @Test fun linkDisplayHasNoScheme() {
        assertEquals("cineo-tv.pages.dev/link", linkDisplay("https://cineo-tv.pages.dev"))
        assertEquals("10.0.2.2:8788/link", linkDisplay("http://10.0.2.2:8788/"))
    }

    @Test fun loginPageOpensOnlyOnTheCineoServerOverHttps() {
        val server = "https://cineo-tv.pages.dev"
        assertTrue(canOpenLoginPage("https://cineo-tv.pages.dev/link?code=ABCD-EFGH", server, debug = false))
        assertFalse(canOpenLoginPage("http://cineo-tv.pages.dev/link?code=ABCD-EFGH", server, debug = false))
        assertFalse(canOpenLoginPage("http://10.0.2.2:8788/link?code=A", "http://10.0.2.2:8788", debug = false))
        assertTrue(canOpenLoginPage("http://10.0.2.2:8788/link?code=A", "http://10.0.2.2:8788", debug = true))
        assertFalse(canOpenLoginPage("https://evil.example/link?code=ABCD-EFGH", server))
        assertFalse(canOpenLoginPage("https://cineo-tv.pages.dev.evil.example/link", server))
        assertFalse(canOpenLoginPage("javascript:alert(1)", server))
        assertFalse(canOpenLoginPage("", server))
    }
}
