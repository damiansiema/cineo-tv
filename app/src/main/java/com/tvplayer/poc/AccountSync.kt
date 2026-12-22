package com.tvplayer.poc

import org.json.JSONObject

/** Pure logic of the Cineo account: server responses, the sync list and "what to switch off". No Android, no network. */

/** A provider plugin on the account's sync list (`/api/app/sync` -> `providers`). */
data class SyncProvider(
    val id: String,
    val name: String,
    val version: Int,
    val url: String,
    val sha256: String,
    /** Helper library (e.g. cineresolvers): installed, but never listed or switched off. */
    val library: Boolean,
)

/** One of the user's own repositories (`own`): an uploaded .py file, or a link to a repo.json / .py. */
data class SyncOwn(val id: String, val kind: String, val url: String, val filename: String?, val sha256: String?)

data class SyncList(
    val providers: List<SyncProvider>,
    val own: List<SyncOwn>,
    val skipped: List<String>,
    val torboxPending: Boolean = false,
    val tb7Pending: Boolean = false,
    /** Providers the account switched off (may never have been downloaded here). Older servers send none. */
    val disabled: List<SyncDisabled> = emptyList(),
    /** The account's e-mail, masked by the server ("j***i@example.com"); null from older servers. */
    val email: String? = null,
)

private val SHA256_RE = Regex("^[0-9a-f]{64}$")
internal val PLUGIN_FILE_RE = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]*\\.py$")

/** The file name at the end of a URL path (or null when it is not a valid plugin name). */
internal fun pluginFileName(url: String): String? =
    runCatching { java.net.URI(url).path.substringAfterLast('/') }.getOrNull()?.takeIf { PLUGIN_FILE_RE.matches(it) && it.length <= 100 }

/**
 * Parses the `/api/app/sync` body. A broken entry is skipped (and named in [SyncList.skipped]) instead of failing the
 * whole sync; a body that is not the expected object throws. Every plugin needs a valid sha256: without it the entry is
 * skipped, because the sum is what protects against a swapped file.
 */
fun parseSync(body: String): SyncList {
    val root = try { JSONObject(body) } catch (e: Exception) { throw IllegalArgumentException("Nieprawidłowa odpowiedź serwera") }
    if (!root.optBoolean("ok", false)) throw IllegalArgumentException(root.optString("error", "Serwer odrzucił synchronizację"))
    val skipped = mutableListOf<String>()
    val providers = mutableListOf<SyncProvider>()
    root.optJSONArray("providers")?.let { a ->
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val sha = o.optString("sha256").trim().lowercase()
            val url = o.optString("url")
            when {
                id.isBlank() || pluginFileName(url) == null -> skipped += (id.ifBlank { "#$i" }) + ": nieprawidłowy adres pliku"
                !SHA256_RE.matches(sha) -> skipped += "$id: brak sumy sha256"
                else -> providers += SyncProvider(id, o.optString("name", id), o.optInt("version", 0), url, sha, o.optBoolean("library", false))
            }
        }
    }
    val own = mutableListOf<SyncOwn>()
    root.optJSONArray("own")?.let { a ->
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("id", "own-$i")
            val kind = o.optString("kind")
            val url = o.optString("url")
            val sha = o.optString("sha256").trim().lowercase()
            val filename = o.optString("filename").takeIf { it.isNotBlank() }
            when {
                url.isBlank() -> skipped += "$id: brak adresu"
                kind == "file" && (filename == null || !PLUGIN_FILE_RE.matches(filename)) -> skipped += "$id: nieprawidłowa nazwa pliku"
                kind == "file" && !SHA256_RE.matches(sha) -> skipped += "${filename ?: id}: brak sumy sha256"
                kind == "file" || kind == "url" -> own += SyncOwn(id, kind, url, filename, sha.takeIf { it.isNotEmpty() })
                else -> skipped += "$id: nieznany rodzaj ($kind)"
            }
        }
    }
    val disabled = root.optJSONArray("disabled")?.let { a ->
        List(a.length()) { i -> a.optJSONObject(i) }.filterNotNull().mapNotNull { e ->
            val id = e.optString("id"); val file = e.optString("filename")
            if (id.isBlank() || !PLUGIN_FILE_RE.matches(file)) null else SyncDisabled(id, e.optString("name", id), file, e.optString("section"))
        }
    } ?: emptyList()
    return SyncList(providers, own, skipped, root.optBoolean("torboxPending", false), root.optBoolean("tb7Pending", false), disabled, maskedEmail(root))
}

