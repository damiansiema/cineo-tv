package com.tvplayer.poc

import org.json.JSONArray
import org.json.JSONObject

/** A cast member on the details screen. */
@androidx.compose.runtime.Immutable
data class CastMember(val id: Int, val name: String, val character: String, val profilePath: String?) {
    val profileUrl get() = profilePath?.let { "https://image.tmdb.org/t/p/w185$it" }
}

/**
 * Pure TMDb JSON -> app model logic, kept free of networking and Android so it runs in plain JVM unit tests
 * (app/src/test). [Tmdb] fetches the JSON and calls into this.
 */
internal object TmdbParse {
    fun String?.clean() = this?.takeIf { it.isNotEmpty() && it != "null" }

    /** Movies / series of a TMDb result array. [defaultType] is used when a result has no `media_type`. */
    fun items(results: JSONArray, defaultType: String?): List<Movie> {
        val out = ArrayList<Movie>(results.length())
        for (i in 0 until results.length()) {
            val o = results.optJSONObject(i) ?: continue
            val type = o.optString("media_type").clean() ?: defaultType ?: continue
            if (type != "movie" && type != "tv") continue // people etc.
            val tv = type == "tv"
            out += Movie(
                id = o.optInt("id"),
                title = o.optString(if (tv) "name" else "title"),
                overview = o.optString("overview"),
                posterPath = o.optString("poster_path").clean(),
                backdropPath = o.optString("backdrop_path").clean(),
                rating = o.optDouble("vote_average", 0.0),
                year = o.optString(if (tv) "first_air_date" else "release_date").take(4),
                originalTitle = o.optString(if (tv) "original_name" else "original_title"),
                originalLanguage = o.optString("original_language"),
                mediaType = type,
                releaseDate = o.optString(if (tv) "first_air_date" else "release_date").clean().orEmpty(),
            )
        }
        return out.filter { it.id > 0 }
    }

    /**
     * The episode after S[season]E[episode] that has already aired, from a `tv/{id}` response, or null when the user
     * is up to date. Specials (season 0) and empty seasons are skipped; `last_episode_to_air` cuts off announced
     * episodes (when it is missing every listed episode counts as aired).
     */
    fun nextEpisode(tv: JSONObject, season: Int, episode: Int): Pair<Int, Int>? {
        val arr = tv.optJSONArray("seasons") ?: return null
        val counts = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { it.optInt("season_number") to it.optInt("episode_count") }
            .filter { it.first > 0 && it.second > 0 }
            .sortedBy { it.first }
        val inSeason = counts.firstOrNull { it.first == season }?.second ?: 0
        val next = if (episode < inSeason) season to episode + 1
        else counts.firstOrNull { it.first > season }?.let { it.first to 1 } ?: return null
        val last = tv.optJSONObject("last_episode_to_air") ?: return next
        val lastAired = last.optInt("season_number") to last.optInt("episode_number")
        val aired = next.first < lastAired.first || (next.first == lastAired.first && next.second <= lastAired.second)
        return if (aired) next else null
    }

    /**
     * The part released right after [movieId] in a `collection/{id}` response's `parts`, or null when [movieId] is
     * the last released one (or not in the collection). Parts without a date are ignored; [today] is ISO yyyy-MM-dd.
     */
    fun sequel(movieId: Int, parts: JSONArray, today: String): Movie? {
        val dates = HashMap<Int, String>()
        for (i in 0 until parts.length()) parts.optJSONObject(i)?.let { dates[it.optInt("id")] = it.optString("release_date").clean().orEmpty() }
        val ordered = items(parts, "movie")
            .filter { dates[it.id].orEmpty().isNotBlank() }
            .sortedBy { dates[it.id] } // ISO dates sort correctly as text
        val i = ordered.indexOfFirst { it.id == movieId }
        if (i < 0) return null
        return ordered.getOrNull(i + 1)?.takeIf { dates[it.id]!! <= today }
    }

