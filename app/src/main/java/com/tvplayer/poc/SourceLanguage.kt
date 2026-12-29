package com.tvplayer.poc

/**
 * Language label of a source from its file / torrent name, the same rules as `cineresolvers.language_info` in the
 * plugins (one set of rules: the plugins use the Python one, the user's own TorBox files ("Moje pliki") this copy).
 * Both are tested with the same cases: app/src/test/resources/language_cases.json = the site repo's
 * tests/fixtures/language_cases.json. Change one, change the other.
 *
 * (1) is there a Polish signal, (2) which Polish: Lektor AI -> Dubbing -> Lektor -> Napisy -> "PL Audio", (3) without a
 * Polish signal: RUS for clearly Russian marks, else ENG. A 🇵🇱 flag from a Torrentio description counts as Polish audio
 * ONLY with MULTi / "Multi Audio" (in the name or the description), or with DUAL / "Dual Audio" and a short flag list
 * (≤ 3). Optional context from TMDb: original language "pl" = a file without Polish and foreign marks has the original
 * Polish audio (title / originalTitle are accepted for compatibility and unused). Without the context: as before. Polish audio of an unknown kind is "PL Audio" (older plugins: "PL", treated the same).
 */
object SourceLanguage {
    const val PL_FLAG = "\uD83C\uDDF5\uD83C\uDDF1"
    const val PL_AUDIO = "PL Audio"
    private const val DUAL_FLAGS_MAX = 3
    private const val FOLDER = "\uD83D\uDCC1"

    /**
     * Unicode mode, like Python's re (\w and \b also cover Polish letters). The JVM (unit tests) needs the (?U) flag
     * for that; Android's regex (ICU) is Unicode by default and REJECTS (?U) (PatternSyntaxException -> the whole
     * object fails to load). SourceLanguageDeviceTest runs these patterns on Android.
     */
    private val UNICODE_FLAG = if (System.getProperty("java.vm.name").orEmpty().contains("Dalvik", ignoreCase = true)) "" else "(?U)"
    private fun rx(p: String) = Regex(UNICODE_FLAG + p)
    private val FLAG = Regex("[\\x{1F1E6}-\\x{1F1FF}]{2}")
    private val STATS = Regex("[\\x{1F464}\\x{1F4BE}\\x{2699}]")
    private val SEP = rx("[.\\-_\\[\\]()+,/\\\\~|:;]+")
    private val WS = rx("\\s+")
    private val DOMAIN = rx("\\bwww \\S+ (com )?pl\\b")
    private val CYRILLIC = rx("[\\u0400-\\u04FF]")
    private val P_LEKTOR = rx("\\bp (lek(tor)?|dub|dv[oa]|av[oa])\\b")
    private val RU = rx("\\b(rus|russian|mvo|dvo|avo|hdrezka|kinozal|exkino|nnm|rutracker|rtracker)\\b")

