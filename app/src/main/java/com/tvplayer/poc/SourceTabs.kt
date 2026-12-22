package com.tvplayer.poc

/** The tabs of the sources list: "Cineo" = every provider except TorBox and tb7, "TorBox" = the TorBox plugin and the native "Moje pliki", "TB7" = the tb7 plugin. */
enum class SourceTab(val label: String) { CINEO("Cineo"), TORBOX("TorBox"), TB7("TB7") }

/**
 * THE one place that decides "this source comes from TorBox", by provider id: the native module ([TorBox.PROVIDER_ID], "torbox")
 * and the plugin ("ext:torbox_provider" / "torbox_provider[.py]"). A blank id falls back to the provider's label.
 */
fun isTorBoxSource(providerId: String, providerLabel: String = ""): Boolean {
    val id = providerId.ifBlank { providerLabel }.trim().lowercase().removePrefix("ext:").removeSuffix(".py")
    return id == TORBOX_PLUGIN_ID || id == "torbox"
}

fun isTorBoxSource(s: StreamSource) = isTorBoxSource(s.providerId, s.provider)

/** THE one place that decides "this source comes from tb7", by provider id ("ext:tb7_provider", "tb7_provider[.py]"); a blank id falls back to the label. */
fun isTb7Source(providerId: String, providerLabel: String = ""): Boolean {
    val id = providerId.ifBlank { providerLabel }.trim().lowercase().removePrefix("ext:").removeSuffix(".py")
    return id == TB7_PLUGIN_ID || id == "tb7"
}

fun isTb7Source(s: StreamSource) = isTb7Source(s.providerId, s.provider)

/** The category of a provider id (what the source memory stores). */
fun tabOfProvider(providerId: String): SourceTab = when {
    isTorBoxSource(providerId) -> SourceTab.TORBOX
    isTb7Source(providerId) -> SourceTab.TB7
    else -> SourceTab.CINEO
}

fun sourceTab(s: StreamSource): SourceTab = when {
    isTorBoxSource(s) -> SourceTab.TORBOX
    isTb7Source(s) -> SourceTab.TB7
    else -> SourceTab.CINEO
}

/**
 * The pills on offer: Cineo always; TorBox only with a TorBox key on the device; TB7 only with a tb7 login on the device AND the
 * tb7 plugin switched on. A category that has sources is never hidden (it cannot have any without its plugin having run).
 */
fun availableTabs(hasTorBoxKey: Boolean, hasTb7Login: Boolean, tb7Enabled: Boolean, streams: List<StreamSource> = emptyList()): List<SourceTab> {
    val c = tabCounts(streams)
    return SourceTab.entries.filter { t ->
        when (t) {
            SourceTab.CINEO -> true
            SourceTab.TORBOX -> hasTorBoxKey || (c[t] ?: 0) > 0
            SourceTab.TB7 -> (hasTb7Login && tb7Enabled) || (c[t] ?: 0) > 0
        }
    }
}

/** One available category = no row of pills at all. */
fun showTabRow(available: List<SourceTab>) = available.size > 1

fun streamsFor(tab: SourceTab, streams: List<StreamSource>): List<StreamSource> = streams.filter { sourceTab(it) == tab }

fun tabCounts(streams: List<StreamSource>): Map<SourceTab, Int> =
    SourceTab.entries.associateWith { t -> streams.count { sourceTab(it) == t } }

/**
 * The tab shown first: [preferred] (the category the previous episode played from) when it has sources, otherwise Cineo,
 * and TorBox only when Cineo is empty and TorBox is not.
 */
fun defaultSourceTab(streams: List<StreamSource>, preferred: SourceTab? = null, available: List<SourceTab> = SourceTab.entries): SourceTab {
    val c = tabCounts(streams)
    // a remembered category that is not on offer any more (no key / no login / plugin off) counts as not remembered: Cineo
    if (preferred != null && preferred in available && (c[preferred] ?: 0) > 0) return preferred
    if ((c[SourceTab.CINEO] ?: 0) > 0) return SourceTab.CINEO
    return available.firstOrNull { it != SourceTab.CINEO && (c[it] ?: 0) > 0 } ?: SourceTab.CINEO
}

/** A tab picked earlier stays only while it is still on offer; otherwise Cineo. */
fun validTab(tab: SourceTab?, available: List<SourceTab>): SourceTab? = tab?.takeIf { it in available }

