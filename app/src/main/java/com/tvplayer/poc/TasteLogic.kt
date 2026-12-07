package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject

/** The user's own opinion of a title: thumbs up (+1), thumbs down (-1) or none (0), plus a short note. */
data class Rating(val movie: Movie, val value: Int, val note: String, val updatedAt: Long) {
    val key get() = TasteLogic.key(movie)
    val liked get() = value > 0
    val disliked get() = value < 0

    fun toJson() = JSONObject().apply {
        put("movie", TmdbParse.movieToJson(movie)); put("value", value); put("note", note); put("updatedAt", updatedAt)
    }

    companion object {
        fun fromJson(o: JSONObject) = Rating(
            TmdbParse.movieFromJson(o.getJSONObject("movie")),
            o.optInt("value").coerceIn(-1, 1),
            o.optString("note"),
            o.optLong("updatedAt"),
        )
    }
}

/**
 * Pure logic behind ratings, notes and "Polecane dla Ciebie" (no Android, covered by JVM tests). [Taste] keeps the
 * state and the file.
 */
internal object TasteLogic {
    const val MAX_NOTE = 200
    /** How many of the most recent liked / disliked titles feed the recommendations. */
    const val SEED_LIKED = 4
    const val SEED_DISLIKED = 3
    const val FOR_YOU_SIZE = 40

    fun key(m: Movie) = "${m.mediaType}:${m.id}"

    /** Sets the thumbs value (-1/0/+1); an entry with neither a rating nor a note is dropped. Newest first. */
    fun rate(all: List<Rating>, movie: Movie, value: Int, now: Long): List<Rating> {
        val old = all.firstOrNull { it.key == key(movie) }
        return upsert(all, Rating(slim(movie), value.coerceIn(-1, 1), old?.note.orEmpty(), now))
    }

    /** Sets the note (trimmed, at most [MAX_NOTE] characters); keeps the rating. */
    fun note(all: List<Rating>, movie: Movie, note: String, now: Long): List<Rating> {
        val old = all.firstOrNull { it.key == key(movie) }
        return upsert(all, Rating(slim(movie), old?.value ?: 0, note.trim().take(MAX_NOTE), now))
    }

    private fun upsert(all: List<Rating>, r: Rating): List<Rating> {
        val rest = all.filterNot { it.key == r.key }
        return if (r.value == 0 && r.note.isBlank()) rest else listOf(r) + rest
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
        val last = o.optJSONObject("lastFinished")?.let { runCatching { TmdbParse.movieFromJson(it) }.getOrNull() }
        return Stored(ratings, last)
    }
}
