package com.tvplayer.poc

import java.io.IOException
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receiving the tb7 login sent from the website, encrypted storage, no plaintext copies, one login attempt. All data is made up. */
class Tb7Test {
    private class FakeVault(var keystoreWorks: Boolean = true) : SecretVault {
        val map = mutableMapOf<String, String>()
        val strictWrites = mutableListOf<String>()
        override fun get(name: String) = map[name]
        override fun put(name: String, value: String) { map[name] = value }
        override fun putStrict(name: String, value: String): Boolean { if (!keystoreWorks) return false; strictWrites += name; map[name] = value; return true }
        override fun remove(name: String) { map.remove(name) }
    }

    private val login = "test_user_7"
    private val pass = "P@ss w0rd-SECRET-${"z".repeat(6)}" // with a space on purpose
    private val server = "https://cineo-tv.pages.dev"
    private val device = "device_token_" + "x".repeat(20)

    private fun receive(vault: FakeVault, call: (Request) -> Pair<Int, String>) = Tb7Handoff.receive(server, device, Tb7Store(vault), call)
    private val okBody = JSONObject().put("ok", true).put("login", login).put("password", pass).toString()

    @Test fun serviceNameFollowsDomain() {
        assertEquals("TB7", tb7ServiceName("tb7.pl"))
        assertEquals("XT7", tb7ServiceName("xt7.pl"))
        for (d in listOf(null, "", "evil.example")) assertEquals("TB7", tb7ServiceName(d))
        val v = FakeVault(); receive(v) { 200 to bodyWith("xt7.pl") }
        assertEquals("XT7", Tb7Store(v).serviceName())
        assertEquals("TB7", Tb7Store(FakeVault()).serviceName())
    }

    @Test fun xt7LabelsInPillEmptyMessageAndRow() {
        assertEquals("XT7 · 9", tabLabel(SourceTab.TB7, 9, "XT7"))
        assertEquals("TB7 · 9", tabLabel(SourceTab.TB7, 9))
        assertEquals("Cineo · 2", tabLabel(SourceTab.CINEO, 2, "XT7"))
        assertEquals("Brak źródeł XT7", emptyTabMessage(SourceTab.TB7, false, "XT7").first)
        val src = StreamSource(title = "t", url = "u", quality = "", headers = emptyMap(), providerId = "ext:$TB7_PLUGIN_ID", provider = "tb7")
        assertEquals("xt7 · POBIERAJ", tb7RowSubtitle("tb7 · POBIERAJ", src, "XT7"))
        assertEquals("tb7 · POBIERAJ", tb7RowSubtitle("tb7 · POBIERAJ", src, "TB7"))
        assertEquals("tb7 · x", tb7RowSubtitle("tb7 · x", StreamSource(title = "t", url = "u", quality = "", headers = emptyMap(), providerId = "ext:other", provider = "other"), "XT7"))
    }

    // ---------- xt7.pl domain ----------

    private fun bodyWith(domain: String?) = JSONObject().put("ok", true).put("login", login).put("password", pass).apply { if (domain != null) put("domain", domain) }.toString()

    @Test fun secondReceiptOfSameLoginChangesNothing() {
        // the server keeps the data 10 minutes for every device: the same login comes again on the next sync
        val v = FakeVault()
        assertEquals(HandoffOutcome.Saved, receive(v) { 200 to bodyWith("xt7.pl") })
        Tb7Store(v).markRejected(true)                       // tb7 refused it once
        assertEquals(HandoffOutcome.Empty, receive(v) { 200 to bodyWith("xt7.pl") })
        assertEquals("1", v.map[Tb7Store.REJECTED])          // no new login attempt is triggered: the mark stays
        assertEquals("xt7.pl", Tb7Store(v).load()!!.domain)
        // a different login (or domain) is new: saved, mark cleared
        assertEquals(HandoffOutcome.Saved, receive(v) { 200 to bodyWith("tb7.pl") })
        assertEquals(null, v.map[Tb7Store.REJECTED])
    }

    @Test fun tb7HintOnlyWhenOfferedAndMissing() {
        assertEquals(true, showTb7Hint(signedIn = true, offeredBySync = true, configured = false))
        assertEquals(false, showTb7Hint(signedIn = true, offeredBySync = true, configured = true))   // login here: no hint
        assertEquals(false, showTb7Hint(signedIn = true, offeredBySync = false, configured = false)) // account never received one
        assertEquals(false, showTb7Hint(signedIn = false, offeredBySync = true, configured = false)) // signed out
        assertEquals(true, AccountView.fromJson(AccountView(tb7Offered = true).toJson()).tb7Offered)
        assertEquals(false, AccountView.fromJson("""{"ids":{}}""").tb7Offered)                     // older saved file
    }

    @Test fun requestCarriesDomainsHeader() {
        var seen: Request? = null
        receive(FakeVault()) { req -> seen = req; 204 to "" }
        assertEquals("1", seen!!.header("X-Cineo-Tb7-Domains"))
    }

