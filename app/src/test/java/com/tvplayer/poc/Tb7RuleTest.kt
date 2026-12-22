package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** tb7 / xt7 appears only with a login on the device. */
class Tb7RuleTest {
    private val repo = "https://example.com/repo.json"
    private fun manifest(vararg e: Pair<String, Int>) = JSONObject().put("providers", JSONArray().also { a ->
        e.forEach { (id, v) -> a.put(JSONObject().put("id", id).put("url", "providers/$id.py").put("version", v)) }
    })

    @Test fun updateWithoutLoginDoesNotAddTb7() {
        assertFalse(bulkTakes(TB7_PLUGIN_ID, installed = false, configured = false))
        assertFalse(bulkTakes(TB7_PLUGIN_ID, installed = false, configured = true))  // never added as "new" by a bulk install
        assertFalse(repoHasChanges(manifest(TB7_PLUGIN_ID to 3), repo, JSONObject(), tb7Configured = false) { false }) // no "!" for it
        assertTrue(bulkTakes("kinara_provider", installed = false, configured = false)) // ordinary providers unaffected
    }

    @Test fun updateWithLoginUpdatesInstalledTb7() {
        assertTrue(bulkTakes(TB7_PLUGIN_ID, installed = true, configured = true))
        val st = JSONObject().put("$TB7_PLUGIN_ID.py", JSONObject().put("repo", repo).put("version", 2).put("sha256", "x"))
        assertTrue(repoHasChanges(manifest(TB7_PLUGIN_ID to 3), repo, st, tb7Configured = true) { true })
        assertFalse(repoHasChanges(manifest(TB7_PLUGIN_ID to 3), repo, st, tb7Configured = false) { true })
    }

    @Test fun signedInWithoutLoginDoesNotSeeTb7() {
        // the sync places tb7 only with a login here, and an installed one without a login is removed
        assertFalse(tb7Allowed(configured = false))
        assertTrue(tb7ShouldRemove(installed = true, configured = false))
        assertFalse(tb7ShouldRemove(installed = true, configured = true))
        assertFalse(tb7ShouldRemove(installed = false, configured = false))
    }

    @Test fun logoutDoesNotActivateTb7() {
        // logout drops the website login -> not configured -> removed; a bulk update after logout does not take it either
        assertTrue(tb7ShouldRemove(installed = true, configured = false))
        assertFalse(bulkTakes(TB7_PLUGIN_ID, installed = true, configured = false))
    }
}
