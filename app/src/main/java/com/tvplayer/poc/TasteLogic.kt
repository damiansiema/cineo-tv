package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject

/** The user's own opinion of a title: thumbs up (+1) or thumbs down (-1). */
data class Rating(val movie: Movie, val value: Int, val updatedAt: Long) {
    val key get() = TasteLogic.key(movie)
    val liked get() = value > 0
    val disliked get() = value < 0

    fun toJson() = JSONObject().apply {
        put("movie", TmdbParse.movieToJson(movie)); put("value", value); put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Rating(
            TmdbParse.movieFromJson(o.getJSONObject("movie")),
            o.optInt("value").coerceIn(-1, 1),
            o.optLong("updatedAt"),
        )
    }
}

/**
 * Pure logic behind ratings and "Polecane dla Ciebie" (no Android, covered by JVM tests). [Taste] keeps the
 * state and the file.
 */
internal object TasteLogic {
    /** How many of the most recent liked / disliked titles feed the recommendations. */
    const val SEED_LIKED = 4
    const val SEED_DISLIKED = 3
    const val FOR_YOU_SIZE = 40

    fun key(m: Movie) = "${m.mediaType}:${m.id}"

    /** Sets the thumbs value (-1/0/+1); 0 removes the entry. Newest first. */
    fun rate(all: List<Rating>, movie: Movie, value: Int, now: Long): List<Rating> {
        val rest = all.filterNot { it.key == key(movie) }
        val v = value.coerceIn(-1, 1)
        return if (v == 0) rest else listOf(Rating(slim(movie), v, now)) + rest
    }

    /** What is stored: no per-session details (seasons are reloaded on the details screen). */
    private fun slim(m: Movie) = m.copy(seasons = emptyList())

    fun liked(all: List<Rating>) = all.filter { it.liked }.sortedByDescending { it.updatedAt }.map { it.movie }
    fun disliked(all: List<Rating>) = all.filter { it.disliked }.sortedByDescending { it.updatedAt }.map { it.movie }

    /**
     * "Polecane dla Ciebie": the recommendations of the liked titles taken in turns (so one title does not fill the
     * row), without duplicates, without anything in [exclude] (already rated / watched) and without titles that are
     * also recommended for a disliked one ("łapka w dół ukrywa podobne").
     */
    fun forYou(likedRecs: List<List<Movie>>, dislikedRecs: List<List<Movie>>, exclude: Set<String>, limit: Int = FOR_YOU_SIZE): List<Movie> {
        val banned = HashSet(exclude)
        dislikedRecs.forEach { list -> list.forEach { banned += key(it) } }
        val out = ArrayList<Movie>()
        val seen = HashSet<String>()
        val longest = likedRecs.maxOfOrNull { it.size } ?: 0
        for (i in 0 until longest) {
            for (list in likedRecs) {
                val m = list.getOrNull(i) ?: continue
                val k = key(m)
                if (k in banned || !seen.add(k)) continue
                out += m
                if (out.size >= limit) return out
            }
        }
        return out
    }

    fun toJson(all: List<Rating>, lastFinished: Movie?): String = JSONObject().apply {
        put("ratings", JSONArray().also { a -> all.forEach { a.put(it.toJson()) } })
        put("lastFinished", lastFinished?.let { TmdbParse.movieToJson(it) } ?: JSONObject.NULL)
    }.toString()

    data class Stored(val ratings: List<Rating>, val lastFinished: Movie?)

    fun fromJson(text: String): Stored {
        val o = JSONObject(text)
        val arr = o.optJSONArray("ratings") ?: JSONArray()
        val ratings = (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { runCatching { Rating.fromJson(it) }.getOrNull() } }
            .filter { it.value != 0 } // older files: entries that only had a note (notes are gone)
        val last = o.optJSONObject("lastFinished")?.let { runCatching { TmdbParse.movieFromJson(it) }.getOrNull() }
        return Stored(ratings, last)
    }
}
