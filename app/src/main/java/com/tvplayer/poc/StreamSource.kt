package com.tvplayer.poc

import org.json.JSONObject

/** External subtitle file (WebVTT) offered by a provider. [lang] is a language code ("pl", "en"…). */
data class SubtitleTrack(val url: String, val lang: String, val label: String)

data class StreamSource(
    val title: String,
    val url: String,
    val quality: String,
    val headers: Map<String, String>,
    val language: String = "",
    val host: String = "",
    val provider: String = "",
    val needsResolve: Boolean = false,
    /** Optional stream type from the provider ("hls", "dash", "progressive" or a MIME type); "" = guess from the URL. */
    val streamType: String = "",
    /** Several audio tracks (MULTi / Dual Audio), from the provider's `multi_audio`. */
    val multiAudio: Boolean = false,
    /** Raw JSON of the provider's resolve_data payload (opaque to Kotlin). */
    val resolveData: String = "{}",
    /** Module id of the provider (builtin name or "ext:<file>"), used by resolve_stream(). */
    val providerId: String = "",
    /** Original source JSON as produced by Python; sent back verbatim to resolve_stream(). */
    val rawJson: String = "",
    /** False = the provider ignored season/episode (series-level sources, not guaranteed for the chosen episode). */
    val episodeAware: Boolean = true,
    /** Optional external .vtt subtitles; empty when the provider returns none. */
    val subtitles: List<SubtitleTrack> = emptyList(),
    /** The source exactly as the list showed it (before "resolve" changed its host / quality / language); what autoplay matches on. */
    val listed: StreamSource? = null,
    /** Optional size text from the provider ("9,74 GB"); only shown (grey, after the host), never used for matching. */
    val size: String = "",
    /** Optional: false = a file not yet on the user's account (pressing it buys / downloads it: asks first); null = the provider does not say. */
    val owned: Boolean? = null,
)

data class ProviderError(val provider: String, val error: String)

data class StreamsResult(val streams: List<StreamSource>, val errors: List<ProviderError>)

/** Parses the JSON returned by runner.get_test_streams(). Throws with the Python traceback on failure. */
fun parseSource(o: JSONObject): StreamSource {
    val h = o.optJSONObject("headers")
    return StreamSource(
        title = o.getString("title"),
        url = o.getString("url"),
        quality = o.optString("quality"),
        headers = h?.keys()?.asSequence()?.associateWith { h.getString(it) } ?: emptyMap(),
        language = o.optString("language"),
        host = o.optString("host"),
        provider = o.optString("provider"),
        needsResolve = o.optBoolean("needs_resolve", false),
        streamType = o.optString("stream_type").ifBlank { o.optString("mime_type") }.trim(),
        // the app's Python runner passes only known source fields, so plugins also put it in resolve_data
        multiAudio = o.optBoolean("multi_audio", false) || o.optJSONObject("resolve_data")?.optBoolean("multi_audio", false) == true,
        resolveData = (o.optJSONObject("resolve_data") ?: JSONObject()).toString(),
        providerId = o.optString("provider_id"),
        rawJson = o.toString(),
        episodeAware = o.optBoolean("episode_aware", true),
        size = when (val v = o.opt("size")) { is Number -> sizeTextFromBytes(v.toLong()); is String -> if (v.isNotBlank() && v.all(Char::isDigit)) sizeTextFromBytes(v.toLong()) else normalizeSize(v); else -> "" },
        owned = if (o.has("owned") && !o.isNull("owned")) o.optBoolean("owned") else null,
        subtitles = o.optJSONArray("subtitles")?.let { a ->
            List(a.length()) { i -> a.optJSONObject(i) }.filterNotNull().mapNotNull { t ->
                val u = t.optString("url")
                if (u.isBlank()) null else SubtitleTrack(u, t.optString("lang"), t.optString("label").ifBlank { t.optString("lang") })
            }
        } ?: emptyList(),
    )
}

fun parseStreams(json: String): List<StreamSource> = parseStreamsResult(json).streams

fun parseStreamsResult(json: String): StreamsResult {
    val root = JSONObject(json)
    if (!root.optBoolean("ok")) {
        error(LogMask.mask(root.optString("error") + "\n" + root.optString("traceback")))
    }
    val arr = root.getJSONArray("streams")
    val streams = List(arr.length()) { i -> parseSource(arr.getJSONObject(i)) }
    val errs = root.optJSONArray("errors")
    val errors = if (errs == null) emptyList() else List(errs.length()) { i ->
        val e = errs.getJSONObject(i)
        ProviderError(e.optString("provider"), LogMask.mask(e.optString("error")))
    }
    return StreamsResult(sortSources(streams), errors)
}

// Polish words count as Polish too ("Lektor AI", "Dubbing", "Napisy" without "PL", e.g. from TorBox)
private val PL_REGEX = Regex("(^|[^a-z])pl([^a-z]|$)|polish|polski|lektor|dubbing|napisy", RegexOption.IGNORE_CASE)
private val EN_REGEX = Regex("(^|[^a-z])(eng?|english)([^a-z]|$)", RegexOption.IGNORE_CASE)