/**
 * What to do locally after a sync. [managed] = file names the account provides now (helper libraries excluded).
 * Plugins that were provided before but are gone from the list while the server still has them (switched off on the
 * site, section uninstalled) are only SWITCHED OFF here: their files and saved logins stay, so switching them back on in
 * the site just works. Only plugins removed from the server itself are deleted, separately and with safeguards
 * (planAccountPrune in ProviderUpdates.kt). [toEnable] re-enables only what an earlier sync switched off, so a local manual toggle of a
 * plugin that is still on the list is left alone. Files installed by hand are never in [managed].
 */
data class SyncPlan(val managed: Set<String>, val toDisable: Set<String>, val toEnable: Set<String>, val disabledBySync: Set<String>)

fun planSync(prevManaged: Set<String>, prevDisabledBySync: Set<String>, current: Set<String>, applyRemovals: Boolean, exempt: Set<String> = emptySet()): SyncPlan {
    // [exempt] (the TorBox plugin) is owned by the TorBox key rule, never by the account list: sync neither switches it off nor on
    val p = planSyncCore(prevManaged, prevDisabledBySync, current, applyRemovals)
    return SyncPlan(p.managed - exempt, p.toDisable - exempt, p.toEnable - exempt, p.disabledBySync - exempt)
}

private fun planSyncCore(prevManaged: Set<String>, prevDisabledBySync: Set<String>, current: Set<String>, applyRemovals: Boolean): SyncPlan {
    if (!applyRemovals) {
        // some download failed: do not guess what is gone; keep everything known and only add the new
        return SyncPlan(prevManaged + current, emptySet(), prevDisabledBySync intersect current, prevDisabledBySync - current)
    }
    val toDisable = prevManaged - current
    val toEnable = prevDisabledBySync intersect current
    return SyncPlan(current, toDisable, toEnable, (prevDisabledBySync + toDisable) - current)
}

/** The device-code flow (`/api/device/start`). */
data class DeviceStart(val deviceCode: String, val userCode: String, val verificationUrl: String, val interval: Int, val expiresIn: Int)

fun parseDeviceStart(body: String): DeviceStart {
    val o = try { JSONObject(body) } catch (e: Exception) { throw IllegalArgumentException("Nieprawidłowa odpowiedź serwera") }
    if (!o.optBoolean("ok", false)) throw IllegalArgumentException(o.optString("error", "Serwer odrzucił prośbę"))
    val device = o.optString("device_code")
    val user = o.optString("user_code")
    val url = o.optString("verification_url")
    require(device.isNotBlank() && user.isNotBlank() && url.isNotBlank()) { "Niepełna odpowiedź serwera" }
    return DeviceStart(device, user, url, o.optInt("interval", 3).coerceIn(2, 15), o.optInt("expires_in", 600).coerceIn(30, 1800))
}

sealed interface DevicePoll {
    data object Pending : DevicePoll
    data object SlowDown : DevicePoll
    data object Denied : DevicePoll
    data object Expired : DevicePoll
    /** The device token. It is delivered once: save it right away. */
    class Approved(val token: String) : DevicePoll
}

/** `/api/device/poll`: HTTP 429 means "slow down"; everything else comes in `status`. */
fun parseDevicePoll(httpCode: Int, body: String): DevicePoll {
    if (httpCode == 429) return DevicePoll.SlowDown
    val o = try { JSONObject(body) } catch (e: Exception) { throw IllegalArgumentException("Nieprawidłowa odpowiedź serwera") }
    if (!o.optBoolean("ok", false)) throw IllegalArgumentException(o.optString("error", "Serwer odrzucił zapytanie"))
    return when (o.optString("status")) {
        "pending" -> DevicePoll.Pending
        "denied" -> DevicePoll.Denied
        "expired" -> DevicePoll.Expired
        "approved" -> DevicePoll.Approved(o.optString("token").takeIf { it.isNotBlank() } ?: throw IllegalArgumentException("Serwer nie przysłał tokenu"))
        else -> throw IllegalArgumentException("Nieznany status: ${o.optString("status")}")
    }
}

