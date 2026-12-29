package com.tvplayer.poc

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** A provider the account has switched OFF (`disabled` in /api/app/sync); it may never have been downloaded here. */
data class SyncDisabled(val id: String, val name: String, val filename: String, val section: String)

/**
 * What the last sync told us about the account's providers: file name -> account id (the id used by
 * `PUT /api/app/providers/<id>`; `own-<n>` for files uploaded on the website) and the switched-off ones.
 * Kept on disk so the list is right after a restart, before the first sync.
 */
data class AccountView(
    val ids: Map<String, String> = emptyMap(),
    val disabled: List<SyncDisabled> = emptyList(),
    /** Masked e-mail from the last sync (null: not sent by the server yet). */
    val email: String? = null,
    /** The last sync offered the tb7 plugin (the account has received a tb7 / xt7 login at some point). */
    val tb7Offered: Boolean = false,
    /** The last sync offered the TorBox plugin (TorBox is set up / switched on for the account). */
    val torboxOffered: Boolean = false,
) {
    /** The view after the account accepted a switch: the provider joins or leaves the switched-off list. */
    fun withToggled(accountId: String, filename: String, name: String, enabled: Boolean): AccountView {
        val rest = disabled.filter { it.filename != filename }
        return copy(ids = ids + (filename to accountId), disabled = if (enabled) rest else rest + SyncDisabled(accountId, name, filename, ""))
    }

    fun toJson(): String = JSONObject()
        .put("ids", JSONObject(ids as Map<*, *>))
        .put("disabled", JSONArray().also { a ->
            disabled.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("filename", it.filename).put("section", it.section)) }
        })
        .also { o -> if (email != null) o.put("email", email); if (tb7Offered) o.put("tb7Offered", true); if (torboxOffered) o.put("torboxOffered", true) }
        .toString()

    companion object {
        fun fromJson(text: String?): AccountView = runCatching {
            val o = JSONObject(text ?: return EMPTY)
            val ids = o.optJSONObject("ids")?.let { j -> j.keys().asSequence().associateWith { j.getString(it) } } ?: emptyMap()
            val d = o.optJSONArray("disabled")
            val disabled = if (d == null) emptyList() else List(d.length()) { i -> d.getJSONObject(i) }.mapNotNull { e ->
                val id = e.optString("id"); val file = e.optString("filename")
                if (id.isBlank() || file.isBlank()) null else SyncDisabled(id, e.optString("name", id), file, e.optString("section"))
            }
            AccountView(ids, disabled, o.optString("email").takeIf { !o.isNull("email") && it.isNotBlank() }, o.optBoolean("tb7Offered", false), o.optBoolean("torboxOffered", false))
        }.getOrDefault(EMPTY)

        val EMPTY = AccountView()
    }
}

/** One line of the providers list on the Settings screen. */
data class ProviderRow(
    val filename: String,
    /** Id used by the local runner (`ext:<file>`), or null when the file is not on this device yet. */
    val localId: String?,
    /** Id on the Cineo account, or null for a provider installed by hand (then only the local switch exists). */
    val accountId: String?,
    val name: String,
    val enabled: Boolean,
    val requiresConfig: Boolean,
    /** Needs a login to the service and this device has none saved (badge "wymaga zalogowania"). */
    val needsLogin: Boolean = false,
    /** Asks for a login (login + password); settings-only providers keep the gear without the note. */
    val requiresLogin: Boolean = requiresConfig,
)

/** Providers that ask for a login in their own row (tb7 and TorBox have their own panels and hints). */
internal fun loginProvider(filename: String, requiresLogin: Boolean): Boolean {
    val id = filename.removeSuffix(".py")
    return requiresLogin && id != TORBOX_PLUGIN_ID && id != TB7_PLUGIN_ID
}

internal fun isTorBoxPlugin(filename: String) = filename.removeSuffix(".py") == TORBOX_PLUGIN_ID

private fun displayName(filename: String) = filename.removeSuffix(".py").removeSuffix("_provider")

/**
 * The list shown under "WYKRYCI / AKTYWNI DOSTAWCY". The TorBox plugin is never listed (its state follows the TorBox key
 * or the account). Signed in: what is on this device, plus the account's switched-off providers that were never
 * downloaded; the account's `disabled` list wins over a stale local "on". Sorted by name.
 */
fun buildProviderRows(local: List<ProviderInfo>, signedIn: Boolean, view: AccountView, withLogin: Set<String> = emptySet()): List<ProviderRow> {
    val offOnAccount = if (signedIn) view.disabled.filter { !isTorBoxPlugin(it.filename) }.associateBy { it.filename } else emptyMap()
    val rows = local.filter { !isTorBoxPlugin(it.filename) }.map { p ->
        ProviderRow(
            filename = p.filename,
            localId = p.id,
            accountId = if (signedIn) view.ids[p.filename] ?: offOnAccount[p.filename]?.id else null,
            name = displayName(p.filename).ifBlank { p.name.removeSuffix("_provider") },
            enabled = p.enabled && p.filename !in offOnAccount,
            requiresConfig = p.requiresConfig,
            needsLogin = loginProvider(p.filename, p.requiresLogin) && p.filename !in withLogin,
            requiresLogin = p.requiresLogin,
        )
    }.toMutableList()
    val have = rows.map { it.filename }.toSet()
    for (d in offOnAccount.values) if (d.filename !in have) {
        rows += ProviderRow(d.filename, null, d.id, displayName(d.filename), enabled = false, requiresConfig = false)
    }
    // fixed order (never by the switch): providers that need a login first, then the rest, each by name
    return rows.sortedWith(compareBy({ !loginProvider(it.filename, it.requiresLogin) }, { it.name.lowercase() }))
}

