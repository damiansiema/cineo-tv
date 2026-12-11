package com.tvplayer.poc

import java.io.IOException
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Receiving the TorBox key sent from the website, storing it encrypted, removing it on logout, migrating plaintext copies. */
class TorBoxKeyTest {
    /** In-memory stand-in for SecretStore; [keystoreWorks]=false mimics a broken Keystore (strict writes fail). */
    private class FakeVault(var keystoreWorks: Boolean = true) : SecretVault {
        val map = mutableMapOf<String, String>()
        override fun get(name: String) = map[name]
        override fun put(name: String, value: String) { map[name] = value }
        override fun putStrict(name: String, value: String): Boolean { if (!keystoreWorks) return false; map[name] = value; return true }
        override fun remove(name: String) { map.remove(name) }
    }

    private val key = "tb_" + "k".repeat(30)
    private val server = "https://cineo-tv.pages.dev"
    private val device = "device_token_" + "x".repeat(20)

    private fun receive(vault: FakeVault, call: (Request) -> Pair<Int, String>) =
        TorBoxHandoff.receive(server, device, TorBoxKeyStore(vault), call)

    // ---------- receiving ----------

    @Test fun http200StoresTheKeyAndReportsSaved() {
        val v = FakeVault()
        var seen: Request? = null
        val out = receive(v) { req -> seen = req; 200 to """{"ok":true,"key":"$key"}""" }
        assertEquals(HandoffOutcome.Saved, out)
        assertEquals(key, TorBoxKeyStore(v).load())
        assertEquals("handoff", v.map[TorBoxKeyStore.SOURCE])
        assertEquals("$server/api/app/torbox/handoff", seen!!.url.toString())
        assertEquals("GET", seen!!.method)
        assertEquals("Bearer $device", seen!!.header("Authorization")) // the device token goes ONLY to the Cineo server
    }

    @Test fun http204MeansNothingWaitingAndStoresNothing() {
        val v = FakeVault()
        assertEquals(HandoffOutcome.Empty, receive(v) { 204 to "" })
        assertTrue(v.map.isEmpty())
    }

    @Test fun failureCodesRetryLaterAndKeepEverything() {
        for (code in listOf(401, 429, 503, 500, 502, 404)) {
            val v = FakeVault().also { it.map[TorBoxKeyStore.KEY] = "old" }
            assertEquals("code $code", HandoffOutcome.Retry, receive(v) { code to """{"ok":false,"error":"x"}""" })
            assertEquals("old", v.map[TorBoxKeyStore.KEY])
        }
    }

    @Test fun networkErrorRetriesLater() {
        val v = FakeVault()
        assertEquals(HandoffOutcome.Retry, receive(v) { throw IOException("Unable to resolve host") })
        assertTrue(v.map.isEmpty())
    }

    @Test fun http200ButStoreFailsReportsSaveFailedAndKeepsNothing() {
        val v = FakeVault(keystoreWorks = false)
        assertEquals(HandoffOutcome.SaveFailed, receive(v) { 200 to """{"key":"$key"}""" })
        assertTrue("nothing stored unencrypted", v.map.isEmpty())
    }

    @Test fun http200WithUnusableBodyIsSaveFailedBecauseTheServerAlreadyDeletedIt() {
        for (body in listOf("", "not json", """{"ok":true}""", """{"key":""}""", """{"key":"has space in it"}""")) {
            assertEquals(body, HandoffOutcome.SaveFailed, receive(FakeVault()) { 200 to body })
        }
    }

    @Test fun parseKeyTrimsAndRejectsWhitespaceInside() {
        assertEquals(key, TorBoxHandoff.parseKey("""{"key":"  $key "}"""))
        assertNull(TorBoxHandoff.parseKey("""{"key":"a b"}"""))
    }

    // ---------- storing / logout ----------

    @Test fun manualLoginKeyHasNoHandoffMarkerAndSurvivesAccountLogout() {
        val s = TorBoxKeyStore(FakeVault())
        assertTrue(s.saveManual(key))
        assertFalse(s.clearHandoffKey())
        assertEquals(key, s.load())
    }