    @Test fun xt7DomainIsStoredAndLoaded() {
        val v = FakeVault()
        assertEquals(HandoffOutcome.Saved, receive(v) { 200 to bodyWith("xt7.pl") })
        assertEquals("xt7.pl", Tb7Store(v).load()!!.domain)
    }

    @Test fun missingOrUnknownDomainMeansTb7() {
        for (d in listOf(null, "", "evil.example", "tb7.pl.evil.com", "xt7.pl.x")) {
            val v = FakeVault()
            receive(v) { 200 to bodyWith(d) }
            assertEquals("tb7.pl", Tb7Store(v).load()!!.domain)
        }
        assertEquals("tb7.pl", sanitizeTb7Domain(null))
        assertEquals("xt7.pl", sanitizeTb7Domain(" XT7.pl "))
    }

    @Test fun oldStoredDataWithoutDomainWorksAsTb7() {
        val v = FakeVault().apply { map[Tb7Store.LOGIN] = login; map[Tb7Store.PASSWORD] = pass }
        assertEquals("tb7.pl", Tb7Store(v).load()!!.domain)
    }

    @Test fun clearAndManualSaveDropDomain() {
        val v = FakeVault()
        receive(v) { 200 to bodyWith("xt7.pl") }
        Tb7Store(v).saveManual(login, pass)
        assertEquals("tb7.pl", Tb7Store(v).load()!!.domain)
        receive(v) { 200 to bodyWith("xt7.pl") }
        Tb7Store(v).clear()
        assertFalse(v.map.containsKey(Tb7Store.DOMAIN))
    }

    @Test fun http426IsAppTooOldAndStoresNothing() {
        val v = FakeVault()
        assertEquals(HandoffOutcome.AppTooOld, receive(v) { 426 to """{"ok":false,"code":"app_too_old"}""" })
        assertNull(Tb7Store(v).load())
    }

    // ---------- receiving ----------

    @Test fun http200StoresLoginAndPasswordAndReportsSaved() {
        val v = FakeVault()
        var seen: Request? = null
        assertEquals(HandoffOutcome.Saved, receive(v) { req -> seen = req; 200 to okBody })
        assertEquals(Tb7Credentials(login, pass), Tb7Store(v).load())
        assertEquals("handoff", v.map[Tb7Store.SOURCE])
        assertEquals("$server/api/app/tb7/handoff", seen!!.url.toString())
        assertEquals("GET", seen!!.method)
        assertEquals("Bearer $device", seen!!.header("Authorization"))
        assertFalse(seen!!.url.toString().contains(login)) // nothing sensitive in the URL
    }

    @Test fun http204MeansNothingWaiting() {
        val v = FakeVault()
        assertEquals(HandoffOutcome.Empty, receive(v) { 204 to "" })
        assertTrue(v.map.isEmpty())
    }

    @Test fun failureCodesAndNetworkErrorsRetryLaterAndKeepEverything() {
        for (code in listOf(401, 429, 503, 500, 404)) {
            val v = FakeVault().also { it.map[Tb7Store.LOGIN] = "old" }
            assertEquals("code $code", HandoffOutcome.Retry, receive(v) { code to """{"ok":false}""" })
            assertEquals("old", v.map[Tb7Store.LOGIN])
        }
        assertEquals(HandoffOutcome.Retry, receive(FakeVault()) { throw IOException("Unable to resolve host") })
    }

    @Test fun badBodiesAreNotStored() {
        for (b in listOf("", "not json", "{}", """{"login":"a"}""", """{"password":"b"}""", """{"login":"  ","password":"b"}""")) {
            val v = FakeVault()
            assertEquals(b, HandoffOutcome.SaveFailed, receive(v) { 200 to b })
            assertTrue(v.map.isEmpty())
        }
    }

    @Test fun brokenKeystoreStoresNothingAndReportsSaveFailed() {
        val v = FakeVault(keystoreWorks = false)
        assertEquals(HandoffOutcome.SaveFailed, receive(v) { 200 to okBody })
        assertTrue("nothing may be kept unencrypted", v.map.isEmpty())
    }

    @Test fun passwordIsKeptExactlyAsSent() {
        val v = FakeVault()
        receive(v) { 200 to JSONObject().put("login", " $login ").put("password", "  a b  ").toString() }
        assertEquals(Tb7Credentials(login, "  a b  "), Tb7Store(v).load())
    }

    // ---------- encrypted storage ----------

    @Test fun handoffUsesOnlyStrictEncryptedWrites() {
        val v = FakeVault()
        receive(v) { 200 to okBody }
        assertEquals(setOf(Tb7Store.LOGIN, Tb7Store.PASSWORD, Tb7Store.DOMAIN, Tb7Store.SOURCE), v.strictWrites.toSet())
    }

    @Test fun outcomeAndStoreTextNeverContainThePassword() {
        val v = FakeVault()
        val out = receive(v) { 200 to okBody }
        assertFalse(out.toString().contains(pass))
        assertFalse(Tb7Credentials(login, pass).toString().let { it.contains(pass) || it.contains(login) })
        assertFalse(parseLoginCheck("""{"ok":true,"result":"rejected"}""").toString().contains(pass))
    }

