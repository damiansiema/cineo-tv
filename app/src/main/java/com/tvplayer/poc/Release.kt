package com.tvplayer.poc

import java.time.LocalDate

/** Release dates and "not out yet" logic; pure (no Android) so it is covered by JVM unit tests. */
internal object Release {
    private val MONTHS = listOf("sty", "lut", "mar", "kwi", "maj", "cze", "lip", "sie", "wrz", "paź", "lis", "gru")
    private val PENDING_STATUSES = setOf("in production", "planned", "post production", "rumored", "upcoming")

    fun parse(iso: String?): LocalDate? = runCatching { LocalDate.parse(iso?.trim().orEmpty().take(10)) }.getOrNull()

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
