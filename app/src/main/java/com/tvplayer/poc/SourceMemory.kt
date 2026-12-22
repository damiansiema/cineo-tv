package com.tvplayer.poc

import android.util.Log
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * The source that last played for each movie / series (`<filesDir>/source_memory.json`), so "Kontynuuj oglądanie"
 * and the next-episode countdown can start it again without the source list. Stored: provider id, host, language
 * label, quality and the source's title / file name - never the stream URL itself (those expire and are private),
 * the provider is asked again for a fresh one. Kept per title (the newest) and per episode ("tv:<id>:s<S>e<E>").
 */
object SourceMemory {
    data class Pick(val providerId: String, val host: String, val language: String, val quality: String, val title: String = "")

    private const val MAX_TITLES = 600 // titles and episodes
    private var file: File? = null
    private val picks = LinkedHashMap<String, Pick>()
    private val savedAt = HashMap<String, Long>() // when each fingerprint was saved
    private val io = Executors.newSingleThreadExecutor()

    private fun key(movie: Movie) = "${movie.mediaType}:${movie.id}"
    private fun episodeKey(movie: Movie, season: Int?, episode: Int?) =
        if (movie.isTv && season != null && episode != null) "${key(movie)}:s${season}e$episode" else null

    @Synchronized
    fun init(filesDir: File) {
        if (file != null) return
        val f = File(filesDir, "source_memory.json").also { file = it }
        try {
            if (f.isFile) {
                val o = JSONObject(f.readText())
                o.keys().forEach { k ->
                    val p = o.getJSONObject(k)
                    picks[k] = Pick(p.optString("provider"), p.optString("host"), p.optString("language"), p.optString("quality"), p.optString("title"))
                    savedAt[k] = p.optLong("at", 0)
                }
            }
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "SourceMemory: unreadable ${f.name}, starting empty", t)
        }
    }

    @Synchronized
    fun last(movie: Movie): Pick? = picks[key(movie)]

    /**
     * For resuming: the fingerprint of exactly this episode / movie (exact = the same file may be matched), else the
     * title's newest one (the previous episode: language, quality and provider only).
     */
    @Synchronized
    fun forResume(movie: Movie, season: Int?, episode: Int?): Pair<Pick, Boolean>? {
        val title = picks[key(movie)]
        // this episode's own fingerprint only when it is the newest for the series: the next episode follows what
        // played last (also after a manual change), not what this episode had months ago
        episodeKey(movie, season, episode)?.let { k ->
            val ep = picks[k]
            if (ep != null && (title == null || (savedAt[k] ?: 0) >= (savedAt[key(movie)] ?: 0))) return ep to true
        }
        return title?.let { it to !movie.isTv }
    }

    /**
     * What is remembered about a source: its values as the LIST showed them. A resolved source reports its final host / quality
     * (e.g. "Latencywriter-uplink" for what the list called "voe.sx"), which would never match the next episode's list.
     */
    fun pickOf(source: StreamSource): Pick = (source.listed ?: source).let {
        Pick(source.providerId, it.host, audioLabel(it), it.quality, it.title.takeUnless { t -> t.contains("://") }.orEmpty().take(200))
    }

    /** Called when a source actually started playing. */
    @Synchronized
    fun remember(movie: Movie, source: StreamSource, season: Int? = null, episode: Int? = null) {
        if (source.providerId.isBlank()) return
        val pick = pickOf(source)
        val now = System.currentTimeMillis()
        for (k in listOfNotNull(episodeKey(movie, season, episode), key(movie))) {
            picks.remove(k) // re-insert as the newest
            picks[k] = pick
            savedAt[k] = now
        }
        while (picks.size > MAX_TITLES) picks.keys.first().let { picks.remove(it); savedAt.remove(it) }
        val json = JSONObject().also { o ->
            picks.forEach { (key, p) ->
                o.put(key, JSONObject().put("provider", p.providerId).put("host", p.host).put("language", p.language).put("quality", p.quality).put("title", p.title).put("at", savedAt[key] ?: 0))
            }
        }.toString()
        val f = file ?: return
        io.execute {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "SourceMemory: write failed", t)
            }
        }
    }

    /**
     * The source to start automatically: same provider as last time, preferring the same host, language and
     * quality. Null when that provider returned nothing this time (the list is shown instead). Visible for testing.
     */
    fun choose(pick: Pick?, streams: List<StreamSource>): StreamSource? {
        if (pick == null) return null
        return streams.filter { it.providerId == pick.providerId }
            .maxByOrNull { s ->
                (if (s.host.equals(pick.host, ignoreCase = true)) 4 else 0) +
                    (if (s.language == pick.language) 2 else 0) +
                    (if (s.quality == pick.quality) 1 else 0)
            }
    }
}

