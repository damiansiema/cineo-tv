package com.tvplayer.poc

import kotlinx.coroutines.CancellationException
import okhttp3.Request
import org.json.JSONObject

/** What [TorBoxKeyStore] needs from [SecretStore]; an interface so the logic runs in plain JVM tests. */
interface SecretVault {
    fun get(name: String): String?
    /** Lenient: falls back to app-private storage when the Keystore is broken (keeps a login rather than losing it). */
    fun put(name: String, value: String)
    /** Strict: only an AES-GCM (Keystore) write that reads back; false otherwise. Nothing is stored unencrypted. */
    fun putStrict(name: String, value: String): Boolean
    fun remove(name: String)
}

/**
 * The TorBox API key, encrypted in the [SecretVault]. [SOURCE] remembers HOW the key got here: a key received from the
 * website ("handoff") is removed when the Cineo account is logged out / the device unlinked; a key typed or scanned in
 * the TorBox login (no marker) is the user's own and stays.
 * Keys are never logged or put in messages.
 */
class TorBoxKeyStore(private val vault: SecretVault) {
    fun load(): String? = vault.get(KEY)?.takeIf { it.isNotBlank() }

    /** Typed / QR login. True when the key reads back. */
    fun saveManual(key: String): Boolean {
        vault.put(KEY, key)
        vault.remove(SOURCE)
        return load() == key
    }

    /** From the website. Strict: false (and nothing kept) when it cannot be stored encrypted. */
    fun saveHandoff(key: String): Boolean {
        if (!vault.putStrict(KEY, key)) { vault.remove(KEY); return false }
        if (!vault.putStrict(SOURCE, HANDOFF)) { clear(); return false }
        return true
    }

    fun clear() { vault.remove(KEY); vault.remove(SOURCE) }

    /** Account logout / unlink: drops the key only when it came from the website. True when something was removed. */
    fun clearHandoffKey(): Boolean {
        if (vault.get(SOURCE) != HANDOFF) return false
        val had = load() != null
        clear()
        return had
    }

    companion object {
        const val KEY = "torbox_api_key"
        const val SOURCE = "torbox_key_source"
        const val HANDOFF = "handoff"
    }
}

enum class HandoffOutcome {
    /** 204: nothing waiting. */
    Empty,
    /** 401 / 429 / 503 / other codes / no network: nothing changed, try again at the next sync. */
    Retry,
    /** 200 and stored. */
    Saved,
    /** 200 but not stored: the server already deleted it, so the user must send it again. */
    SaveFailed,
    /** 426 app_too_old (tb7 handoff only): the server kept the data, this app is too old for it. */
    AppTooOld,
}

/** Receiving the key the user sent from the website (`GET /api/app/torbox/handoff`, deleted by the server on delivery). */
object TorBoxHandoff {
    /** [call] performs the request and returns (HTTP code, body); it may throw on network errors. The body is never logged. */
    fun receive(serverUrl: String, deviceToken: String, store: TorBoxKeyStore, call: (Request) -> Pair<Int, String>): HandoffOutcome {
        val req = Request.Builder().url("${serverUrl.trimEnd('/')}/api/app/torbox/handoff").header("Authorization", "Bearer $deviceToken").get().build()
        val (code, body) = try { call(req) } catch (e: CancellationException) { throw e } catch (_: Throwable) { return HandoffOutcome.Retry }
        return when (code) {
            204 -> HandoffOutcome.Empty
            200 -> {
                val key = parseKey(body) ?: return HandoffOutcome.SaveFailed
                // the server keeps the key 10 minutes for every device: the same key on the next sync is nothing new
                // (no re-save, no reload and no extra TorBox requests; a key typed in by hand keeps its source)
                if (store.load() == key) return HandoffOutcome.Empty
                if (store.saveHandoff(key)) HandoffOutcome.Saved else HandoffOutcome.SaveFailed
            }
            else -> HandoffOutcome.Retry
        }
    }

    internal fun parseKey(body: String): String? = try {
        JSONObject(body).optString("key").trim().takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
    } catch (_: Exception) { null }
}

/** Result of [migrateLegacyTorBox]: the new provider_credentials.json text (null = leave the file) and whether to wipe the old prefs entry. */
data class LegacyMigration(val credsJson: String?, val clearPrefs: Boolean)

/**
 * One-off move of plaintext copies into the encrypted store: the old `cineo_torbox` preference and the `torbox_provider`
 * entry of provider_credentials.json. A plaintext copy is removed only once the key is safely in [store];
 * when storing fails nothing is touched (the user stays logged in and it is retried at the next start).
 */
fun migrateLegacyTorBox(store: TorBoxKeyStore, prefsKey: String?, credsJson: String?): LegacyMigration {
    val creds = runCatching { credsJson?.let { JSONObject(it) } }.getOrNull()
    val entry = creds?.optJSONObject(TORBOX_PLUGIN_ID)
    val fromCreds = entry?.let { listOf("password", "username", "login").map { f -> it.optString(f).trim() }.firstOrNull { v -> v.isNotEmpty() } }
    val legacy = prefsKey?.trim().orEmpty().ifEmpty { fromCreds.orEmpty() }
    if (store.load() == null && legacy.isNotEmpty() && !store.saveManual(legacy)) return LegacyMigration(null, false)
    val secured = store.load() != null
    return LegacyMigration(
        credsJson = if (secured && entry != null) creds.apply { remove(TORBOX_PLUGIN_ID) }.toString(1) else null,
        clearPrefs = secured && prefsKey != null,
    )
}

/** Id (module name) of the TorBox plugin; its credentials are looked up under this name. */
const val TORBOX_PLUGIN_ID = "torbox_provider"

/**
 * Settings → TorBox hint: the account has TorBox (the sync offers its plugin) but this device has no key (after a
 * logout, or a device that synced after the 10 minutes). Older servers: same signal, nothing new needed.
 */
internal fun showTorBoxHint(signedIn: Boolean, offeredBySync: Boolean, hasKey: Boolean) = signedIn && offeredBySync && !hasKey