    /** Up to [limit] cast members in billing order, from a `credits` object. */
    fun cast(credits: JSONObject?, limit: Int = 20): List<CastMember> {
        val arr = credits?.optJSONArray("cast") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .sortedBy { it.optInt("order", Int.MAX_VALUE) }
            .map { CastMember(it.optInt("id"), it.optString("name"), it.optString("character"), it.optString("profile_path").clean()) }
            .filter { it.id > 0 && it.name.isNotBlank() }
            .distinctBy { it.id }
            .take(limit)
    }

    /**
     * YouTube key of the best trailer in a `videos` object: official trailers first, then any trailer, then a
     * teaser; Polish before English when both exist (the caller asks for pl + en). Null when there is none.
     */
    /**
     * The title's logo from `{type}/{id}/images`: Polish first, then English, then one without text language; the best
     * voted within a language. SVG logos are skipped (no SVG decoder in the app). Null when there is none.
     */
    fun logoPath(images: JSONObject?): String? {
        val arr = images?.optJSONArray("logos") ?: return null
        fun langRank(o: JSONObject) = when (if (o.isNull("iso_639_1")) "" else o.optString("iso_639_1")) {
            "pl" -> 0
            "en" -> 1
            "" -> 2
            else -> 3
        }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { val f = it.optString("file_path"); f.isNotBlank() && !f.endsWith(".svg", ignoreCase = true) }
            .filter { langRank(it) < 3 }
            .sortedWith(compareBy<JSONObject> { langRank(it) }.thenByDescending { it.optDouble("vote_average", 0.0) })
            .firstOrNull()?.optString("file_path")
    }

    fun trailerKey(videos: JSONObject?): String? {
        val arr = videos?.optJSONArray("results") ?: return null
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .filter { it.optString("site") == "YouTube" && it.optString("key").isNotBlank() }
            .filter { it.optString("type") == "Trailer" || it.optString("type") == "Teaser" }
            .sortedWith(
                compareBy<JSONObject>(
                    { if (it.optString("type") == "Trailer") 0 else 1 },
                    { if (it.optBoolean("official")) 0 else 1 },
                    { if (it.optString("iso_639_1") == "pl") 0 else 1 },
                ).thenByDescending { it.optString("published_at") },
            )
            .firstOrNull()?.optString("key")
    }

