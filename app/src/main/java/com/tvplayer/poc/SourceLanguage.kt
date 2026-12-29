package com.tvplayer.poc

/**
 * Language label of a source from its file / torrent name, the same rules as `cineresolvers.language_info` in the
 * plugins (one set of rules: the plugins use the Python one, the user's own TorBox files ("Moje pliki") this copy).
 * Both are tested with the same cases: app/src/test/resources/language_cases.json = the site repo's
 * tests/fixtures/language_cases.json. Change one, change the other.
 *
 * (1) is there a Polish signal, (2) which Polish: Lektor AI -> Dubbing -> Lektor -> Napisy -> "PL", (3) without a Polish
 * signal: RUS for clearly Russian marks, else ENG. Never PL without a signal. A 🇵🇱 flag from a Torrentio description
 * counts as Polish audio ONLY with MULTi / "Multi Audio" (in the name or the description), or with DUAL / "Dual Audio"
 * and a short flag list (≤ 3): a flag list alone is usually the file's subtitles. A separate word "AI" = Lektor AI,
 * but only with a Polish signal. Polish audio of an unknown kind is "PL Audio" (older plugins: "PL", treated the same).
 */
object SourceLanguage {
    const val PL_FLAG = "\uD83C\uDDF5\uD83C\uDDF1"
    const val PL_AUDIO = "PL Audio"
    private const val DUAL_FLAGS_MAX = 3
    private val AI_WORD = rx("\\bai\\b")
    private val MULTI_LINE = rx("\\bmulti ?(audio|lang\\w*)\\b")
    private val DUAL_LINE = rx("\\bdual ?(audio|lang\\w*)\\b")
    private val MULTI_ONLY = rx("\\bmulti\\b(?! ?(sub|subs|subbed|napisy)\\b)")
    private val DUAL_ONLY = rx("\\bdual\\b(?! ?(sub|subs|subbed|napisy)\\b)")
    private val FLAG = Regex("[\\x{1F1E6}-\\x{1F1FF}]{2}")
    private val STATS = Regex("[\\x{1F464}\\x{1F4BE}\\x{2699}]")
    private const val FOLDER = "\uD83D\uDCC1"

    private fun rx(p: String) = Regex(p)
    private val SEP = rx("[.\\-_\\[\\]()+,/~|:;]+")
    private val WS = rx("\\s+")
    private val DOMAIN = rx("\\bwww \\S+ (com )?pl\\b")
    private val CYRILLIC = rx("[\\u0400-\\u04FF]")
    private val P_LEKTOR = rx("\\bp (lek(tor)?|dub|dv[oa]|av[oa])\\b")
    private val RU = rx("\\b(rus|russian|mvo|dvo|avo|hdrezka|kinozal|exkino|nnm|rutracker|rtracker)\\b")
    private val AI = rx("\\blek(tor)? ?(ai|ivo)\\b|\\bpl ai\\b|\\bivo\\b")
    private val DUB_PL = rx("\\bdubbing\\b|\\bpl ?dub(bing|bed)?\\b|\\bdub(bing|bed)? ?pl\\b")
    private val DUB = rx("(?<!eng )(?<!english )\\bdub(bed)?\\b")
    private val SUB_PL = rx("\\b(napisy|sub(s|bed)?) ?pl\\b|\\bpl ?(napisy|sub(s|bed)?)\\b")
    private val LEKTOR = rx("\\blek(tor)?\\b|\\bplvip\\b")
    private val SUBS = rx("\\bnapisy\\b|\\bpl ?sub(s|bed)?\\b|\\bsub(s|bed)? ?pl\\b")
    private val AUDIO = rx(
        "\\b(ac3|eac3|dd|ddp|dd5|ddp5|dts|aac|truehd|atmos|flac|mp3) ?(\\d ?\\d? )?pl\\b" +
            "|\\b(multi|dual)\\b.*\\bpl\\b|\\bpl\\b.*\\b(multi|dual)\\b|\\bpolish\\b|\\bpolski\\b|\\bpl ?audio\\b|\\baudio ?pl\\b"
    )
    private val BARE_PL = rx("\\bpl\\b")
    private val MULTI_AUDIO_LINE = rx("\\b(multi|dual) ?(audio|lang\\w*)\\b")
    private val ENG_AUDIO = rx("\\b(eng|english)\\b(?! ?(sub|subs|subbed|napisy)\\b)")
    private val POLISH_AUDIO_LABELS = setOf("PL Lektor", "PL Dubbing", "Lektor AI", PL_AUDIO)
    private val MULTI_WORD = rx("\\b(multi|dual) ?(audio|lang\\w*|dub\\w*)\\b")
    private val MULTI_TOKEN = rx("\\b(multi|dual)\\b(?! ?(sub|subs|subbed|napisy)\\b)")