    @Test fun manualSaveKeepsOldPasswordWhenNoneTypedAndClearsWhenBothEmpty() {
        val v = FakeVault(); val s = Tb7Store(v)
        assertTrue(s.saveManual("u1", "p1"))
        assertTrue(s.saveManual("u2", "")) // empty password keeps the stored one
        assertEquals(Tb7Credentials("u2", "p1"), s.load())
        assertNull(v.map[Tb7Store.SOURCE])
        assertTrue(s.saveManual("", ""))
        assertTrue(v.map.isEmpty())
    }

    @Test fun manualSaveClearsTheRejectedFlag() {
        val v = FakeVault(); val s = Tb7Store(v)
        s.saveManual("u", "p"); s.markRejected(true)
        assertTrue(s.rejected)
        s.saveManual("u", "new")
        assertFalse(s.rejected)
    }

    @Test fun logoutDropsOnlyWhatCameFromTheWebsite() {
        val web = FakeVault(); Tb7Store(web).saveHandoff(login, pass)
        assertTrue(Tb7Store(web).clearHandoff()); assertNull(Tb7Store(web).load()); assertTrue(web.map.isEmpty())
        val own = FakeVault(); Tb7Store(own).saveManual("mine", "pw")
        assertFalse(Tb7Store(own).clearHandoff()); assertEquals(Tb7Credentials("mine", "pw"), Tb7Store(own).load())
    }

    @Test fun newHandoffClearsEarlierRejection() {
        val v = FakeVault(); val s = Tb7Store(v)
        s.saveHandoff(login, pass); s.markRejected(true)
        s.saveHandoff(login, "other")
        assertFalse(s.rejected)
    }

    // ---------- plaintext copies ----------

    @Test fun legacyPlaintextEntryMovesToTheEncryptedStoreAndIsRemovedFromTheFile() {
        val file = JSONObject().put("tb7_provider", JSONObject().put("login", login).put("password", pass))
            .put("filman_provider", JSONObject().put("login", "f").put("password", "g")).toString()
        val v = FakeVault()
        val m = migrateLegacyTb7(Tb7Store(v), file)
        assertEquals(Tb7Credentials(login, pass), Tb7Store(v).load())
        assertFalse(m.credsJson!!.contains(pass)); assertFalse(m.credsJson!!.contains("tb7_provider"))
        assertTrue(m.credsJson!!.contains("filman_provider")) // others untouched
    }

    @Test fun legacyFileIsLeftAloneWhenNothingToMove() {
        assertNull(migrateLegacyTb7(Tb7Store(FakeVault()), null).credsJson)
        assertNull(migrateLegacyTb7(Tb7Store(FakeVault()), """{"filman_provider":{"login":"a","password":"b"}}""").credsJson)
    }

    // ---------- what the plugin gets ----------

    @Test fun pluginGetsCredentialsAndTmdbKeyOnlyWhenNotRejected() {
        val v = FakeVault(); val s = Tb7Store(v)
        assertNull(tb7RuntimeCredentials(s, "tmdb"))
        s.saveManual(login, pass)
        assertEquals(Tb7Credentials(login, pass) to "tmdb", tb7RuntimeCredentials(s, "tmdb"))
        s.markRejected(true)
        assertNull("no more login attempts after a refusal", tb7RuntimeCredentials(s, "tmdb"))
    }

    // ---------- the login check (one attempt) ----------

    @Test fun loginCheckResults() {
        assertEquals(Tb7LoginCheck.Ok, parseLoginCheck("""{"ok":true,"result":"ok"}"""))
        assertEquals(Tb7LoginCheck.Rejected, parseLoginCheck("""{"ok":true,"result":"rejected"}"""))
        assertEquals(Tb7LoginCheck.Unavailable, parseLoginCheck("""{"ok":true,"result":"unavailable"}"""))
        assertEquals(Tb7LoginCheck.Unavailable, parseLoginCheck("""{"ok":true,"result":"unsupported"}"""))
        assertEquals(Tb7LoginCheck.Unavailable, parseLoginCheck("""{"ok":false,"error":"FileNotFoundError"}"""))
        assertEquals(Tb7LoginCheck.Unavailable, parseLoginCheck("garbage"))
        assertTrue(TB7_REJECTED_MESSAGE.contains("logowanie nieudane"))
    }

    // ---------- sync list ----------

    @Test fun syncParsesTb7Pending() {
        assertTrue(parseSync("""{"ok":true,"providers":[],"own":[],"tb7Pending":true}""").tb7Pending)
        assertFalse(parseSync("""{"ok":true,"providers":[],"own":[]}""").tb7Pending)
        assertFalse(parseSync("""{"ok":true,"providers":[],"own":[],"tb7Pending":false}""").tb7Pending)
    }

    @Test fun bulkRepositoryInstallSkipsTb7() {
        assertTrue(TB7_PLUGIN_ID in ACCOUNT_ONLY_PLUGINS)
    }
}