    /**
     * A person's movies and series from `combined_credits`: roles (cast) and, for directors / writers, their crew work.
     * Each title once (several roles / jobs = one entry), talk shows and news (appearances as themselves) left out,
     * most popular first; titles without a poster go to the end.
     */
    fun personCredits(combined: JSONObject): List<Movie> {
        val all = JSONArray()
        val pop = HashMap<String, Double>()
        fun take(arr: JSONArray?, accept: (JSONObject) -> Boolean) {
            if (arr == null) return
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (!accept(o)) continue
                val genres = o.optJSONArray("genre_ids")
                if (genres != null && (0 until genres.length()).any { genres.optInt(it) in TALK_AND_NEWS }) continue
                if (isSelf(o.optString("character"))) continue // appearances as themselves (galas, documentaries)
                val k = "${o.optString("media_type")}:${o.optInt("id")}"
                pop[k] = maxOf(pop[k] ?: 0.0, o.optDouble("popularity", 0.0))
                all.put(o)
            }
        }
        take(combined.optJSONArray("cast")) { true }
        take(combined.optJSONArray("crew")) { it.optString("department") in CREW_DEPARTMENTS }
        return items(all, null)
            .distinctBy { it.mediaType to it.id }
            .sortedWith(compareBy<Movie> { it.posterPath == null }.thenByDescending { pop["${it.mediaType}:${it.id}"] ?: 0.0 })
    }

    /** Talk, news and reality / game shows: guest appearances, not roles. */
    private val TALK_AND_NEWS = setOf(10767, 10763, 10764)
    /**
     * Services that stream the title in their subscription ("flatrate") in [region], from the appended
     * `watch/providers`, in TMDb's display order, each once. Rent / buy are left out; nothing for the region = empty.
     */
    fun streaming(o: JSONObject, region: String = "PL", max: Int = 6): List<WatchProvider> {
        val arr = o.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject(region)?.optJSONArray("flatrate")
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .sortedBy { it.optInt("display_priority", Int.MAX_VALUE) }
            .mapNotNull { p ->
                val logo = p.optString("logo_path").clean() ?: return@mapNotNull null
                WatchProvider(p.optInt("provider_id"), p.optString("provider_name"), logo)
            }
            .distinctBy { it.id }
            .take(max)
    }

    /** Genre names of a `movie/{id}` / `tv/{id}` answer (in its language, TMDb order). */
    fun genres(o: JSONObject): List<String> {
        val arr = o.optJSONArray("genres") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.clean()?.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * The premiere shown on the details line: a movie's Polish cinema release (release_dates, PL, theatrical, else limited),
     * else TMDb's release_date; a series' first_air_date. "" when unknown.
     */
    fun premiere(o: JSONObject, tv: Boolean): String {
        if (tv) return o.optString("first_air_date").clean().orEmpty()
        val countries = o.optJSONObject("release_dates")?.optJSONArray("results")
        val pl = (0 until (countries?.length() ?: 0)).mapNotNull { countries?.optJSONObject(it) }.firstOrNull { it.optString("iso_3166_1") == "PL" }
        val dates = pl?.optJSONArray("release_dates")
        if (dates != null) {
            val list = (0 until dates.length()).mapNotNull { dates.optJSONObject(it) }
            for (type in listOf(3, 2)) { // 3 = theatrical, 2 = limited theatrical
                list.filter { it.optInt("type") == type }.mapNotNull { it.optString("release_date").clean()?.take(10) }.minOrNull()?.let { return it }
            }
        }
        return o.optString("release_date").clean().orEmpty()
    }

    /** "Self", "Herself - Guest", "Himself (archive footage)"… ("Sam" is a name, so no Polish forms). */
    private val SELF = Regex("""^\s*(self|himself|herself|themselves)\b""", RegexOption.IGNORE_CASE)
    internal fun isSelf(character: String) = SELF.containsMatchIn(character)
    private val CREW_DEPARTMENTS = setOf("Directing", "Writing", "Creator")

    /**
     * TMDb's Polish biographies sometimes have the person's name with every word doubled
     * ("Macaulay Macaulay Culkin Culkin (ur. ...") or the whole name twice ("Jan Kowalski Jan Kowalski"):
     * a data error on TMDb's side. Only the exact name is fixed; other repeated words stay.
     */
    internal fun dedupeName(bio: String, name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty() || bio.isEmpty()) return bio
        val q = words.map { Regex.escape(it) }
        val perWord = q.joinToString("\\s+") { "$it\\s+$it" }
        val whole = q.joinToString("\\s+")
        val rx = Regex("(?<![\\p{L}\\p{N}])(?:$perWord|$whole\\s+$whole)(?![\\p{L}\\p{N}])")
        return rx.replace(bio, Regex.escapeReplacement(words.joinToString(" ")))
    }

    /**
     * `person/{id}?language=pl-PL&append_to_response=combined_credits,translations`: the Polish biography, else the
     * English one from the translations, else none.
     */
    fun person(o: JSONObject): PersonDetails {
        var bio = o.optString("biography").clean().orEmpty().trim()
        if (bio.isEmpty()) {
            val tr = o.optJSONObject("translations")?.optJSONArray("translations")
            val english = (0 until (tr?.length() ?: 0)).mapNotNull { tr?.optJSONObject(it) }
                .filter { it.optString("iso_639_1") == "en" }
                .sortedBy { if (it.optString("iso_3166_1") == "US") 0 else 1 } // en-US first
                .mapNotNull { it.optJSONObject("data")?.optString("biography").clean()?.trim()?.takeIf { b -> b.isNotEmpty() } }
            bio = english.firstOrNull().orEmpty()
        }
        bio = dedupeName(bio, o.optString("name"))
        return PersonDetails(
            id = o.optInt("id"),
            name = o.optString("name"),
            gender = o.optInt("gender"),
            birthday = o.optString("birthday").clean().orEmpty(),
            deathday = o.optString("deathday").clean().orEmpty(),
            placeOfBirth = o.optString("place_of_birth").clean().orEmpty(),
            biography = bio,
            profilePath = o.optString("profile_path").clean(),
            credits = o.optJSONObject("combined_credits")?.let { personCredits(it) }.orEmpty(),
        )
    }

    /** A catalog item as saved in "Moja lista" (seasons are not stored). */
    fun movieToJson(m: Movie): JSONObject = JSONObject()
        .put("id", m.id).put("mediaType", m.mediaType).put("title", m.title).put("originalTitle", m.originalTitle)
        .put("overview", m.overview).put("year", m.year).put("rating", m.rating)
        .put("posterPath", m.posterPath ?: JSONObject.NULL).put("backdropPath", m.backdropPath ?: JSONObject.NULL)

    fun movieFromJson(o: JSONObject) = Movie(
        id = o.getInt("id"),
        title = o.optString("title"),
        overview = o.optString("overview"),
        posterPath = if (o.isNull("posterPath")) null else o.optString("posterPath"),
        backdropPath = if (o.isNull("backdropPath")) null else o.optString("backdropPath"),
        rating = o.optDouble("rating", 0.0),
        year = o.optString("year"),
        originalTitle = o.optString("originalTitle"),
        mediaType = o.optString("mediaType", "movie"),
    )

    /**
     * The pause screen of the player: for an episode (a `tv/{id}/season/{s}/episode/{e}` response with credits) its
     * name, overview and cast (regulars first, then guest stars); for a movie (`movie/{id}` with credits) the overview and cast.
     */
    fun pauseInfo(o: JSONObject, isEpisode: Boolean, castLimit: Int = 6): PauseInfo {
        val names = LinkedHashSet<String>()
        fun addCast(arr: JSONArray?) {
            if (arr == null) return
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
                .sortedBy { it.optInt("order", Int.MAX_VALUE) }
                .forEach { p -> p.optString("name").clean()?.let { names += it } }
        }
        val credits = o.optJSONObject("credits")
        addCast(credits?.optJSONArray("cast") ?: o.optJSONArray("cast"))
        if (isEpisode) addCast(credits?.optJSONArray("guest_stars") ?: o.optJSONArray("guest_stars"))
        return PauseInfo(
            episodeName = if (isEpisode) o.optString("name").clean().orEmpty() else "",
            overview = o.optString("overview").trim(),
            cast = names.take(castLimit),
        )
    }
}

