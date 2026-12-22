package com.tvplayer.poc

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderUpdatesTest {
    private val repo = "https://example.com/repo.json"
    private fun manifest(vararg e: Pair<String, Int>) = JSONObject().put("providers", org.json.JSONArray().also { a ->
        e.forEach { (f, v) -> a.put(JSONObject().put("id", f.removeSuffix(".py")).put("url", "providers/$f").put("version", v)) }
    })
    private fun state(vararg e: Triple<String, String, Int>) = JSONObject().also { o ->
        e.forEach { (f, r, v) -> o.put(f, JSONObject().put("repo", r).put("version", v).put("sha256", "x")) }
    }

    // ---------- signed out: repository update ----------

    @Test fun repoPruneRemovesOnlyFilesFromThisRepo() {
        val st = state(Triple("a.py", repo, 1), Triple("b.py", repo, 1), Triple("c.py", repo, 1), Triple("x.py", "https://other/repo.json", 1))
        val from = installedFrom(st, repo) { true }
        assertEquals(setOf("a.py", "b.py", "c.py"), from)                 // x.py (other repo) and hand-added files (no entry) are not candidates
        assertEquals(setOf("c.py"), planRepoPrune(from, setOf("a.py", "b.py")).delete)
    }

    @Test fun repoPruneKeepsHandAddedAndExempt() {
        val from = setOf("a.py", "b.py", "c.py", "torbox_provider.py")
        val plan = planRepoPrune(from, setOf("a.py", "b.py", "c.py"))
        assertTrue(plan.delete.isEmpty())                                  // TorBox is never pruned
        assertTrue(planRepoPrune(setOf("a.py"), setOf("a.py")).delete.isEmpty())
    }

    @Test fun repoPruneBlockedOnlyWhenManifestEmpty() {
        val empty = planRepoPrune(setOf("a.py", "b.py"), emptySet())
        assertTrue(empty.delete.isEmpty()); assertNotNull(empty.blocked)
        assertEquals(setOf("filman.py"), planRepoPrune(setOf("filman.py"), setOf("a.py")).delete) // the repo's only file can go
    }

    @Test fun manifestFilesResolvesRelativeAndAbsolute() {
        val m = JSONObject().put("providers", org.json.JSONArray()
            .put(JSONObject().put("url", "providers/a.py"))
            .put(JSONObject().put("url", "https://cdn.example.com/x/b.py"))
            .put(JSONObject().put("url", "")))
        assertEquals(setOf("a.py", "b.py"), manifestFiles(m, repo))
    }

    // ---------- the "!" badge ----------

    @Test fun noBadgeWithoutDifferences() {
        val st = state(Triple("a.py", repo, 2), Triple("b.py", repo, 1))
        assertFalse(repoHasChanges(manifest("a.py" to 2, "b.py" to 1), repo, st) { true })
    }

    @Test fun badgeForNewChangedOrRemoved() {
        val st = state(Triple("a.py", repo, 2), Triple("b.py", repo, 1))
        assertTrue(repoHasChanges(manifest("a.py" to 2, "b.py" to 1, "c.py" to 1), repo, st) { it != "c.py" })   // new
        assertTrue(repoHasChanges(manifest("a.py" to 3, "b.py" to 1), repo, st) { true })                        // newer
        assertTrue(repoHasChanges(manifest("a.py" to 2, "b.py" to 1, "c.py" to 1).also { }, repo,
            state(Triple("a.py", repo, 2), Triple("b.py", repo, 1), Triple("c.py", repo, 1), Triple("d.py", repo, 1))) { true }) // d.py gone
    }

    @Test fun badgeIgnoresForeignAndHandAddedFiles() {
        val st = state(Triple("a.py", "cineo-account", 1))
        // a.py owned by another source and b.py on disk without an entry (added by hand): nothing for this repo to do
        assertFalse(repoHasChanges(manifest("a.py" to 5, "b.py" to 1), repo, st) { true })
    }

    // ---------- signed in: account sync ----------

    private val acct = setOf("a.py", "b.py", "c.py", "filman.py")

    @Test fun syncDeletesProviderGoneFromServer() {
        val plan = planAccountPrune(acct, synced = setOf("a.py", "b.py", "c.py"), accountDisabled = emptySet(), catalog = setOf("a.py", "b.py", "c.py"), syncOk = true, syncProviders = 3)
        assertEquals(setOf("filman.py"), plan.delete)
    }

    @Test fun syncKeepsProviderSwitchedOffByUser() {
        // filman only switched off on the site: it is on the disabled list (and in the catalog) -> stays, switched off
        assertTrue(planAccountPrune(acct, setOf("a.py", "b.py", "c.py"), setOf("filman.py"), setOf("a.py", "b.py", "c.py", "filman.py"), true, 3).delete.isEmpty())
        // section uninstalled: neither delivered nor disabled, but the server still has it -> stays
        assertTrue(planAccountPrune(acct, setOf("a.py", "b.py", "c.py"), emptySet(), setOf("a.py", "b.py", "c.py", "filman.py"), true, 3).delete.isEmpty())
    }

    @Test fun syncDeletesNothingOnErrorEmptyListOrNoCatalog() {
        val synced = setOf("a.py", "b.py", "c.py"); val cat = setOf("a.py", "b.py", "c.py")
        assertTrue(planAccountPrune(acct, synced, emptySet(), cat, syncOk = false, syncProviders = 3).delete.isEmpty())
        assertTrue(planAccountPrune(acct, emptySet(), emptySet(), cat, syncOk = true, syncProviders = 0).delete.isEmpty())
        assertTrue(planAccountPrune(acct, synced, emptySet(), null, true, 3).delete.isEmpty())
        assertTrue(planAccountPrune(acct, synced, emptySet(), emptySet(), true, 3).delete.isEmpty())
    }

    @Test fun syncDeletesNothingWhenMoreThanHalfWouldGo() {
        val plan = planAccountPrune(acct, setOf("a.py"), emptySet(), setOf("a.py"), true, 1)
        assertTrue(plan.delete.isEmpty()); assertNotNull(plan.blocked)
    }

    @Test fun syncNeverTouchesHandAddedFiles() {
        // hand-added files have no "cineo-account" entry, so they never are in fromAccount
        val st = state(Triple("a.py", "cineo-account", 1), Triple("filman.py", "cineo-account", 1))
        val from = installedFrom(st, "cineo-account") { true }
        assertEquals(setOf("a.py", "filman.py"), from)
        assertFalse("hand.py" in planAccountPrune(from + emptySet(), setOf("a.py"), emptySet(), setOf("a.py"), true, 1).delete)
    }

    @Test fun summaryText() {
        assertEquals("Zaktualizowano: +1 nowy, 1 zmieniony, 1 usunięty (filman)", updateSummary(1, 1, listOf("filman"), emptyList()))
        assertEquals("Wszystko aktualne", updateSummary(0, 0, emptyList(), emptyList()))
        assertEquals("Zaktualizowano: +2 nowe, 5 zmienionych", updateSummary(2, 5, emptyList(), emptyList()))
        assertEquals("filman", shortProviderName("filman_provider.py"))
    }
}