/** Focusing a pill selects it at once; false when it already is the active one (nothing to reset). */
fun shouldSwitchTab(current: SourceTab, focused: SourceTab) = current != focused

/** Pill text, e.g. "Cineo · 12". */
fun tabLabel(tab: SourceTab, count: Int, tb7Name: String = "TB7") = "${if (tab == SourceTab.TB7) tb7Name else tab.label} · $count"

/** What an empty tab says instead of an empty list. */
fun emptyTabMessage(tab: SourceTab, hasTorBoxKey: Boolean, tb7Name: String = "TB7"): Pair<String, String> = when (tab) {
    SourceTab.CINEO -> "Brak źródeł Cineo" to "Żaden dostawca nie znalazł tego tytułu. Sprawdź zakładkę TorBox albo włącz więcej dostawców."
    SourceTab.TORBOX ->
        if (hasTorBoxKey) "Brak źródeł TorBox" to "Nie ma w Twoim TorBoxie plików pasujących do tego tytułu."
        else "TorBox nie jest połączony" to "Zaloguj się do TorBoxa w Ustawieniach, aby zobaczyć swoje pliki."
    SourceTab.TB7 -> "Brak źródeł $tb7Name" to "${tb7Name.lowercase()} nie znalazło tego tytułu."
}

/**
 * Autoplay of the next episode: starts the source that played last time, but ONLY from the same category (TorBox -> TorBox,
 * Cineo -> not TorBox), and - as before - only from the same provider, preferring the same host, language and quality.
 * Null = nothing fitting in that category: the sources list is shown (on that category's tab) instead of silently
 * jumping to the other category.
 */
fun chooseForAutoplay(pick: SourceMemory.Pick?, streams: List<StreamSource>): StreamSource? {
    if (pick == null) return null
    return SourceMemory.choose(pick, streamsFor(tabOfProvider(pick.providerId), streams))
}

/** The category a series was last watched from, kept for this app session only (never saved to disk). */
object SourceTabSession {
    private val tabs = HashMap<String, SourceTab>()
    private fun key(movie: Movie) = "${movie.mediaType}:${movie.id}"

    @Synchronized fun remember(movie: Movie, source: StreamSource) { if (movie.isTv) tabs[key(movie)] = sourceTab(source) }
    @Synchronized fun last(movie: Movie): SourceTab? = if (movie.isTv) tabs[key(movie)] else null
    @Synchronized fun clear() = tabs.clear()
}

/** Row caption of a tb7 source ("tb7 · POBIERAJ") with the service name of the chosen domain; other rows stay as they are. */
fun tb7RowSubtitle(subtitle: String, src: StreamSource, tb7Name: String): String =
    if (isTb7Source(src) && subtitle.startsWith("tb7", ignoreCase = true)) tb7Name.lowercase() + subtitle.substring(3) else subtitle

private val UHD_REGEX = Regex("(^|[^a-z0-9])(2160p?|4k|uhd)([^a-z0-9]|$)", RegexOption.IGNORE_CASE)

/** A 4K source: "2160p", "4K" or "UHD" in its quality or title / file name (any case). */
fun isUhdSource(src: StreamSource): Boolean = (src.listed ?: src).let { l ->
    listOf(l.quality, src.quality, l.title).any { UHD_REGEX.containsMatchIn(it) }
}

/**
 * Settings → TorBox → "Pokazuj źródła 4K" off: no TorBox sources in 4K (so neither the list nor "Kontynuuj" / the next
 * episode can start one; a remembered 4K source falls back to a similar one in a lower quality). Other providers stay.
 */
fun withoutTorBox4k(r: StreamsResult, hide: Boolean): StreamsResult =
    if (!hide) r else StreamsResult(r.streams.filterNot { isTorBoxSource(it) && isUhdSource(it) }, r.errors)

/** Settings → TorBox → "Pokazuj pliki TorBox jako źródła" off: no TorBox sources (own files and the plugin) and no TorBox errors. */
fun withoutTorBox(r: StreamsResult, hide: Boolean): StreamsResult =
    if (!hide) r else StreamsResult(r.streams.filterNot { isTorBoxSource(it) }, r.errors.filterNot { isTorBoxSource(it.provider, it.provider) })
