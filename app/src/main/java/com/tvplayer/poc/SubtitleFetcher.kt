package com.tvplayer.poc

import android.util.Log
import androidx.media3.common.MimeTypes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Max number of auto-fetched Polish variants (timing differs between releases, so the user can cycle with ▼). */
internal const val MAX_AUTO_SUBTITLES = 5
private const val OPENSUBTITLES_V3 = "https://opensubtitles-v3.strem.io/subtitles"

/**
 * True for English / original-language sources ("ENG", "EN", "Oryginał"…), never for anything Polish
 * ("PL", "PL Lektor", "PL Dubbing", "PL Napisy"). Unknown languages are not English.
 */
internal fun isEnglishSource(language: String): Boolean {
    if (language.isBlank() || languageRank(language) == 0) return false
    return languageRank(language) == 1 || Regex("orygina|original", RegexOption.IGNORE_CASE).containsMatchIn(language)
}

/** `.vtt` -> WebVTT, everything else (`.srt`, no extension, query strings…) -> SubRip. */
internal fun subtitleMime(url: String): String {
    val path = url.substringBefore('#').substringBefore('?').lowercase()
    return if (path.endsWith(".vtt")) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP
}

/** Parses the Stremio/OpenSubtitles v3 answer: keeps `pol`/`pl` entries, unique URLs, at most [MAX_AUTO_SUBTITLES]. Never throws. */
internal fun parsePolishSubtitles(json: String): List<SubtitleTrack> = parseSubtitles(json, SubLang.PL)

/** The same for any [lang]: keeps entries in that language ("pol"/"pl" or "eng"/"en"). Never throws. */
internal fun parseSubtitles(json: String, lang: SubLang): List<SubtitleTrack> = try {
    val arr = JSONObject(json).optJSONArray("subtitles")
    val urls = LinkedHashSet<String>()
    if (arr != null) for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val l = o.optString("lang").trim().lowercase()
        val url = o.optString("url").trim()
        if (l in lang.codes.take(2) && (url.startsWith("http://") || url.startsWith("https://"))) urls.add(url)
        if (urls.size >= MAX_AUTO_SUBTITLES) break
    }
    urls.mapIndexed { i, u -> SubtitleTrack(u, lang.codes.first(), "${lang.label} #${i + 1}") }
} catch (e: Exception) {
    emptyList()
}

/** Stremio addon path: `movie/{imdb}.json` or `series/{imdb}:{season}:{episode}.json`. */
internal fun subtitlesUrl(imdbId: String, isTv: Boolean, season: Int?, episode: Int?): String? = when {
    imdbId.isBlank() -> null
    !isTv -> "$OPENSUBTITLES_V3/movie/$imdbId.json"
    season != null && episode != null -> "$OPENSUBTITLES_V3/series/$imdbId:$season:$episode.json"
    else -> null
}

object SubtitleFetcher {
    private val client by lazy {
        Net.client.newBuilder().callTimeout(4, TimeUnit.SECONDS).build()
    }

    /** Subtitles in [lang] for an English source; empty on any problem (no imdb id, offline, timeout, bad JSON). */
    suspend fun subtitlesFor(info: PlaybackInfo?, lang: SubLang): List<SubtitleTrack> = withContext(Dispatchers.IO) {
        try {
            val movie = info?.movie ?: return@withContext emptyList()
            val imdb = movie.imdbId.ifBlank {
                try { Tmdb.details(movie).imdbId } catch (e: CancellationException) { throw e } catch (t: Throwable) { "" }
            }
            val url = subtitlesUrl(imdb, movie.isTv, info.season, info.episode) ?: return@withContext emptyList()
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) emptyList() else parseSubtitles(r.body.string(), lang)
            }.also { Log.d(PythonBridge.TAG, "SubtitleFetcher: ${it.size} subtitle(s) (${lang.name}) for $url") }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.d(PythonBridge.TAG, "SubtitleFetcher: skipped ($t)")
            emptyList()
        }
    }
}
