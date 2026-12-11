package com.tvplayer.poc

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlacePluginTest {
    private val oldBytes = "old".toByteArray()
    private val newBytes = "new".toByteArray()
    private fun state(repo: String, bytes: ByteArray = oldBytes) =
        JSONObject().put("a.py", JSONObject().put("version", 1).put("sha256", sha256Hex(bytes)).put("repo", repo))

    private fun run(st: JSONObject, existed: Boolean, content: ByteArray, sha: String? = null, marker: String = ACCOUNT_MARKER): Triple<PlaceOutcome, Int, Boolean> {
        var downloads = 0; var installed = false
        val r = runBlocking { placePlugin(st, existed, "a.py", sha, 2, marker, { downloads++; content }, { installed = true }) }
        return Triple(r, downloads, installed)
    }

    @Test fun repoFileOnAccountWithNewContentIsReplacedAndRemarked() {
        val st = state("https://repo/repo.json")
        val (r, _, installed) = run(st, true, newBytes, sha256Hex(newBytes))
        assertEquals(PlaceOutcome.Updated, r); assertTrue(installed)
        assertEquals(ACCOUNT_MARKER, st.getJSONObject("a.py").getString("repo"))
        assertEquals(sha256Hex(newBytes), st.getJSONObject("a.py").getString("sha256"))
        assertEquals(2, st.getJSONObject("a.py").getInt("version"))
    }

    @Test fun repoFileWithSameContentIsUnchangedButBecomesAccounts() {
        val st = state("https://repo/repo.json")
        val (r, _, installed) = run(st, true, oldBytes) // no sha from the server
        assertEquals(PlaceOutcome.Unchanged, r); assertFalse(installed)
        assertEquals(ACCOUNT_MARKER, st.getJSONObject("a.py").getString("repo"))
    }

    @Test fun handInstalledFileWithoutEntryIsUntouched() {
        val st = JSONObject()
        val (r, downloads, installed) = run(st, true, newBytes)
        assertEquals(PlaceOutcome.Manual, r); assertEquals(0, downloads); assertFalse(installed)
        assertEquals(0, st.length())
    }

    @Test fun repoFileNotOnAccountIsNeverTouchedByTheAccountLoop() {
        // such a file is simply not passed to placePlugin; a linked repo's own plugin over a foreign entry stays Manual too
        val st = state(ACCOUNT_MARKER)
        val (r, downloads, installed) = run(st, true, newBytes, marker = "https://other/repo.json")
        assertEquals(PlaceOutcome.Manual, r); assertEquals(0, downloads); assertFalse(installed)
        assertEquals(ACCOUNT_MARKER, st.getJSONObject("a.py").getString("repo"))
    }

    @Test fun badShaRejectsAndLeavesStateAlone() {
        val st = state("https://repo/repo.json")
        try { run(st, true, newBytes, "0".repeat(64)); fail() } catch (_: IllegalStateException) {}
        assertEquals("https://repo/repo.json", st.getJSONObject("a.py").getString("repo"))
    }

    @Test fun newFileIsAdded() {
        val st = JSONObject()
        assertEquals(PlaceOutcome.Added, run(st, false, newBytes).first)
        assertEquals(ACCOUNT_MARKER, st.getJSONObject("a.py").getString("repo"))
    }

    @Test fun repoFileNotOnAccountIsNotSwitchedOffBySync() {
        // a.py was installed from a repository and the account never listed it: not managed, not in this sync -> not disabled
        val plan = planSync(prevManaged = emptySet(), prevDisabledBySync = emptySet(), current = setOf("b.py"), applyRemovals = true)
        assertTrue(plan.toDisable.isEmpty()); assertFalse("a.py" in plan.managed)
    }
}