/**
 * Episode title (Polish and English) and air date, passed to providers so they can check that "S04E09" on their side
 * is really the same episode (other sites number double-length episodes differently). Empty fields = unknown.
 */
@androidx.compose.runtime.Immutable
data class EpisodeInfo(val titlePl: String = "", val titleEn: String = "", val airDate: String = "") {
    val isEmpty get() = titlePl.isEmpty() && titleEn.isEmpty() && airDate.isEmpty()
}

object EpisodeInfoParse {
    private val AIR_DATE = Regex("""\d{4}-\d{2}-\d{2}""")
    /** TMDb's stand-in names for untranslated episodes ("Odcinek 9", "Episode 9") are no titles. */
    private val GENERIC = Regex("""(?i)^\s*(odcinek|episode|epizod)\s*\d+\s*$""")

    private fun title(s: String?): String =
        s?.trim()?.takeIf { it.isNotEmpty() && it != "null" && !GENERIC.matches(it) }.orEmpty()

    /** A `tv/{id}/season/{s}/episode/{e}?language=pl-PL&append_to_response=translations` response. */
    fun parse(o: JSONObject): EpisodeInfo {
        val tr = o.optJSONObject("translations")?.optJSONArray("translations")
        var en = ""
        if (tr != null) {
            val list = (0 until tr.length()).mapNotNull { tr.optJSONObject(it) }.filter { it.optString("iso_639_1") == "en" }
            val pick = list.firstOrNull { it.optString("iso_3166_1") == "US" } ?: list.firstOrNull()
            en = title(pick?.optJSONObject("data")?.optString("name"))
        }
        val air = o.optString("air_date").takeIf { AIR_DATE.matches(it) }.orEmpty()
        return EpisodeInfo(titlePl = title(o.optString("name")), titleEn = en, airDate = air)
    }
}

/** What the player shows after a few seconds of pause. */
@androidx.compose.runtime.Immutable
data class PauseInfo(val episodeName: String, val overview: String, val cast: List<String>)
