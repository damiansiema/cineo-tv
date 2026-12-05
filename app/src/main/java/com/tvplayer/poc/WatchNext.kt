package com.tvplayer.poc

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram

/**
 * Mirrors "Kontynuuj oglądanie" into the Android TV home screen's "Play Next" / Watch Next row, so a movie or
 * series can be resumed straight from the launcher. Each card opens `cineo://watch/<movie|tv>/<tmdbId>`.
 * Launchers without Watch Next support (or boxes without the TV provider) simply ignore it.
 *
 * RestrictedApi: tvprovider's program builders are marked library-internal, so Android Lint flags every setter
 * (shown red in the IDE) although they compile and are the documented way to build Watch Next programs.
 */
@SuppressLint("RestrictedApi")
object WatchNext {
    private const val PREFIX = "cineo:"
    private const val MAX_ITEMS = 10

    fun deepLink(mediaType: String, tmdbId: Int): Uri = Uri.parse("cineo://watch/$mediaType/$tmdbId")

    /** (mediaType, tmdbId) of a deep link from the launcher, or null when it is not ours. */
    fun parse(uri: Uri?): Pair<String, Int>? {
        if (uri == null || uri.scheme != "cineo" || uri.host != "watch") return null
        val seg = uri.pathSegments
        val type = seg.getOrNull(0)?.takeIf { it == "movie" || it == "tv" } ?: return null
        val id = seg.getOrNull(1)?.toIntOrNull() ?: return null
        return type to id
    }

    /** Makes the launcher row match [entries]. Blocking (content provider calls): run it off the main thread. */
    fun sync(context: Context, entries: List<WatchEntry>) {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return
        try {
            val resolver = context.contentResolver
            val existing = HashMap<String, WatchNextProgram>()
            resolver.query(TvContractCompat.WatchNextPrograms.CONTENT_URI, WatchNextProgram.PROJECTION, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val p = WatchNextProgram.fromCursor(c)
                    val key = p.internalProviderId ?: continue
                    if (key.startsWith(PREFIX)) existing[key] = p
                }
            }
            val wanted = entries.filterNot { it.finished }.take(MAX_ITEMS).associateBy { "$PREFIX${it.mediaType}:${it.tmdbId}" }
            // gone from the app's list: remove from the launcher too
            existing.filterKeys { it !in wanted }.values.forEach { resolver.delete(TvContractCompat.buildWatchNextProgramUri(it.id), null, null) }
            for ((key, e) in wanted) {
                val old = existing[key]
                // the user removed it from the launcher row: respect that until the title is played again
                if (old != null && !old.isBrowsable && old.lastEngagementTimeUtcMillis >= e.updatedAt) continue
                val program = build(key, e)
                // plain ContentResolver calls: work with every tvprovider version
                if (old != null && !old.isBrowsable) resolver.delete(TvContractCompat.buildWatchNextProgramUri(old.id), null, null)
                if (old == null || !old.isBrowsable) {
                    resolver.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, program.toContentValues())
                } else {
                    resolver.update(TvContractCompat.buildWatchNextProgramUri(old.id), program.toContentValues(), null, null)
                }
            }
            Log.d(PythonBridge.TAG, "WatchNext: ${wanted.size} items on the launcher")
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "WatchNext: sync failed (launcher without Watch Next?)", t)
        }
    }

    private fun build(key: String, e: WatchEntry): WatchNextProgram {
        val image = e.backdropPath?.let { "https://image.tmdb.org/t/p/w780$it" } ?: e.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
        val b = WatchNextProgram.Builder()
            .setWatchNextType(
                if (e.upNext) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
            )
            .setLastEngagementTimeUtcMillis(e.updatedAt)
            .setInternalProviderId(key)
            .setIntentUri(deepLink(e.mediaType, e.tmdbId))
            .setTitle(e.title)
            .setPosterArtAspectRatio(
                if (e.backdropPath != null) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9
                else TvContractCompat.PreviewPrograms.ASPECT_RATIO_MOVIE_POSTER,
            )
        image?.let { b.setPosterArtUri(Uri.parse(it)) }
        if (e.isTv) {
            b.setType(TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE)
            e.season?.let { b.setSeasonNumber(it) }
            e.episode?.let { b.setEpisodeNumber(it) }
        } else {
            b.setType(TvContractCompat.PreviewPrograms.TYPE_MOVIE)
        }
        if (!e.upNext && e.durationMs > 0) {
            b.setDurationMillis(e.durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            b.setLastPlaybackPositionMillis(e.positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
        return b.build()
    }
}