/**
 * Settings → Aplikacja → "Dostawcy z uwagami": one note per switched-on provider, by name. Priority: the last search
 * error, then a missing login, then the note from repo.json ([repoNotes] by file name; an older server sends none).
 */
fun providerNoteList(rows: List<ProviderRow>, searchNotes: Map<String, String>, repoNotes: Map<String, String>): List<Pair<String, String>> =
    rows.filter { it.enabled }.mapNotNull { r ->
        val note = searchNotes[r.name]
            ?: (if (r.needsLogin) "wymaga zalogowania do serwisu" else null)
            ?: repoNotes[r.filename]
        note?.let { r.name to it }
    }.sortedBy { it.first.lowercase() }

fun enabledCount(rows: List<ProviderRow>) = rows.count { it.enabled }

/** "5 z 7 włączonych". */
fun enabledOfTotal(rows: List<ProviderRow>) = "${enabledCount(rows)} z ${rows.size} włączonych"

/** Line under the "Ustawienia" title. */
fun settingsSubtitle(signedIn: Boolean, rows: List<ProviderRow>?): String = when {
    rows == null -> "Ładowanie…"
    signedIn -> "Konto Cineo połączone  ·  " + enabledCount(rows).let { if (it == 1) "1 aktywny dostawca" else "$it aktywnych dostawców" }
    else -> "Nie zalogowano  ·  " + rows.size.let { if (it == 1) "1 dostawca wykryty" else "$it dostawców wykrytych" }
}

/**
 * Whether the TorBox plugin should be on: exactly when a TorBox key is on the device, with one exception - a signed-in
 * Cineo account that explicitly switched it off ([accountDisabled]: listed in `disabled` of the last sync). An account that
 * merely does not mention the plugin never switches it off. No key = off (the plugin is hidden in Settings anyway).
 */
fun torboxPluginDesired(cineoSignedIn: Boolean, hasTorBoxKey: Boolean, accountDisabled: Boolean = false): Boolean =
    hasTorBoxKey && !(cineoSignedIn && accountDisabled)

enum class ToggleResult { Ok, Unauthorized, NotOnAccount, RateLimited, Failed }

/** What the user is told when a switch could not be saved (Unauthorized is handled by signing out instead). */
fun toggleFailureMessage(r: ToggleResult): String = when (r) {
    ToggleResult.RateLimited -> "Za dużo zmian naraz. Spróbuj za chwilę."
    ToggleResult.NotOnAccount -> "Ten dostawca nie należy do Twojego konta. Synchronizuję…"
    ToggleResult.Unauthorized -> "Sesja wygasła lub urządzenie odłączone, zaloguj ponownie."
    else -> "Nie udało się zapisać na koncie"
}

/**
 * `PUT /api/app/providers/<id>` {"enabled": bool} with the device token. [call] performs the request and returns
 * (HTTP code, body); it may throw on network errors. The body is not used (and never logged).
 */
fun sendProviderToggle(serverUrl: String, deviceToken: String, id: String, enabled: Boolean, call: (Request) -> Pair<Int, String>): ToggleResult {
    val req = try {
        Request.Builder()
            .url("${serverUrl.trimEnd('/')}/api/app/providers/".toHttpUrl().newBuilder().addPathSegment(id).build())
            .header("Authorization", "Bearer $deviceToken")
            .put(JSONObject().put("enabled", enabled).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
    } catch (_: Exception) { return ToggleResult.Failed }
    val code = try { call(req).first } catch (e: CancellationException) { throw e } catch (_: Throwable) { return ToggleResult.Failed }
    return when (code) {
        200 -> ToggleResult.Ok
        401 -> ToggleResult.Unauthorized
        404 -> ToggleResult.NotOnAccount
        429 -> ToggleResult.RateLimited
        else -> ToggleResult.Failed
    }
}

/**
 * providers_config.json (`{"disabled": [ids]}`, the runner's format) with [id] switched on or off; null when nothing
 * changes. Done in plain Kotlin so the TorBox rule can run at start without waking Python.
 */
/** True unless providers_config.json (`{"disabled": [ids]}`) lists [id]. A missing / unreadable file = enabled (the runner's rule). */
fun isProviderEnabledInConfig(configText: String?, id: String): Boolean = runCatching {
    val a = JSONObject(configText ?: return@runCatching true).optJSONArray("disabled") ?: return@runCatching true
    (0 until a.length()).none { a.optString(it).equals(id, ignoreCase = true) }
}.getOrDefault(true)

fun withProviderEnabled(configText: String?, id: String, enabled: Boolean): String? {
    val current = runCatching {
        JSONObject(configText ?: return@runCatching emptyList<String>()).optJSONArray("disabled")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()
    }.getOrDefault(emptyList())
    val without = current.filterNot { it.equals(id, ignoreCase = true) }
    val next = if (enabled) without else (without + id)
    if (next.toSet() == current.toSet() && configText != null) return null
    if (next.isEmpty() && configText == null) return null
    return JSONObject().put("disabled", JSONArray(next.sorted())).toString()
}
