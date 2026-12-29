package com.tvplayer.poc

import java.time.LocalTime

/** Pure player helpers (JVM-tested): accelerated seeking while an arrow is held, and "koniec o 22:47". */
internal object PlayerLogic {
    /**
     * While an arrow is held the jump of each tick grows: 15 s, after 1 s 30 s, after 2.5 s 1 min, after 5 s 2 min,
     * after 8 s 5 min (with [SeekHold.TICK_MS] = 100 ms: from 2.5 min to 50 min of film per second of holding).
     */
    fun seekStepMs(heldMs: Long): Long = when {
        heldMs < 1_000 -> 15_000L
        heldMs < 2_500 -> 30_000L
        heldMs < 5_000 -> 60_000L
        heldMs < 8_000 -> 120_000L
        else -> 300_000L
    }

    /** The target of a held seek, kept inside the video. */
    fun clampTarget(targetMs: Long, durationMs: Long): Long {
        val t = targetMs.coerceAtLeast(0)
        return if (durationMs > 0) t.coerceAtMost(durationMs - 1_000).coerceAtLeast(0) else t
    }

    /** "22:47": when playback would end at normal speed, or null when the duration is not known. */
    fun endsAt(now: LocalTime, positionMs: Long, durationMs: Long): String? {
        if (durationMs <= 0) return null
        val left = (durationMs - positionMs).coerceAtLeast(0) / 1000
        return clock(now.plusSeconds(left))
    }

    fun clock(t: LocalTime): String = "%02d:%02d".format(t.hour, t.minute)
}

/**
 * ◀ / ▶ in the player: a press jumps 10 s at once; while the arrow stays held the player keeps moving a target by
 * itself (10 s, after 2 s 30 s, after 5 s 1 min per tick) and seeks there when it is let go. Time-based, so it does not
 * depend on how the remote reports a hold: key repeats (repeatCount > 0), a stream of separate down/up presses (many IR
 * remotes), or one down ... up with nothing in between.
 */
class SeekHold {
    var direction = 0
        private set
    private var startMs = 0L
    private var lastDownMs = 0L
    private var lastUpMs = Long.MIN_VALUE / 2
    private var down = false

    /** A key down of an arrow. True = a new press: jump now (and start a new hold); false = the same hold goes on. */
    fun keyDown(dir: Int, timeMs: Long, repeatCount: Int): Boolean {
        val sameHold = dir == direction && direction != 0 &&
            (repeatCount > 0 || down || timeMs - lastUpMs <= REPRESS_GAP_MS)
        lastDownMs = timeMs
        down = true
        if (sameHold) return false
        direction = dir
        startMs = timeMs
        return true
    }

    fun keyUp(timeMs: Long) { down = false; lastUpMs = timeMs }

    /** Still held at [nowMs]: the key is down, or presses of a down/up stream are still arriving. */
    fun held(nowMs: Long) = direction != 0 && (down || nowMs - lastDownMs <= STREAM_WINDOW_MS)

    /** The jump of one tick of the hold at [nowMs]. */
    fun stepMs(nowMs: Long) = PlayerLogic.seekStepMs(nowMs - startMs)

    fun end() { direction = 0; down = false }

    companion object {
        /** Up -> down closer than this is the remote repeating a held button, not the user pressing again. */
        const val REPRESS_GAP_MS = 100L
        /** A down/up stream counts as held while its presses keep coming at least this often. */
        const val STREAM_WINDOW_MS = 250L
        /** The hold starts moving the target this long after the first press (a short tap stays a single 10 s jump). */
        const val HOLD_DELAY_MS = 350L
        /** One tick of the hold. */
        const val TICK_MS = 100L
    }
}

/**
 * How the picture fills the screen: [FIT] shows all of it at its real sharpness (black bars on wide films), [FILL]
 * enlarges and crops it (no bars, but upscaled - softer), [STRETCH] distorts it.
 */