    // language codes in track lists ("ENG/POL", "Eng.Fre.Ger.Pol.Jpn", "Polski Magyar čeština")
    private const val LANG_CODES = "eng|english|fre|fra|french|ger|deu|german|ita|spa|esp|cze|cz|jpn|jap|rus|hun|magyar|" +
        "slo|slk|sk|slovak|slovák|ukr|chi|kor|por|dut|nld|swe|nor|dan|fin|tur|hin|cestina|čeština"
    private val POL_LIST = rx("\\b(?:$LANG_CODES) (?:pol|polski|polish)\\b|\\b(?:pol|polski|polish) (?:$LANG_CODES)\\b")
    // MULTi / DUAL as audio, not with subtitles ("MULTi SUBS", "multi-language subtitles", "MULTILANGSUB")
    private const val NOT_SUBS = "(?! ?(lang\\w* )?(sub\\w*|napisy)\\b)"
    private val MULTI_TOKEN = rx("\\b(multi|dual)\\b$NOT_SUBS")
    private val MULTI_WORD = rx("\\b(multi|dual) ?(audio|lang(?!\\w*sub)\\w*|dub\\w*)\\b")
    private val MULTI_LINE = rx("\\bmulti ?(audio|lang(?!\\w*sub)\\w*)\\b")
    private val DUAL_LINE = rx("\\bdual ?(audio|lang(?!\\w*sub)\\w*)\\b")
    private val MULTI_ONLY = rx("\\bmulti\\b$NOT_SUBS")
    private val DUAL_ONLY = rx("\\bdual\\b$NOT_SUBS")
    // English audio (not after "Napisy" / "Sub" and not before "sub" / "napisy")
    private val ENG_AUDIO = rx("(?<!napisy )(?<!subs )(?<!sub )\\b(eng|english)\\b(?! ?(sub|subs|subbed|napisy)\\b)")
    // other languages: "<language> dub" / "dubbing <language>" is a foreign dub, not a Polish one
    //   ("[ENG-Dubbing PL]" = two tracks: ENG and Dubbing PL, so not before "PL")
    private const val FOREIGN_LANG = "eng|english|en|hindi|hin|tamil|telugu|thai|ukr|ukrainian|rus|russian|fr|fre|french|" +
        "ger|german|de|ita|italian|spa|spanish|esp|es|lat|latino|latin|pt|br|ptbr|por|portuguese|cz|cze|czech|sk|slovak|" +
        "hun|hungarian|jap|japanese|jpn|kor|korean|chi|chinese|arabic|ar|vie|viet|greek|dk|danish|swahili|" +
        "mongolian|uzbekistan|malaysian|melayu|kannada|malayalam|bengali|turkish|hebrew|dutch|castellano"
    private val FOREIGN_DUB = rx(
        "\\b(?:$FOREIGN_LANG) (?:\\w+ )?(?:dub|dubb|dubbing|dubbed|dabing)\\b(?! pl\\b)" +
            "|\\b(?:dub|dubbing|dubbed|dabing) (?:$FOREIGN_LANG)\\b"
    )
    // Polish productions: marks of a foreign-only version (count only without MULTi / Dual);
    //   "ENG subs" / "CZ tit." with a Polish film are subtitles, not foreign audio; ITA/ESP... always count
    private val FOREIGN_ONLY = rx(
        "\\b(truefrench|french|vff|vfq|vf2|esp|espanol|español|castellano|spanish|latino|lat|ita|italian|ukr|ukrainian|" +
            "dlmux|dublado|dub|dubbed|dubbing|dabing|hindi|tamil|telugu|korean|japanese|hebrew|turkish)\\b|\\bcap \\d{3}\\b" +
            "|\\b[a-z]{2} en (dub\\w*|dabing)\\b" +
            "|(?<!sub )(?<!subs )(?<!tit )(?<!napisy )\\b(eng|english|cz|cze|czech|sk|hun|ger|german)\\b" +
            "(?! ?(sub\\w*|tit\\w*|napisy)\\b)"
    )
    private val SUB_WORDS = setOf("sub", "subs", "subbed", "subtitles", "napisy", "tit", "titulky")
    private val LIST_TOKENS = LANG_CODES.split('|').toSet() + FOREIGN_LANG.split('|') + setOf(
        "pol", "polski", "polish", "pl", "ces", "dan", "nld", "hrv", "srp", "slv", "ron", "bul", "ell", "est", "lav", "lit",
        "tha", "ind", "msa", "heb", "ara", "zho", "vie", "fil", "and", "i", "multi",
    )
    private val ORIGINAL_POL = rx("\\boriginal ?(pol|polish|pl)\\b")
    private val RU_VOICE = rx("\\b(mvo|dvo|avo|dub|dubbing)\\b")
    private val AUDIO_LIST = rx("\\baudio (?:(?:$LANG_CODES) )+(?:pl|pol)\\b")   // "Audio Eng\PL"
    private val RU_DUB_MARK = Regex("\\|\\s*D\\b")   // Russian "| D" (dubbing) in a torrent name
    private const val NO_UPSCALE = "(?! (remaster\\w*|up|upscal\\w*|rife|enhanc\\w*)\\b)"