/** How a remembered source was found again: a = the same source, b-d = a similar one (see [chooseResume]). */
enum class ResumeMatch { SAME, SAME_PROVIDER, SAME_LANGUAGE_QUALITY, SAME_LANGUAGE }

private fun sameLabel(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

/**
 * The source to resume with ("Kontynuuj oglądanie", next episode), in this order:
 * a) the same provider and the same title / file name (only when [exact]: the same episode or movie),
 * b) the same provider, language label and quality, c) any provider with that language label and quality,
 * d) that language label, the nearest quality. Null = the old choice ([chooseForAutoplay]) decides; a Polish pick
 * never ends up on a non-Polish source there either (see [resumeOrDefault]). Sources from the remembered category
 * (Cineo / TorBox / TB7) are preferred on every level.
 */
fun chooseResume(pick: SourceMemory.Pick?, streams: List<StreamSource>, exact: Boolean): Pair<StreamSource, ResumeMatch>? {
    if (pick == null || streams.isEmpty()) return null
    val tab = tabOfProvider(pick.providerId)
    val ordered = streams.sortedBy { if (sourceTab(it) == tab) 0 else 1 } // stable: the list order inside each group
    fun lab(s: StreamSource) = audioLabel(s.listed ?: s)
    fun q(s: StreamSource) = (s.listed ?: s).quality
    if (exact && pick.title.isNotBlank()) ordered.firstOrNull { it.providerId == pick.providerId && sameLabel((it.listed ?: it).title, pick.title) }
        ?.let { return it to ResumeMatch.SAME }
    if (pick.language.isBlank()) return null
    ordered.firstOrNull { it.providerId == pick.providerId && sameLabel(lab(it), pick.language) && sameLabel(q(it), pick.quality) }
        ?.let { return it to ResumeMatch.SAME_PROVIDER }
    ordered.firstOrNull { sameLabel(lab(it), pick.language) && sameLabel(q(it), pick.quality) }
        ?.let { return it to ResumeMatch.SAME_LANGUAGE_QUALITY }
    val want = qualityRank(pick.quality)
    ordered.filter { sameLabel(lab(it), pick.language) }
        .minByOrNull { kotlin.math.abs(qualityRank(q(it)) - want) } // ties: the earlier (list order) one
        ?.let { return it to ResumeMatch.SAME_LANGUAGE }
    return null
}

/** [chooseResume], then the old choice; a source in English never replaces one watched in Polish. */
fun resumeOrDefault(pick: SourceMemory.Pick?, streams: List<StreamSource>, exact: Boolean): Pair<StreamSource, ResumeMatch?>? {
    chooseResume(pick, streams, exact)?.let { return it }
    val old = chooseForAutoplay(pick, streams) ?: return null
    if (pick != null && languageRank(pick.language) == 0 && audioRank(old) != 0) return null // the list instead
    return old to null
}

/** The note shown when playback starts: a) "To samo źródło: PL Lektor 1080p", b-d) "Poprzednie źródło niedostępne...". */
fun resumeNotice(match: ResumeMatch?, src: StreamSource): String? {
    val what = listOf(audioLabel(src.listed ?: src), (src.listed ?: src).quality).filter { it.isNotBlank() }.joinToString(" ")
    return when (match) {
        null -> null
        ResumeMatch.SAME -> "To samo źródło: $what"
        else -> "Poprzednie źródło niedostępne, wybrano podobne: $what"
    }
}

/** One-shot note for the player that starts next (set by the sources screen, read once by the player). */
object PlayerNotice {
    @Volatile private var text: String? = null
    fun set(t: String?) { text = t }
    fun take(): String? = text.also { text = null }
}
