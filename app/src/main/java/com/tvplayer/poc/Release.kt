package com.tvplayer.poc

import java.time.LocalDate

/** Release dates and "not out yet" logic; pure (no Android) so it is covered by JVM unit tests. */
internal object Release {
    private val MONTHS = listOf("sty", "lut", "mar", "kwi", "maj", "cze", "lip", "sie", "wrz", "paź", "lis", "gru")
    private val PENDING_STATUSES = setOf("in production", "planned", "post production", "rumored", "upcoming")

    fun parse(iso: String?): LocalDate? = runCatching { LocalDate.parse(iso?.trim().orEmpty().take(10)) }.getOrNull()

    /** "2026-12-19" -> "19 grudnia 2026" (the details line); null when not a full date. */
    fun fullDate(iso: String?): String? = parse(iso)?.let { PersonLogic.polishDate(it) }

    /** The first [max] genres joined by a slash ("Dramat/Fantasy"); null without genres. */
    fun genreLabel(genres: List<String>, max: Int): String? =
        genres.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(max).takeIf { it.isNotEmpty() }?.joinToString("/")

    /** "1 sezon", "3 sezony", "12 sezonów", "22 sezony". */
    fun seasonsLabel(n: Int): String = when {
        n == 1 -> "1 sezon"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "$n sezony"
        else -> "$n sezonów"
    }

    /** "2026-12-12" -> "12 gru 2026"; unparsable input is returned unchanged. */
    fun format(iso: String?): String = parse(iso)?.let { "${it.dayOfMonth} ${MONTHS[it.monthValue - 1]} ${it.year}" } ?: iso.orEmpty()

    /**
     * A title that has not come out yet: [date] (release_date / first_air_date) is in the future, or there is no past
     * premiere and TMDb's [status] is Upcoming / Planned / In Production / Post Production.
     */
    fun isUpcoming(date: String?, status: String?, today: LocalDate = LocalDate.now()): Boolean {
        val d = parse(date)
        if (d != null) return d.isAfter(today)
        return status?.trim()?.lowercase() in PENDING_STATUSES
    }

    /** An episode that has not aired: future air_date, or no date at all while the series is still running / announced. */
    fun episodeUpcoming(airDate: String?, seriesOngoing: Boolean, today: LocalDate = LocalDate.now()): Boolean {
        val d = parse(airDate) ?: return seriesOngoing
        return d.isAfter(today)
    }

    fun seriesOngoing(status: String?) = status?.trim()?.lowercase() in setOf("returning series", "in production", "planned", "pilot")
}
