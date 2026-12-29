package com.tvplayer.poc

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tvplayer.poc.ui.AppTheme
import com.tvplayer.poc.ui.ThemeState
import org.json.JSONObject

/** Settings from the Settings screen (SharedPreferences "cineo_settings", observable Compose state). */
object AppSettings {
    private var prefs: SharedPreferences? = null

    /** TorBox files listed next to the providers' sources. */
    var showTorBoxSources by mutableStateOf(true)
        private set
    /** TorBox sources in 4K: the user's choice, or - never changed - on when the screen can show 4K (local only, not synced). */
    var showTorBox4k by mutableStateOf(true)
        private set
    var autoSubtitles by mutableStateOf(true)
        private set
    var subLang by mutableStateOf(SubLang.PL)
        private set
    var subSize by mutableStateOf(SubSize.MEDIUM)
        private set
    var subBackground by mutableStateOf(SubBackground.SEMI)
        private set
    var audioPref by mutableStateOf(AudioPref.POLISH)
        private set
    var autoNextEpisode by mutableStateOf(true)
        private set
    /** Where the TV navigation sits (Settings → Wygląd); local to this device. */
    var navPosition by mutableStateOf(DefaultNavPosition)
        private set
    /** Provider name -> short note, from the last searches (see [mergeProviderNotes]). */
    var providerNotes by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("cineo_settings", Context.MODE_PRIVATE).also { prefs = it }
        showTorBoxSources = p.getBoolean("torbox_sources", true)
        showTorBox4k = torBox4kSetting(if (p.contains("torbox_4k")) p.getBoolean("torbox_4k", true) else null, displaySupports4k(context))
        autoSubtitles = p.getBoolean("auto_subtitles", true)
        subLang = enumOr(p.getString("sub_lang", null), SubLang.PL)
        subSize = enumOr(p.getString("sub_size", null), SubSize.MEDIUM)
        subBackground = enumOr(p.getString("sub_bg", null), SubBackground.SEMI)
        audioPref = enumOr(p.getString("audio_pref", null), AudioPref.POLISH)
        autoNextEpisode = p.getBoolean("auto_next", true)
        ThemeState.theme = storedTheme(p.getString(THEME_KEY, null))
        navPosition = storedNavPosition(p.getString(NAV_POSITION_KEY, null))
        providerNotes = runCatching {
            val o = JSONObject(p.getString("provider_notes", null) ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        enumValues<E>().firstOrNull { it.name == name } ?: default

    private fun put(key: String, value: Any) {
        val e = prefs?.edit() ?: return
        when (value) { is Boolean -> e.putBoolean(key, value); else -> e.putString(key, value.toString()) }
        e.apply()
    }

    fun setShowTorBox(on: Boolean) { showTorBoxSources = on; put("torbox_sources", on) }
    fun changeShowTorBox4k(on: Boolean) { showTorBox4k = on; put("torbox_4k", on) }
    fun setAutoSubs(on: Boolean) { autoSubtitles = on; put("auto_subtitles", on) }
    fun setSubLanguage(v: SubLang) { subLang = v; put("sub_lang", v.name) }
    fun setSubtitleSize(v: SubSize) { subSize = v; put("sub_size", v.name) }
    fun setSubtitleBackground(v: SubBackground) { subBackground = v; put("sub_bg", v.name) }
    fun setAudio(v: AudioPref) { audioPref = v; put("audio_pref", v.name) }
    fun setAutoNext(on: Boolean) { autoNextEpisode = on; put("auto_next", on) }
    fun setTheme(t: AppTheme) { ThemeState.theme = t; put(THEME_KEY, t.name) }
    fun setNav(v: NavPosition) { navPosition = v; put(NAV_POSITION_KEY, v.name) }

    /** After a search: remember which providers reported a problem (see [mergeProviderNotes]). */
    fun noteSearch(result: StreamsResult) {
        val ok = result.streams.map { it.providerId }.toSet()
        val next = mergeProviderNotes(providerNotes, result.errors, ok)
        if (next == providerNotes) return
        providerNotes = next
        put("provider_notes", JSONObject(next as Map<*, *>).toString())
    }
}

/** "Pokazuj źródła 4K": the user's own choice wins; never changed -> on only when the screen can show 4K. */
internal fun torBox4kSetting(stored: Boolean?, screen4k: Boolean): Boolean = stored ?: screen4k

/** A display mode at least 2160 lines high (the shorter side, so a phone held upright counts the same). */
internal fun supports4k(modes: List<Pair<Int, Int>>): Boolean = modes.any { (w, h) -> minOf(w, h) >= 2160 }

private fun displaySupports4k(context: Context): Boolean = runCatching {
    val dm = context.getSystemService(android.hardware.display.DisplayManager::class.java)
    val d = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return@runCatching false
    supports4k(d.supportedModes.map { it.physicalWidth to it.physicalHeight })
}.getOrDefault(false)
