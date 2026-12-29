package com.tvplayer.poc

/** External links shown in Settings (one place). */
object Links {
    const val SITE = "https://cineo-tv.pages.dev"
    const val LINK = "https://cineo-tv.pages.dev/link"
    const val PRIVACY = "https://cineo-tv.pages.dev/prywatnosc"
    const val DISCORD = "https://discord.gg/pV8gB32J6y"
    const val SUPPORT = "https://suppi.pl/cineo"
    /** TorBox sign-up with our referral (the site also has /torbox -> the same link). */
    const val TORBOX_REFERRAL = "https://torbox.app/subscription?referral=629a49fb-e14b-4d5c-9200-b662b0245a5e"
}

/** "https://discord.gg/abc/" -> "discord.gg/abc": the readable address printed next to a QR code. */
fun shortUrl(url: String): String = url.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

/** TV (remote only): QR code + address. Phone / tablet: a button that opens the browser. */
enum class LinkMode { QR, BUTTON }

/** A TV (UI mode television or the leanback feature) or a device without a touch screen gets QR codes; everything else a button. */
fun linkMode(isTelevision: Boolean, hasLeanback: Boolean, hasTouch: Boolean): LinkMode =
    if (isTelevision || hasLeanback || !hasTouch) LinkMode.QR else LinkMode.BUTTON

/** The Settings categories, in the order of the list. */
enum class SettingsCategory(val title: String) {
    ACCOUNT("Konto Cineo"),
    PROVIDERS("Dostawcy"),
    TORBOX("TorBox"),
    APPEARANCE("Wygląd"),
    SUBTITLES("Napisy"),
    PLAYER("Odtwarzacz"),
    APP("Aplikacja"),
    SUPPORT("Wesprzyj projekt"),
}

/** Settings → Wygląd → "Położenie nawigacji" (TV only): the side dock (default) or the top island. */
enum class NavPosition(val label: String) { SIDE("Boczna"), TOP("Górna") }

/** Saved values of Settings → Wygląd (SharedPreferences keys stay as they were before the tab was renamed). */
const val THEME_KEY = "theme"
const val NAV_POSITION_KEY = "nav_position"

/** A saved theme name -> the theme; unknown or missing -> the default (Kinowy). */
fun storedTheme(name: String?): com.tvplayer.poc.ui.AppTheme =
    com.tvplayer.poc.ui.AppTheme.entries.firstOrNull { it.name == name } ?: com.tvplayer.poc.ui.AppTheme.CINEMA

/** The navigation position for someone who never chose one (no saved value): the top island (since 1.8.0). */
val DefaultNavPosition = NavPosition.TOP

/** A saved navigation position -> the position; missing (never chosen) or unknown -> [DefaultNavPosition].
 *  A saved "SIDE" (chosen by hand) stays the side dock. */
fun storedNavPosition(name: String?): NavPosition = NavPosition.entries.firstOrNull { it.name == name } ?: DefaultNavPosition

/** The second line of the "Wygląd" tile: "Kinowy · nawigacja boczna" on TV, the theme alone on a phone. */
fun appearanceSubtitle(theme: com.tvplayer.poc.ui.AppTheme, nav: NavPosition, tv: Boolean): String =
    if (tv) "${theme.label} · nawigacja ${nav.label.lowercase()}" else theme.label

