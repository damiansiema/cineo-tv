package com.tvplayer.poc

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

// Removing providers that are gone from the server, and the cheap "are there changes?" check behind the "!" badge.
// Rule: only files that came from a repository / from the account are ever deleted, and only those the server no longer
// lists; files added by hand (no entry in providers_installed.json) and local ones are never touched.

/** Never deleted by an update / sync: owned by their own rules (TorBox key, tb7 login). */
internal val PRUNE_EXEMPT = setOf("$TORBOX_PLUGIN_ID.py", "$TB7_PLUGIN_ID.py")

/** What to delete, or why nothing is deleted ([blocked], for the log). */
data class PrunePlan(val delete: Set<String>, val blocked: String? = null) {
    companion object { val NONE = PrunePlan(emptySet()) }
}

/**
 * Signed out, "Aktualizuj dostawców": files installed from this repository ([fromRepo]) that its fresh manifest no
 * longer lists ([manifestFiles]). Nothing when the manifest is empty (a bad answer). No "more than half" limit here: a
 * repository with a single installed file could then never lose it, and the user starts this by hand.
 */
fun planRepoPrune(fromRepo: Set<String>, manifestFiles: Set<String>, exempt: Set<String> = PRUNE_EXEMPT): PrunePlan {
    if (manifestFiles.isEmpty()) return PrunePlan(emptySet(), "pusta lista w repo.json")
    val gone = fromRepo - manifestFiles - exempt
    return if (gone.isEmpty()) PrunePlan.NONE else PrunePlan(gone)
}

/**
 * Signed in, after a sync: files that came from the account ([fromAccount]) and are gone from the server's catalog.
 * A provider the user only switched off is in [accountDisabled] and stays (switched off). Deletes nothing unless the
 * sync was fully clean ([syncOk]: 200, parsed, no download errors) with a non-empty provider list, the catalog
 * ([catalog], file names) is known and non-empty, and at most half of the account's files would go.
 */
fun planAccountPrune(
    fromAccount: Set<String>,
    synced: Set<String>,
    accountDisabled: Set<String>,
    catalog: Set<String>?,
    syncOk: Boolean,
    syncProviders: Int,
    exempt: Set<String> = PRUNE_EXEMPT,
): PrunePlan {
    if (!syncOk) return PrunePlan(emptySet(), "synchronizacja z błędami")
    if (syncProviders == 0) return PrunePlan(emptySet(), "pusta lista dostawców")
    val candidates = accountCandidates(fromAccount, synced, accountDisabled, exempt)
    if (candidates.isEmpty()) return PrunePlan.NONE
    if (catalog.isNullOrEmpty()) return PrunePlan(emptySet(), "brak katalogu serwera")
    val gone = candidates - catalog
    if (gone.isEmpty()) return PrunePlan.NONE
    if (gone.size * 2 > fromAccount.size) return PrunePlan(emptySet(), "usunąć trzeba by ${gone.size} z ${fromAccount.size} - pomijam")
    return PrunePlan(gone)
}

/** Account files the sync did not mention at all (neither delivered nor switched off): only these need the catalog. */
fun accountCandidates(fromAccount: Set<String>, synced: Set<String>, accountDisabled: Set<String>, exempt: Set<String> = PRUNE_EXEMPT): Set<String> =
    fromAccount - synced - accountDisabled - exempt

/** Plugin file names listed in a repo.json manifest (absolute or relative urls). */
fun manifestFiles(manifest: JSONObject, repoUrl: String): Set<String> {
    val arr = manifest.optJSONArray("providers") ?: return emptySet()
    return (0 until arr.length()).mapNotNull { i ->
        val url = arr.optJSONObject(i)?.optString("url").orEmpty()
        if (url.isBlank()) null else runCatching { java.net.URI(repoUrl).resolve(url).path.substringAfterLast('/') }.getOrNull()
    }.filter { it.endsWith(".py") }.toSet()
}

/** "note" of each manifest entry by file name: one line, at most 120 characters (longer ones are cut). */
fun manifestNotes(manifest: JSONObject, repoUrl: String): Map<String, String> {
    val arr = manifest.optJSONArray("providers") ?: return emptyMap()
    val out = HashMap<String, String>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val note = o.optString("note").replace(Regex("\\s+"), " ").trim().take(120)
        val url = o.optString("url")
        if (note.isEmpty() || url.isBlank()) continue
        val file = runCatching { java.net.URI(repoUrl).resolve(url).path.substringAfterLast('/') }.getOrNull() ?: continue
        if (file.endsWith(".py")) out[file] = note
    }
    return out
}

/** Files in providers_installed.json that came from [repo] (a repository url or the account marker) and are still on disk. */
fun installedFrom(state: JSONObject, repo: String, exists: (String) -> Boolean): Set<String> =
    state.keys().asSequence().filter { state.optJSONObject(it)?.optString("repo") == repo && exists(it) }.toSet()

/**
 * Would "Aktualizuj dostawców" change anything for [repoUrl]? New / newer (version or sha256) entries, or files from
 * this repository that the manifest no longer lists. Entries without a version cannot be compared without downloading
 * them, so they count as unchanged.
 */
