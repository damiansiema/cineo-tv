package com.tvplayer.poc

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** IMDb / Rotten Tomatoes / Metacritic scores from OMDb; every field is null when OMDb does not know it. */
@androidx.compose.runtime.Immutable
data class ExternalRatings(val imdb: String?, val rottenTomatoes: String?, val metacritic: String?) {
    val isEmpty get() = imdb == null && rottenTomatoes == null && metacritic == null
}

internal object OmdbParse {
    private fun String?.value() = this?.trim()?.takeIf { it.isNotEmpty() && !it.equals("N/A", ignoreCase = true) }

    /** An OMDb `?i=tt…` response; null when OMDb answered with an error (unknown id, bad key, limit reached). */
    fun ratings(o: JSONObject): ExternalRatings? {
        if (!o.optString("Response").equals("True", ignoreCase = true)) return null
        var rt: String? = null
        var mc: String? = null
        val arr = o.optJSONArray("Ratings")
        for (i in 0 until (arr?.length() ?: 0)) {
            val r = arr!!.optJSONObject(i) ?: continue
            when (r.optString("Source")) {
                "Rotten Tomatoes" -> rt = r.optString("Value").value()
                "Metacritic" -> mc = r.optString("Value").value()?.substringBefore('/')
            }
        }
        return ExternalRatings(
            imdb = o.optString("imdbRating").value(),
            rottenTomatoes = rt,
            metacritic = mc ?: o.optString("Metascore").value(),
        )
    }

    /** Scores kept on disk this long; after that they are asked for again (they change slowly). */
    const val DISK_TTL_MS = 7L * 24 * 60 * 60 * 1000

    /** One disk-cache entry: the scores plus when they were fetched. */
    fun encode(r: ExternalRatings, savedAt: Long): String = JSONObject()
        .put("t", savedAt)
        .apply { r.imdb?.let { put("i", it) }; r.rottenTomatoes?.let { put("r", it) }; r.metacritic?.let { put("m", it) } }
        .toString()

    /** The scores of a disk-cache entry, or null when it is unreadable or older than [DISK_TTL_MS]. */
    fun decode(s: String?, now: Long): ExternalRatings? {
        val o = runCatching { JSONObject(s ?: return null) }.getOrNull() ?: return null
        val t = o.optLong("t", -1)
        if (t < 0 || now - t > DISK_TTL_MS || now < t) return null
        return ExternalRatings(o.optString("i").value(), o.optString("r").value(), o.optString("m").value())
    }
}

/**
 * OMDb (free key from omdbapi.com, `OMDB_KEY` in local.properties). Without a key nothing is requested and the
 * details screen simply shows TMDb's score. Results are kept in memory and on disk for a week (SharedPreferences
 * `cineo_omdb`), so a title opened again shows its scores at once and the free tier (1000 requests a day) lasts.
 */
object Omdb {
    private val cache = ConcurrentHashMap<String, ExternalRatings>()
    private var disk: android.content.SharedPreferences? = null
    private const val DISK_MAX = 2_000

    val enabled get() = BuildConfig.OMDB_KEY.isNotBlank()

    fun init(context: android.content.Context) {
        if (disk != null) return
        val p = context.getSharedPreferences("cineo_omdb", android.content.Context.MODE_PRIVATE).also { disk = it }
        if (p.all.size > DISK_MAX) p.edit().clear().apply() // keep it small; it simply refills
    }

    suspend fun ratings(imdbId: String): ExternalRatings? {
        if (!enabled || !imdbId.startsWith("tt")) return null
        cache[imdbId]?.let { return it }
        return withContext(Dispatchers.IO) {
            OmdbParse.decode(disk?.getString(imdbId, null), System.currentTimeMillis())?.let { cache[imdbId] = it; return@withContext it }
            try {
                val url = "https://www.omdbapi.com/?i=$imdbId&apikey=${BuildConfig.OMDB_KEY}"
                Net.tmdb.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) return@withContext null
                    OmdbParse.ratings(JSONObject(r.body.string()))?.also {
                        cache[imdbId] = it
                        disk?.edit()?.putString(imdbId, OmdbParse.encode(it, System.currentTimeMillis()))?.apply()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "Omdb: $imdbId failed: ${LogMask.describe(t)}")
                null
            }
        }
    }
}

/** How the outside scores are drawn (JVM-tested). */
internal object RatingsLogic {
    /** Rotten Tomatoes counts 60 % and more as "fresh" (tomato), less as "rotten" (green splat). */
    const val RT_FRESH = 60

    fun rtFresh(score: String): Boolean = (score.trim().removeSuffix("%").trim().toIntOrNull() ?: 0) >= RT_FRESH

    /** Metacritic's bands: 0 = bad (0-39), 1 = mixed (40-60), 2 = good (61-100); unreadable counts as mixed. */
    fun metacriticLevel(score: String): Int {
        val n = score.trim().substringBefore('/').toIntOrNull() ?: return 1
        return when {
            n >= 61 -> 2
            n >= 40 -> 1
            else -> 0
        }
    }
}