/** "przed chwilą" / "5 min temu" / "3 godz. temu" / "2 dni temu"; null when never synced. */
fun syncAgo(nowMs: Long, lastMs: Long): String? {
    if (lastMs <= 0) return null
    val min = ((nowMs - lastMs).coerceAtLeast(0) / 60_000)
    return when {
        min < 1 -> "przed chwilą"
        min < 60 -> "$min min temu"
        min < 24 * 60 -> "${min / 60} godz. temu"
        else -> (min / (24 * 60)).let { if (it == 1L) "1 dzień temu" else "$it dni temu" }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// subtitles and audio
// ---------------------------------------------------------------------------------------------------------------

enum class SubLang(val label: String, val codes: Array<String>) {
    PL("Polski", arrayOf("pl", "pol", "polish")),
    EN("Angielski", arrayOf("en", "eng", "english")),
}
enum class SubSize(val label: String, val fraction: Float) { SMALL("Mały", 0.045f), MEDIUM("Średni", 0.0533f), LARGE("Duży", 0.065f) }
enum class SubBackground(val label: String, val alpha: Float) { NONE("Brak", 0f), SEMI("Półprzezroczyste", 0.55f), FULL("Pełne", 1f) }
enum class AudioPref(val label: String) { POLISH("Polski"), ORIGINAL("Oryginał") }

private val MULTI_REGEX = Regex("multi", RegexOption.IGNORE_CASE)
private val NAPISY_REGEX = Regex("napisy", RegexOption.IGNORE_CASE)

/** Only a plain English label ("ENG", "EN", "English"); anything with PL in it (Lektor, Dubbing, Napisy, "PL / EN") is not. */
fun isEnglishOnlyLabel(language: String): Boolean = language.isNotBlank() && languageRank(language) == 1

/** Auto subtitles: only for English-labelled sources and only when switched on in Settings. */
fun wantAutoSubtitles(language: String, enabled: Boolean): Boolean = enabled && isEnglishOnlyLabel(language)

/** Several audio languages announced by the label: "PL / EN", "MULTi". */
fun isMultiLanguageLabel(language: String): Boolean =
    MULTI_REGEX.containsMatchIn(language) || (languageRank(language) == 0 && Regex("(^|[^a-z])(eng?|english)([^a-z]|$)", RegexOption.IGNORE_CASE).containsMatchIn(language))

/**
 * Prefer the Polish audio track? Only with the setting on Polish, and never for a source labelled as a Polish voice-over /
 * dubbing / plain PL (those keep the file's own default track). The preference only matters when the file has several
 * audio tracks, so in practice it applies to multi-language files ("PL / EN", MULTi, English-labelled files with a PL track).
 */
fun preferPolishAudio(language: String, pref: AudioPref, multiAudio: Boolean = false): Boolean =
    pref == AudioPref.POLISH && (multiAudio || isMultiLanguageLabel(language) || languageRank(language) != 0)

/**
 * The subtitle languages to switch on by themselves: the chosen language for English sources (setting on); Polish for a source
 * labelled "Napisy" (its subtitles are the point of it); none otherwise (voice-over, dubbing, PL / EN: no subtitles).
 */
fun preferredTextLanguages(language: String, autoEnabled: Boolean, subLang: SubLang): Array<String> = when {
    wantAutoSubtitles(language, autoEnabled) -> subLang.codes
    NAPISY_REGEX.containsMatchIn(language) -> SubLang.PL.codes
    else -> emptyArray()
}

// ---------------------------------------------------------------------------------------------------------------
// provider notes ("Dostawcy z uwagami")
// ---------------------------------------------------------------------------------------------------------------

/** A short note for the list in Settings, from a provider's error text. */
private val POLISH_NOTES = listOf("chwilowo niedostępny w Twojej sieci")

fun providerNote(raw: String): String {
    val e = raw.lowercase()
    // a provider that already says it in Polish (e.g. "chwilowo niedostępny w Twojej sieci") is shown as it is
    POLISH_NOTES.firstOrNull { it.lowercase() in e }?.let { return it }
    return when {
        "403" in e -> "chwilowo niedostępny w Twojej sieci" // a block in front of the site, not a missing login
        listOf("login", "logowan", "zalog", "hasł", "haslo", "password", "credential", "unauthor", "401", "brak danych").any { it in e } ->
            "wymaga zalogowania do serwisu"
        listOf("timeout", "timed out", "connect", "unreachable", "resolve host", "ssl", "network").any { it in e } ->
            "chwilowo niedostępny w Twojej sieci"
        else -> "zgłosił problem przy wyszukiwaniu"
    }
}

/** Provider id as shown to the user: "ext:foo_provider" -> "foo". */
fun providerDisplayName(id: String): String = id.removePrefix("ext:").removeSuffix(".py").removeSuffix("_provider")

/**
 * The notes after a search: providers that failed get (or keep) a note, providers that returned sources lose theirs,
 * the rest stay as they were. TorBox (own files, not a provider) is left out.
 */
fun mergeProviderNotes(old: Map<String, String>, errors: List<ProviderError>, succeeded: Set<String>): Map<String, String> {
    val out = LinkedHashMap(old)
    succeeded.forEach { out.remove(providerDisplayName(it)) }
    errors.forEach { err ->
        if (isTorBoxSource(err.provider, err.provider)) return@forEach
        out[providerDisplayName(err.provider)] = providerNote(err.error)
    }
    return out
}