fun repoHasChanges(manifest: JSONObject, repoUrl: String, state: JSONObject, tb7Configured: Boolean = false, exists: (String) -> Boolean): Boolean {
    val arr = manifest.optJSONArray("providers") ?: return false
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val fname = runCatching { java.net.URI(repoUrl).resolve(o.getString("url")).path.substringAfterLast('/') }.getOrNull() ?: continue
        if (!bulkTakes(o.optString("id"), exists(fname), tb7Configured)) continue // tb7: never "new"; an update only when configured
        val prev = state.optJSONObject(fname)
        if (prev == null || !exists(fname)) {
            if (exists(fname)) continue // a file added by hand under the same name: the update would not replace it either
            return true
        }
        if (prev.optString("repo") != repoUrl) continue // another source owns it
        val version = if (o.has("version")) o.optInt("version", -1) else -1
        if (version >= 0 && prev.optInt("version", -2) != version) return true
        val sha = o.optString("sha256").trim().lowercase()
        if (sha.isNotEmpty() && sha != prev.optString("sha256")) return true
    }
    return planRepoPrune(installedFrom(state, repoUrl, exists), manifestFiles(manifest, repoUrl)).delete.isNotEmpty()
}

/** Polish count with the right form: 1 nowy, 2 nowe, 5 nowych. */
fun plCount(n: Int, one: String, few: String, many: String): String {
    val form = when {
        n == 1 -> one
        n % 10 in 2..4 && n % 100 !in 12..14 -> few
        else -> many
    }
    return "$n $form"
}

/** The short line above the buttons after "Aktualizuj dostawców". */
fun updateSummary(added: Int, updated: Int, removed: List<String>, errors: List<String>): String {
    val parts = mutableListOf<String>()
    if (added > 0) parts += "+" + plCount(added, "nowy", "nowe", "nowych")
    if (updated > 0) parts += plCount(updated, "zmieniony", "zmienione", "zmienionych")
    if (removed.isNotEmpty()) parts += plCount(removed.size, "usunięty", "usunięte", "usuniętych") + " (" + removed.joinToString(", ") + ")"
    val head = if (parts.isEmpty()) "Wszystko aktualne" else "Zaktualizowano: " + parts.joinToString(", ")
    return if (errors.isEmpty()) head else "$head. Błędy: " + errors.joinToString("; ")
}

/** Display name of a plugin file: "filman_provider.py" -> "filman". */
fun shortProviderName(file: String) = file.removeSuffix(".py").removeSuffix("_provider")

/**
 * The "!" badge: does any saved repository have changes? At most one small request per repository (ETag /
 * If-None-Match; a server without ETag simply answers in full), on app start and on entering Settings, and the result is
 * kept for [TTL_MS]. Signed in, the account manages the providers: no check, no badge.
 */
object ProviderUpdates {
    private const val TTL_MS = 4 * 60 * 60 * 1000L
    var available by mutableStateOf(false)
        private set
    private var checkedAt = 0L
    private val cache = HashMap<String, Pair<String, String>>() // repo url -> (etag, body)
    private val mutex = Mutex()
    private val http by lazy { Net.client.newBuilder().callTimeout(10, TimeUnit.SECONDS).build() }

    /** Notes from the Cineo repo.json by file name ("note", set in the admin panel); empty for an older server. */
    var notes by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var notesAt = 0L

    /** Fetches the Cineo repo.json notes at most once per TTL (signed in or not; ETag keeps it cheap). */
    suspend fun checkNotesIfDue() {
        if (System.currentTimeMillis() - notesAt < TTL_MS) return
        val url = BuildConfig.CINEO_SERVER_URL + "/repo.json"
        try {
            notes = manifestNotes(JSONObject(fetch(url) ?: return), url)
            notesAt = System.currentTimeMillis()
        } catch (e: CancellationException) { throw e
        } catch (t: Throwable) { Log.d(PythonBridge.TAG, "ProviderUpdates notes: ${t.safeMessage()}") }
    }

    /** Badge shown: changes found and nobody signed in. */
    val badge: Boolean get() = available && !CineoAccount.signedIn

    suspend fun checkIfDue(p: ProviderPaths) {
        if (CineoAccount.signedIn || System.currentTimeMillis() - checkedAt < TTL_MS) return
        check(p)
    }

    /** After a clean update everything is current; the next check comes with the next start / TTL. */
    fun markUpdated() { available = false }

    private suspend fun check(p: ProviderPaths) = mutex.withLock {
        if (System.currentTimeMillis() - checkedAt < TTL_MS) return@withLock
        val repos = ProviderManager.repos(p)
        var any = false
        var ok = true
        for (r in repos) {
            try {
                val manifest = JSONObject(fetch(r) ?: continue)
                if (repoHasChanges(manifest, r, ProviderManager.installed(p), Tb7.configured()) { File(p.externalDir, it).isFile }) any = true
            } catch (e: CancellationException) { throw e
            } catch (t: Throwable) { ok = false; Log.d(PythonBridge.TAG, "ProviderUpdates: ${LogMask.mask(r)} ${t.safeMessage()}") }
        }
        available = any
        if (ok) checkedAt = System.currentTimeMillis() // a failed check (no internet) is tried again next time
    }

    /** The manifest text; a 304 reuses the copy from the previous answer. */
    private suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        if (!isUrlAllowed(url, BuildConfig.DEBUG, BuildConfig.CINEO_SERVER_URL)) return@withContext null
        val cached = cache[url]
        val req = Request.Builder().url(url).apply { if (cached != null) header("If-None-Match", cached.first) }.build()
        http.newCall(req).execute().use { r ->
            when {
                r.code == 304 && cached != null -> cached.second
                r.isSuccessful -> {
                    val body = r.body.byteStream().readUpTo(256 * 1024).toString(Charsets.UTF_8)
                    r.header("ETag")?.let { cache[url] = it to body }
                    body
                }
                else -> error("HTTP ${r.code}")
            }
        }
    }
}