    private fun norm(raw: String) = SEP.replace(raw.lowercase(), " ").let { WS.replace(it, " ").trim() }

    /** A Torrentio description -> (names text, flags line). Stats lines (👤 / 💾 / ⚙️) are not names. */
    private fun split(description: String): Pair<String, String> {
        val names = mutableListOf<String>()
        var flags = ""
        description.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach { s ->
            when {
                FLAG.containsMatchIn(s) && !STATS.containsMatchIn(s) -> flags = s
                STATS.containsMatchIn(s) -> Unit
                else -> names += s.removePrefix(FOLDER).trim()
            }
        }
        return names.joinToString(" ") to flags
    }

    fun multiAudio(name: String, description: String = ""): Boolean {
        val (text, flags) = split(description)
        val t = norm(listOf(name, text, flags).joinToString(" "))
        if (MULTI_WORD.containsMatchIn(t) || MULTI_TOKEN.containsMatchIn(t)) return true
        // Polish audio + clearly English ("ENG-Lektor PL", "PL ENG"): two tracks (tb7's old "PL / EN")
        return label(name, description) in POLISH_AUDIO_LABELS && ENG_AUDIO.containsMatchIn(norm("$name $text"))
    }

    /** "PL Lektor" | "PL Dubbing" | "Lektor AI" | "PL Napisy" | "PL Audio" | "RUS" | "ENG". */
    fun label(name: String, description: String = ""): String {
        val (text, flags) = split(description)
        val raw = "$name $text"
        val t = DOMAIN.replace(norm(raw), " ")
        if (CYRILLIC.containsMatchIn(raw) || P_LEKTOR.containsMatchIn(t)) return "RUS"
        val ru = RU.containsMatchIn(t)
        val ai = AI.containsMatchIn(t)
        val aiWord = AI_WORD.containsMatchIn(t.substringAfter(' ', ""))  // word "AI" (not the title): only with a Polish signal
        val dubPl = DUB_PL.containsMatchIn(t)
        val lektor = LEKTOR.containsMatchIn(t)
        val subs = SUBS.containsMatchIn(t)
        val audio = AUDIO.containsMatchIn(SUB_PL.replace(t, " "))   // "PL" from subtitles is not Polish audio
        val barePl = BARE_PL.containsMatchIn(t)
        val fl = norm(flags)
        val multi = MULTI_LINE.containsMatchIn(fl) || MULTI_ONLY.containsMatchIn(t)
        val dual = DUAL_LINE.containsMatchIn(fl) || DUAL_ONLY.containsMatchIn(t)
        val flagPl = PL_FLAG in flags && (multi || (dual && FLAG.findAll(flags).count() <= DUAL_FLAGS_MAX))
        val strong = ai || dubPl || lektor || subs || audio || flagPl
        if (!strong && !barePl) return if (ru) "RUS" else "ENG"
        if (ru && !strong) return "RUS"
        return when {
            ai || aiWord -> "Lektor AI"
            // bare "dub": not as the first word (title, "Dub.2019") and not after another language ("ENG DUB")
            dubPl || DUB.containsMatchIn(t.substringAfter(' ', "")) -> "PL Dubbing"
            lektor -> "PL Lektor"
            subs && !(audio || flagPl) -> "PL Napisy"
            else -> PL_AUDIO
        }
    }
}