    private const val NOT_AFTER_SUBS = "(?<!napisy )(?<!sub )(?<!subs )"   // "Napisy PL (AI)" = AI subtitles
    private val AI = rx("\\blek(tor)? ?(ai|ivo)\\b|\\bivo\\b|$NOT_AFTER_SUBS\\bpl ai\\b$NO_UPSCALE")
    // a bare "AI": only right after MULTi / PL / Lektor, not with REMASTERED / UP / RIFE / upscale; only with a Polish signal
    private val AI_WORD = rx("$NOT_AFTER_SUBS\\b(multi|pl|lektor|lek) ai\\b$NO_UPSCALE")
    private val D11 = rx("\\bd ?11\\b|\\belectro torrent\\b")   // d11 / ELECTRO-TORRENT codes: DP, LP, NP, FP
    private val DP = rx("\\bdp\\b")
    private val LP = rx("\\blp\\b")
    private val NP = rx("\\bnp\\b")
    private val FP = rx("\\bfp\\b")
    private val DUB_PL = rx("\\bdubbing\\b|\\bpl ?dubb?(ing|ed)?\\b|\\bdubb?(ing|ed)? ?pl\\b")
    private val DUB = rx("\\bdub(bed)?\\b")
    private val SUB_PL = rx("\\b(napisy|sub(s|bed)?) ?pl\\b|\\bpl ?(napisy|sub(s|bed)?)\\b")
    private val LEKTOR = rx("\\blek(tor)?\\b|\\bplvip\\b|\\blekpl\\b|\\bpllek(tor)?\\b|\\blektorpl\\b")
    private val SUBS = rx("\\bnapisy\\b|\\bpl ?sub(s|bed)?\\b|\\bsub(s|bed)? ?pl\\b")
    private val AUDIO = rx(
        "\\b(ac3|eac3|dd|ddp|dd5|ddp5|dts|aac|truehd|atmos|flac|mp3) ?(\\d ?\\d? )?pl\\b" +
            "|\\b(multi|dual)\\b.*\\bpl\\b|\\bpl\\b.*\\b(multi|dual)\\b|\\bpolish\\b|\\bpolski\\b|\\bpl ?audio\\b|\\baudio ?pl\\b" +
            "|\\bpl(480|576|720|1080|1440|2160)p\\b"    // "PL1080p"
    )
    private val BARE_PL = rx("\\bpl\\b")
    private val POLISH_AUDIO_LABELS = setOf("PL Lektor", "PL Dubbing", "Lektor AI", PL_AUDIO)

    private fun norm(raw: String) = SEP.replace(raw.lowercase(), " ").let { WS.replace(it, " ").trim() }

    /** A Polish audio track: "Original Pol" or POL in a track list ("Ukr.Eng.Pol"), not in a subtitles list
     *  ("Sub Eng Spa Ces Pol Dan": walk back over the whole language list to the word before it). */
    private fun polTrack(t: String): Boolean {
        if (ORIGINAL_POL.containsMatchIn(t)) return true
        return POL_LIST.findAll(t).any { m ->
            val before = t.substring(0, m.range.first).split(' ').filter { it.isNotEmpty() }.toMutableList()
            while (before.isNotEmpty() && before.last() in LIST_TOKENS) before.removeAt(before.size - 1)
            !(before.isNotEmpty() && before.last() in SUB_WORDS)
        }
    }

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

