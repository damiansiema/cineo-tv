package com.tvplayer.poc

/** A genre row of the home screen ([id] is the TMDb movie genre id). */
data class HomeGenre(val key: String, val label: String, val id: Int)

/** Genre rows on the home screen: which exist, which are on by default, and the TMDb query behind each. Pure. */
internal object HomeGenres {
    val ALL = listOf(
        HomeGenre("comedy", "Komedie", 35),
        HomeGenre("horror", "Horrory", 27),
        HomeGenre("animation", "Animacje", 16),
        HomeGenre("action", "Akcja", 28),
        HomeGenre("documentary", "Dokumentalne", 99),
        HomeGenre("drama", "Dramaty", 18),
        HomeGenre("scifi", "Sci-Fi", 878),
        HomeGenre("thriller", "Thrillery", 53),
        HomeGenre("crime", "Kryminały", 80),
        HomeGenre("fantasy", "Fantasy", 14),
        HomeGenre("adventure", "Przygodowe", 12),
        HomeGenre("romance", "Romanse", 10749),
        HomeGenre("family", "Familijne", 10751),
        HomeGenre("mystery", "Tajemnica", 9648),
        HomeGenre("war", "Wojenne", 10752),
        HomeGenre("history", "Historyczne", 36),
        HomeGenre("music", "Muzyczne", 10402),
        HomeGenre("western", "Westerny", 37),
    )

    val DEFAULT = listOf("comedy", "horror", "animation", "action", "documentary")

    /** Popular, reasonably known films of the genre (vote count keeps out obscure titles with 3 votes). */
    fun endpoint(g: HomeGenre) = "discover/movie?language=pl-PL&sort_by=popularity.desc&with_genres=${g.id}&vote_count.gte=100"

    /** The chosen genres in the order of [ALL]; unknown keys (an older / newer app version) are ignored. */
    fun selected(keys: Collection<String>): List<HomeGenre> = ALL.filter { it.key in keys }

    /** Stored form: "comedy,horror"; null (never chosen) = [DEFAULT]; "" = the user switched all off. */
    fun parse(stored: String?): List<String> =
        if (stored == null) DEFAULT else stored.split(',').map { it.trim() }.filter { k -> ALL.any { it.key == k } }.distinct()

    fun serialize(keys: Collection<String>) = selected(keys).joinToString(",") { it.key }

    fun toggle(keys: List<String>, key: String): List<String> = if (key in keys) keys - key else keys + key
}

/** Recent searches: newest first, case-insensitive duplicates collapsed, at most [MAX]. Pure. */
internal object RecentSearches {
    const val MAX = 8

    fun add(list: List<String>, query: String): List<String> {
        val q = query.trim().replace(Regex("\\s+"), " ")
        if (q.length < 2) return list
        return (listOf(q) + list.filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
    }

    /**
     * Suggestions while typing: recent searches containing what is typed (those starting with it first), then titles
     * of the current results, without repeating the query itself; case-insensitive duplicates collapsed.
     */
    fun suggestions(recent: List<String>, titles: List<String>, query: String, limit: Int = 5): List<String> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        fun matches(s: String) = s.isNotBlank() && !s.equals(q, ignoreCase = true)
        val fromRecent = recent.filter { matches(it) && it.contains(q, ignoreCase = true) }.sortedBy { !it.startsWith(q, ignoreCase = true) }
        val fromTitles = titles.filter(::matches)
        val out = LinkedHashMap<String, String>()
        (fromRecent + fromTitles).forEach { out.putIfAbsent(it.lowercase(), it) }
        return out.values.take(limit)
    }

    fun serialize(list: List<String>): String = org.json.JSONArray(list).toString()

    fun parse(stored: String?): List<String> = runCatching {
        val a = org.json.JSONArray(stored ?: return emptyList())
        (0 until a.length()).map { a.getString(it) }.filter { it.isNotBlank() }.take(MAX)
    }.getOrDefault(emptyList())
}