    @Test fun handoffKeyIsRemovedOnAccountLogout() {
        val v = FakeVault(); val s = TorBoxKeyStore(v)
        assertTrue(s.saveHandoff(key))
        assertTrue(s.clearHandoffKey())
        assertNull(s.load())
        assertTrue(v.map.isEmpty())
    }

    @Test fun aLaterManualLoginTakesOwnershipAndSurvivesLogout() {
        val s = TorBoxKeyStore(FakeVault())
        s.saveHandoff(key)
        val mine = "own_" + "z".repeat(30)
        s.saveManual(mine) // typed or scanned after: the user's own key now
        assertFalse(s.clearHandoffKey())
        assertEquals(mine, s.load())
    }

    @Test fun clearingWithNothingStoredIsHarmless() {
        assertFalse(TorBoxKeyStore(FakeVault()).clearHandoffKey())
    }

    // ---------- migration ----------

    private fun creds(vararg pairs: Pair<String, String>) =
        JSONObject().also { o -> pairs.forEach { (id, pw) -> o.put(id, JSONObject().put("login", "u").put("password", pw)) } }.toString()

    @Test fun legacyPreferenceMovesToEncryptedStoreAndIsCleared() {
        val s = TorBoxKeyStore(FakeVault())
        val m = migrateLegacyTorBox(s, prefsKey = key, credsJson = null)
        assertEquals(key, s.load())
        assertTrue(m.clearPrefs)
        assertNull(m.credsJson)
    }

    @Test fun legacyCredentialsEntryMovesAndIsRemovedFromTheFileOtherProvidersStay() {
        val s = TorBoxKeyStore(FakeVault())
        val m = migrateLegacyTorBox(s, prefsKey = null, credsJson = creds("torbox_provider" to key, "filman_provider" to "hasloFilman"))
        assertEquals(key, s.load())
        assertFalse(m.clearPrefs)
        val left = JSONObject(m.credsJson!!)
        assertFalse(left.has("torbox_provider"))
        assertEquals("hasloFilman", left.getJSONObject("filman_provider").getString("password"))
        assertFalse(m.credsJson!!.contains(key))
    }

    @Test fun existingEncryptedKeyWinsAndPlaintextCopiesAreStillRemoved() {
        val s = TorBoxKeyStore(FakeVault()); s.saveManual("encrypted_" + "e".repeat(25))
        val m = migrateLegacyTorBox(s, prefsKey = key, credsJson = creds("torbox_provider" to key))
        assertEquals("encrypted_" + "e".repeat(25), s.load())
        assertTrue(m.clearPrefs)
        assertFalse(JSONObject(m.credsJson!!).has("torbox_provider"))
    }

    @Test fun nothingToMigrateChangesNothing() {
        val m = migrateLegacyTorBox(TorBoxKeyStore(FakeVault()), prefsKey = null, credsJson = creds("filman_provider" to "x"))
        assertNull(m.credsJson)
        assertFalse(m.clearPrefs)
        assertEquals(LegacyMigration(null, false), migrateLegacyTorBox(TorBoxKeyStore(FakeVault()), null, "garbage"))
    }

    @Test fun failedStoreKeepsPlaintextSoTheLoginIsNotLost() {
        val v = FakeVault()
        val broken = object : SecretVault by v { override fun put(name: String, value: String) { /* write lost */ } }
        val m = migrateLegacyTorBox(TorBoxKeyStore(broken), prefsKey = key, credsJson = creds("torbox_provider" to key))
        assertEquals(LegacyMigration(null, false), m)
    }

    // ---------- sync body ----------

    @Test fun syncBodyCarriesTheTorboxPendingFlag() {
        assertTrue(parseSync("""{"ok":true,"providers":[],"own":[],"torboxPending":true}""").torboxPending)
        assertFalse(parseSync("""{"ok":true,"providers":[],"own":[],"torboxPending":false}""").torboxPending)
        assertFalse(parseSync("""{"ok":true,"providers":[],"own":[]}""").torboxPending) // an older server
    }
}