/** 0 = Polish (anything containing PL), 1 = English, 2 = other. */
internal fun languageRank(language: String): Int = when {
    PL_REGEX.containsMatchIn(language) -> 0
    EN_REGEX.containsMatchIn(language) -> 1
    else -> 2
}

private val AI_LECTOR_REGEX = Regex("lektor\\s*(ai|ivo)|(^|[^a-z0-9])(ai|ivo)([^a-z0-9]|$)", RegexOption.IGNORE_CASE)

/**
 * A synthetic ("AI") Polish voice-over. Providers mark it in the language ("Lektor AI", "PL AI", "IVO") or, like
 * filman, in the `sound` field of resolve_data; the title is only checked for an explicit "Lektor AI/IVO".
 */
internal fun isAiLector(src: StreamSource): Boolean {
    if (AI_LECTOR_REGEX.containsMatchIn(src.language)) return true
    val o = runCatching { org.json.JSONObject(src.resolveData) }.getOrNull()
    if (o != null && listOf("sound", "lang", "language", "audio").any { AI_LECTOR_REGEX.containsMatchIn(o.optString(it)) }) return true
    return Regex("lektor\\s*(ai|ivo)", RegexOption.IGNORE_CASE).containsMatchIn(src.title)
}

/** The audio label on the sources list: "Lektor AI" for AI voice-overs, otherwise the provider's language as is. */
internal fun audioLabel(src: StreamSource): String = if (isAiLector(src)) "Lektor AI" else src.language

internal fun audioRank(src: StreamSource): Int = if (isAiLector(src)) 0 else languageRank(src.language)

/** 0 = 4K/2160p ... 4 = 360p, 5 = other/unknown. */
internal fun qualityRank(quality: String): Int {
    val q = quality.trim().lowercase()
    return when {
        q.contains("4k") || q.contains("2160") -> 0
        q.contains("1080") -> 1
        q.contains("720") -> 2
        q.contains("480") -> 3
        q.contains("360") -> 4
        else -> 5
    }
}

/**
 * Deterministic order: language (PL, ENG, other) -> quality (4K..360p, other)
 * -> provider, host (case-insensitive) -> title, url as final tie-breakers.
 */
fun sortSources(sources: List<StreamSource>): List<StreamSource> = sources.sortedWith(
    compareBy<StreamSource>({ audioRank(it) }, { qualityRank(it.quality) })
        .thenBy { it.provider.lowercase() }
        .thenBy { it.host.lowercase() }
        .thenBy { it.title.lowercase() }
        .thenBy { it.url }
)

/**
 * Subtitles for the whole list.
 * 1. A title already labelled "<provider> · <host>" is shown as is (the provider numbers its own duplicates).
 * 2. No such label but a host: "<provider> · <host>", with "#2", "#3"… only for duplicates (same host, audio, quality).
 * 3. Neither (older / external providers): "<provider> #N", keeping the provider's own number.
 * "(embed)" markers are carried over in 2 and 3.
 */
internal fun sourceSubtitles(streams: List<StreamSource>): List<String> {
    val numbers = HashMap<String, Int>()
    val duplicates = HashMap<String, Int>()
    return streams.map { src ->
        if ('·' in src.title) return@map src.title.trim()
        val name = src.provider.ifBlank {
            src.providerId.removePrefix("ext:").ifBlank { "źródło" }
        }.lowercase()
        val embedTag = if ("(embed)" in src.title) " (embed)" else ""
        val host = src.host.trim()
        if (host.isNotEmpty()) {
            val label = "$name · $host"
            val n = duplicates.merge("$label|${src.language}|${src.quality}", 1, Int::plus) ?: 1
            return@map label + (if (n > 1) " #$n" else "") + embedTag
        }
        val num = Regex("#\\s*([0-9]+)").find(src.title)?.groupValues?.get(1)
            ?: numbers.merge(name, 1, Int::plus)?.toString()
            ?: "1"
        "$name #$num$embedTag"
    }
}

/** Turns raw provider exceptions into something a human can act on. */
internal fun humanizeProviderError(raw: String): String {
    val e = raw.lowercase()
    return when {
        listOf("login", "logowan", "zalog", "hasł", "haslo", "password", "credential", "unauthor", "401", "403", "brak danych")
            .any { it in e } -> "Brak logowania lub odmowa dostępu. Skonfiguruj dane (⚙) w ekranie Dostawcy."
        "timeout" in e -> "Przekroczono czas oczekiwania."
        listOf("host", "resolveurl", "hoster").any { it in e } -> "Błąd hostera: " + raw.lines().first().take(110)
        else -> raw.lines().first().take(140)
    }
}

/** A direct source served over plain http (shown as "bez szyfrowania"). Resolve-first sources are known only after resolving. */
val StreamSource.unencrypted: Boolean get() = !needsResolve && url.trim().startsWith("http://", ignoreCase = true)
