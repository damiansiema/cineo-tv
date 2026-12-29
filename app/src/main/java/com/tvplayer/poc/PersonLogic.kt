package com.tvplayer.poc

import java.time.LocalDate
import java.time.Period

/** A person's page (actor, director): `person/{id}` with combined credits and translations, see [TmdbParse.person]. */
data class PersonDetails(
    val id: Int,
    val name: String,
    /** TMDb: 1 = female, 2 = male, 0 / 3 = unknown / non-binary. */
    val gender: Int,
    val birthday: String,
    val deathday: String,
    val placeOfBirth: String,
    /** Polish, else English, else "". */
    val biography: String,
    val profilePath: String?,
    val credits: List<Movie>,
) {
    val profileUrl get() = profilePath?.let { "https://image.tmdb.org/t/p/w342$it" }
}

/** The filmography filter pills. */
enum class PersonFilter(val label: String) { ALL("Wszystko"), MOVIES("Filmy"), TV("Seriale") }

/** Pure helpers of the person screen (JVM unit tests). */
object PersonLogic {
    private val months = listOf(
        "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
        "lipca", "sierpnia", "września", "października", "listopada", "grudnia",
    )

    /** "1957-09-24" -> 24.09.1957, null when not a full date. */
    fun parseDate(iso: String): LocalDate? = runCatching { LocalDate.parse(iso.trim()) }.getOrNull()

    /** "24 września 1957". */
    fun polishDate(d: LocalDate): String = "${d.dayOfMonth} ${months[d.monthValue - 1]} ${d.year}"

    /** Full years between the dates. */
    fun ageYears(birth: LocalDate, at: LocalDate): Int = Period.between(birth, at).years.coerceAtLeast(0)

    /** "1 rok", "22 lata", "69 lat", "112 lat". */
    fun yearsWord(n: Int): String {
        val word = when {
            n == 1 -> "rok"
            n % 10 in 2..4 && n % 100 !in 12..14 -> "lata"
            else -> "lat"
        }
        return "$n $word"
    }

    /** "w wieku 62 lat" / "w wieku 1 roku" (genitive). */
    private fun atAge(n: Int) = "w wieku $n ${if (n == 1) "roku" else "lat"}"

    /**
     * "Urodzony: 24 września 1957 (69 lat)"; female: "Urodzona"; dead: "Urodzony: … · Zmarł: … (w wieku X lat)".
     * Null without any date.
     */
    fun lifeLine(gender: Int, birthday: String, deathday: String, today: LocalDate): String? {
        val female = gender == 1
        val born = parseDate(birthday)
        val died = parseDate(deathday)
        val bornLabel = if (female) "Urodzona" else "Urodzony"
        val diedLabel = if (female) "Zmarła" else "Zmarł"
        return when {
            born != null && died != null ->
                "$bornLabel: ${polishDate(born)} · $diedLabel: ${polishDate(died)} (${atAge(ageYears(born, died))})"
            born != null -> "$bornLabel: ${polishDate(born)} (${yearsWord(ageYears(born, today))})"
            died != null -> "$diedLabel: ${polishDate(died)}"
            else -> null
        }
    }

    fun filter(credits: List<Movie>, f: PersonFilter): List<Movie> = when (f) {
        PersonFilter.ALL -> credits
        PersonFilter.MOVIES -> credits.filter { !it.isTv }
        PersonFilter.TV -> credits.filter { it.isTv }
    }
}
