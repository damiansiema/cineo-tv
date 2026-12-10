package com.tvplayer.poc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** What a stream really offers: its best picture ("1080p") and the subtitle languages it carries ("PL", "EN"). */
data class ProbeInfo(val quality: String, val subtitles: List<String>)

/**
 * Looks inside a direct HLS stream (its master playlist only: a few KB, no video) to report the real quality and the
 * subtitles it carries, instead of trusting the provider's label. Sources that need resolving, and plain video files,
 * are not probed. Results are cached per URL; any failure just means "unknown".
 */
object StreamProbe {
    private val cache = ConcurrentHashMap<String, ProbeInfo>()
    private val client by lazy {
        Net.client.newBuilder().callTimeout(5, TimeUnit.SECONDS).followRedirects(true).build()
    }

    fun canProbe(src: StreamSource): Boolean =
        !src.needsResolve && src.url.startsWith("http") && ".m3u8" in src.url.substringBefore('?').lowercase()

    suspend fun probe(src: StreamSource): ProbeInfo? {
        if (!canProbe(src)) return null
        cache[src.url]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(src.url).apply { src.headers.forEach { (k, v) -> header(k, v) } }.build()
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    // a master playlist is small; never read a huge body
                    val text = r.body?.source()?.let { s -> s.request(128 * 1024); s.buffer.readUtf8(minOf(s.buffer.size, 128L * 1024)) }.orEmpty()
                    parseMaster(text)
                }
            }.getOrNull()?.also { cache[src.url] = it }
        }
    }

    /** Parses `#EXT-X-STREAM-INF:…RESOLUTION=1920x1080` and `#EXT-X-MEDIA:TYPE=SUBTITLES,LANGUAGE="pl"`. */
    internal fun parseMaster(text: String): ProbeInfo? {
        if (!text.trimStart().startsWith("#EXTM3U")) return null
        var bestW = 0
        var bestH = 0
        val subs = LinkedHashSet<String>()
        text.lineSequence().forEach { line ->
            when {
                line.startsWith("#EXT-X-STREAM-INF") -> {
                    Regex("RESOLUTION=(\\d+)x(\\d+)").find(line)?.let { m ->
                        val w = m.groupValues[1].toInt()
                        val h = m.groupValues[2].toInt()
                        if (w * h > bestW * bestH) { bestW = w; bestH = h }
                    }
                }
                line.startsWith("#EXT-X-MEDIA") && "TYPE=SUBTITLES" in line -> {
                    val lang = attr(line, "LANGUAGE")
                    val name = attr(line, "NAME")
                    langShort(lang ?: name)?.let { subs += it }
                }
            }
        }
        val q = if (bestW > 0) qualityLabel(bestW, bestH) else ""
        if (q.isEmpty() && subs.isEmpty()) return null
        return ProbeInfo(q, subs.toList())
    }

    private fun attr(line: String, key: String): String? =
        Regex("$key=\"([^\"]*)\"").find(line)?.groupValues?.get(1) ?: Regex("$key=([^,]*)").find(line)?.groupValues?.get(1)

    /** "pl" / "pol" / "Polski" -> "PL"; "en" / "eng" / "English" -> "EN"; others: first two letters. */
    internal fun langShort(raw: String?): String? {
        val s = raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
        return when {
            s.startsWith("pl") || s.startsWith("pol") -> "PL"
            s.startsWith("en") -> "EN"
            s.startsWith("de") || s.startsWith("ger") -> "DE"
            s.startsWith("fr") -> "FR"
            s.startsWith("es") || s.startsWith("spa") -> "ES"
            s.startsWith("it") -> "IT"
            else -> s.take(2).uppercase()
        }
    }

    /** By width as well as height, so a wide 1920x800 film still reads 1080p. */
    fun qualityLabel(width: Int, height: Int): String = when {
        width >= 3200 || height >= 2000 -> "4K"
        width >= 1800 || height >= 1000 -> "1080p"
        width >= 1200 || height >= 700 -> "720p"
        width >= 800 || height >= 460 -> "480p"
        width > 0 || height > 0 -> "SD"
        else -> ""
    }
}

/** Subtitle languages a source brings: the provider's own files plus what its HLS playlist carries. */
internal fun subtitleLangs(src: StreamSource, probe: ProbeInfo?): List<String> =
    (src.subtitles.mapNotNull { StreamProbe.langShort(it.lang.ifBlank { it.label }) } + (probe?.subtitles ?: emptyList())).distinct()
