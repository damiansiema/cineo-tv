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
        resolveData = (o.optJSONObject("resolve_data") ?: JSONObject()).toString(),
        providerId = o.optString("provider_id"),
        rawJson = o.toString(),
        episodeAware = o.optBoolean("episode_aware", true),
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
        error(root.optString("error") + "\n" + root.optString("traceback"))
    }
    val arr = root.getJSONArray("streams")
    val streams = List(arr.length()) { i -> parseSource(arr.getJSONObject(i)) }
    val errs = root.optJSONArray("errors")
    val errors = if (errs == null) emptyList() else List(errs.length()) { i ->
        val e = errs.getJSONObject(i)
        ProviderError(e.optString("provider"), e.optString("error"))
    }
    return StreamsResult(sortSources(streams), errors)
}

private val PL_REGEX = Regex("(^|[^a-z])pl([^a-z]|$)|polish|polski", RegexOption.IGNORE_CASE)
private val EN_REGEX = Regex("(^|[^a-z])(eng?|english)([^a-z]|$)", RegexOption.IGNORE_CASE)

/** 0 = Polish (anything containing PL), 1 = English, 2 = other. */
internal fun languageRank(language: String): Int = when {
    PL_REGEX.containsMatchIn(language) -> 0
    EN_REGEX.containsMatchIn(language) -> 1
    else -> 2
}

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
    compareBy<StreamSource>({ languageRank(it.language) }, { qualityRank(it.quality) })
        .thenBy { it.provider.lowercase() }
        .thenBy { it.host.lowercase() }
        .thenBy { it.title.lowercase() }
        .thenBy { it.url }
)