/** Device name shown in the account panel: the model, else "Telewizor"; at most 40 characters. */
fun deviceDisplayName(model: String?): String = (model ?: "").replace(Regex("[\\u0000-\\u001f<>]"), "").trim().take(40).ifEmpty { "Telewizor" }

/** The address to show next to the code, e.g. `cineo-tv.pages.dev/link` (no scheme). */
fun linkDisplay(serverUrl: String): String = serverUrl.trim().trimEnd('/').substringAfter("://") + "/link"

/** True when [url] is on the same scheme + host + port as [serverUrl]: the account token goes ONLY to that server, never to another host. */
fun sameOrigin(url: String, serverUrl: String): Boolean {
    val a = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return false
    val b = runCatching { java.net.URI(serverUrl.trim()) }.getOrNull() ?: return false
    val ah = a.host ?: return false
    val bh = b.host ?: return false
    val s = a.scheme?.lowercase() ?: return false
    fun port(u: java.net.URI, scheme: String) = if (u.port >= 0) u.port else if (scheme == "https") 443 else 80
    return s == b.scheme?.lowercase() && ah.equals(bh, ignoreCase = true) && port(a, s) == port(b, s)
}


enum class PlaceOutcome { Manual, Unchanged, Added, Updated }

internal const val ACCOUNT_MARKER = "cineo-account"

/**
 * Puts one plugin file from the account on the device and keeps [state] (providers_installed.json) up to date.
 *  - exists but has NO entry in the state (put there by hand): left alone -> [PlaceOutcome.Manual];
 *  - exists with an entry from ANOTHER repository, and this is an account plugin ([marker] = [ACCOUNT_MARKER]): taken over,
 *    i.e. downloaded, verified and replaced like any account plugin, and the entry is re-marked as the account's;
 *    identical content only re-marks it (-> Unchanged);
 *  - a differing entry for a non-account source (a linked repository) is still left alone (Manual);
 *  - [sha] given: it must match the download, otherwise the file is rejected (exception) and nothing is touched.
 */
internal suspend fun placePlugin(
    state: org.json.JSONObject,
    existed: Boolean,
    fname: String,
    sha: String?,
    version: Int,
    marker: String,
    download: suspend () -> ByteArray,
    install: suspend (ByteArray) -> Unit,
): PlaceOutcome {
    val prev = state.optJSONObject(fname)
    if (existed && prev == null) return PlaceOutcome.Manual
    val foreign = existed && prev != null && prev.optString("repo") != marker
    if (foreign && marker != ACCOUNT_MARKER) return PlaceOutcome.Manual
    fun remark(actual: String) { state.put(fname, org.json.JSONObject().put("version", version).put("sha256", actual).put("repo", marker)) }
    if (existed && prev != null && !foreign && sha != null && prev.optString("sha256") == sha) return PlaceOutcome.Unchanged
    val bytes = download()
    val actual = sha256Hex(bytes)
    if (sha != null && sha != actual) error("suma sha256 się nie zgadza, plik odrzucony")
    if (existed && prev != null && prev.optString("sha256") == actual) {
        if (foreign) remark(actual) // same content: only the owner changes
        return PlaceOutcome.Unchanged
    }
    install(bytes)
    remark(actual)
    return if (existed) PlaceOutcome.Updated else PlaceOutcome.Added
}

/** The masked e-mail of the sync answer, for display only: a short text with an "@", else null (missing / older server). */
internal fun maskedEmail(root: JSONObject): String? {
    if (!root.has("email") || root.isNull("email")) return null
    val e = root.optString("email").trim()
    return e.takeIf { it.length in 3..120 && '@' in it && it.none { c -> c.isISOControl() } }
}
