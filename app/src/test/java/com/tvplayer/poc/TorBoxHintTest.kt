package com.tvplayer.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorBoxHintTest {
    private class FakeVault : SecretVault {
        val map = mutableMapOf<String, String>()
        override fun get(name: String) = map[name]
        override fun put(name: String, value: String) { map[name] = value }
        override fun putStrict(name: String, value: String): Boolean { map[name] = value; return true }
        override fun remove(name: String) { map.remove(name) }
    }

    @Test fun hintOnlyWhenAccountHasTorBoxAndDeviceHasNoKey() {
        assertTrue(showTorBoxHint(signedIn = true, offeredBySync = true, hasKey = false))
        assertFalse(showTorBoxHint(signedIn = true, offeredBySync = true, hasKey = true))
        assertFalse(showTorBoxHint(signedIn = true, offeredBySync = false, hasKey = false)) // older data / no TorBox on the account
        assertFalse(showTorBoxHint(signedIn = false, offeredBySync = true, hasKey = false))
        assertTrue(AccountView.fromJson(AccountView(torboxOffered = true).toJson()).torboxOffered)
        assertFalse(AccountView.fromJson("""{"ids":{}}""").torboxOffered)
    }

    @Test fun sameKeyReceivedAgainIsSkipped() {
        val v = FakeVault()
        val store = TorBoxKeyStore(v)
        val key = "fikcyjny-klucz-torbox-aaaaaaaaaaaa"
        val ok = """{"ok":true,"key":"$key"}"""
        assertEquals(HandoffOutcome.Saved, TorBoxHandoff.receive("https://example.com", "t".repeat(32), store) { 200 to ok })
        assertEquals(HandoffOutcome.Empty, TorBoxHandoff.receive("https://example.com", "t".repeat(32), store) { 200 to ok })
        val other = """{"ok":true,"key":"fikcyjny-klucz-torbox-bbbbbbbbbbbb"}"""
        assertEquals(HandoffOutcome.Saved, TorBoxHandoff.receive("https://example.com", "t".repeat(32), store) { 200 to other })
    }

    @Test fun phoneLoginShowsCodeAndAddress() {
        assertEquals("lub wpisz kod ABCD12 na cineo-tv.pages.dev/link", mobileCodeHint("ABCD12", "https://cineo-tv.pages.dev"))
        assertEquals("lub wpisz kod ABCD12 na localhost:8788/link", mobileCodeHint("ABCD12", "http://10.0.2.2:8788/"))
    }
}