    /** Several audio tracks: MULTi, MULTI-AUDIO, Dual Audio, DUAL, a track list with POL; "MULTi SUBS" etc. are subtitles. */
    fun multiAudio(
        name: String, description: String = "", title: String = "", originalTitle: String = "", originalLanguage: String = "",
    ): Boolean {
        val (text, flags) = split(description)
        val t = norm(listOf(name, text, flags).joinToString(" "))
        if (MULTI_WORD.containsMatchIn(t) || MULTI_TOKEN.containsMatchIn(t)) return true
        val tn = norm("$name $text")
        if (POL_LIST.containsMatchIn(tn) && polTrack(tn)) return true
        // Polish audio + clearly English ("ENG-Lektor PL", "PL ENG", "Dubbing ENG") or a Russian voice-over next to
        // the original Polish track ("MVO + Original Pol"): two tracks
        if (label(name, description, title, originalTitle, originalLanguage) !in POLISH_AUDIO_LABELS) return false
        return ENG_AUDIO.containsMatchIn(tn) || (ORIGINAL_POL.containsMatchIn(tn) && RU_VOICE.containsMatchIn(tn))
    }

    /** "PL Lektor" | "PL Dubbing" | "Lektor AI" | "PL Napisy" | "PL Audio" | "RUS" | "ENG". */
    fun label(
        name: String, description: String = "", title: String = "", originalTitle: String = "", originalLanguage: String = "",
    ): String {
        val (text, flags) = split(description)
        val raw = "$name $text"
        val t = DOMAIN.replace(norm(raw), " ")
        // Russian / Ukrainian; a Polish track in such a release ("Original Pol", "Ukr.Eng.Pol") = Polish audio
        if (CYRILLIC.containsMatchIn(raw) || P_LEKTOR.containsMatchIn(t)) return if (polTrack(t)) PL_AUDIO else "RUS"
        val ru = RU.containsMatchIn(t)
        // a foreign dub ("Hindi Dub", "[Thai - Dub]", "Dubbing ENG", "CZ-EN dabing") is not a Polish one
        val tDub = FOREIGN_DUB.replace(t, " ")
        val rest = tDub.substringAfter(' ', "")          // without the first word (the title)
        val ai = AI.containsMatchIn(t)
        val aiWord = AI_WORD.containsMatchIn(rest)
        val d11 = D11.containsMatchIn(t)
        val dubPl = DUB_PL.containsMatchIn(tDub) || (d11 && DP.containsMatchIn(t))
        val lektor = LEKTOR.containsMatchIn(t) || (d11 && LP.containsMatchIn(t))
        val subs = SUBS.containsMatchIn(t) || (d11 && NP.containsMatchIn(t))
        val tAudio = SUB_PL.replace(t, " ")             // "PL" from subtitles is not Polish audio
        val audio = AUDIO.containsMatchIn(tAudio) || AUDIO_LIST.containsMatchIn(t) || polTrack(tAudio) ||
            (d11 && FP.containsMatchIn(t))
        val barePl = BARE_PL.containsMatchIn(t)
        val fl = norm(flags)
        val multi = MULTI_LINE.containsMatchIn(fl) || MULTI_ONLY.containsMatchIn(t)
        val dual = DUAL_LINE.containsMatchIn(fl) || DUAL_ONLY.containsMatchIn(t)
        val flagPl = PL_FLAG in flags && (multi || (dual && FLAG.findAll(flags).count() <= DUAL_FLAGS_MAX))
        val strong = ai || dubPl || lektor || subs || audio || flagPl
        if (!strong && !barePl) {
            // a Polish production: no Polish and no foreign marks = the original Polish audio
            val foreign = (FOREIGN_ONLY.containsMatchIn(t) || RU_DUB_MARK.containsMatchIn(raw)) && !(multi || dual)
            if (originalLanguage.trim().lowercase() == "pl" && !ru && !foreign) return PL_AUDIO
            return if (ru) "RUS" else "ENG"
        }
        if (ru && !strong) return "RUS"
        return when {
            ai || aiWord -> "Lektor AI"
            // bare "dub": not as the first word (title, "Dub.2019") and not with another language (removed above)
            dubPl || DUB.containsMatchIn(rest) -> "PL Dubbing"
            lektor -> "PL Lektor"
            subs && !(audio || flagPl) -> "PL Napisy"
            else -> PL_AUDIO
        }
    }
}