enum class AspectMode(val label: String) {
    FIT("Dopasuj"), FILL("Wypełnij"), STRETCH("Rozciągnij");

    fun next(): AspectMode = entries[(ordinal + 1) % entries.size]

    companion object {
        /** Default: the original picture, nothing enlarged. */
        val DEFAULT = FIT
        fun parse(name: String?): AspectMode = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Polish language codes for the track selector. */
internal val POLISH_LANGUAGES = SubLang.PL.codes

/**
 * Track languages from Settings: subtitles switch on by themselves only per [preferredTextLanguages] (English sources, setting on),
 * Polish audio is preferred only per [preferPolishAudio] (multi-language files, setting "Polski"). A manual pick in the audio /
 * subtitles panel is an override and still wins; a file without the preferred track plays as before.
 */
internal fun <B : androidx.media3.common.TrackSelectionParameters.Builder> B.languagePrefs(
    language: String,
    autoSubtitles: Boolean,
    subLang: SubLang,
    audio: AudioPref,
    multiAudio: Boolean = false,
): B {
    setPreferredTextLanguages(*preferredTextLanguages(language, autoSubtitles, subLang))
    if (preferPolishAudio(language, audio, multiAudio)) setPreferredAudioLanguages(*POLISH_LANGUAGES) else setPreferredAudioLanguages()
    return this
}

/** Subtitle size and background from Settings → Napisy (white text; without a background it gets an outline to stay readable). */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun androidx.media3.ui.PlayerView.applySubtitleStyle(size: SubSize, background: SubBackground) {
    val view = subtitleView ?: return
    view.setApplyEmbeddedFontSizes(false)
    view.setFractionalTextSize(size.fraction)
    val bg = android.graphics.Color.argb((background.alpha * 255).toInt(), 0, 0, 0)
    val edge = if (background == SubBackground.NONE) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE
    view.setStyle(androidx.media3.ui.CaptionStyleCompat(android.graphics.Color.WHITE, bg, android.graphics.Color.TRANSPARENT, edge, android.graphics.Color.BLACK, null))
}

/**
 * The MIME type to give Media3 for a stream, or null to let it guess. Media3 guesses from the extension of the URL's
 * PATH only, so an HLS playlist like `/vod-stream?id=1&format=.m3u8` would be read as a progressive file ("format not
 * supported"). Order: the provider's declared [declared] type, then the path's extension, then the query.
 */
object StreamMime {
    const val HLS = "application/x-mpegURL"   // = androidx.media3.common.MimeTypes.APPLICATION_M3U8
    const val DASH = "application/dash+xml"   // = MimeTypes.APPLICATION_MPD

    private val progressiveExt = setOf("mp4", "m4v", "mkv", "webm", "ts", "mov", "avi", "mp3", "aac")
    private val hlsMark = Regex("""\.m3u8($|[?&#/;])""")
    private val dashMark = Regex("""\.mpd($|[?&#/;])""")

    fun forDeclared(declared: String): String? = when (declared.trim().lowercase()) {
        "hls", "m3u8", "application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl" -> HLS
        "dash", "mpd", "application/dash+xml" -> DASH
        else -> null
    }

    fun of(url: String, declared: String = ""): String? {
        forDeclared(declared)?.let { return it }
        // an explicit "progressive" / video MIME from the provider: no override, Media3 handles plain files itself
        if (declared.isNotBlank() && (declared.equals("progressive", true) || declared.startsWith("video/", true))) return null
        val u = url.trim()
        val noFragment = u.substringBefore('#')
        val path = noFragment.substringBefore('?').lowercase()
        val query = noFragment.substringAfter('?', "").lowercase()
        val ext = path.substringAfterLast('/').substringAfterLast('.', "")
        when {
            ext == "m3u8" -> return HLS
            ext == "mpd" -> return DASH
            ext in progressiveExt -> return null
        }
        return when {
            hlsMark.containsMatchIn(query) -> HLS
            dashMark.containsMatchIn(query) -> DASH
            else -> null
        }
    }
}
