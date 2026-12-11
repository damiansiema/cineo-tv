package com.tvplayer.poc

/** The two tabs of the sources list: "Cineo" = every provider except TorBox, "TorBox" = the TorBox plugin and the native "Moje pliki". */
enum class SourceTab(val label: String) { CINEO("Cineo"), TORBOX("TorBox") }

/**
 * THE one place that decides "this source comes from TorBox", by provider id: the native module ([TorBox.PROVIDER_ID], "torbox")
 * and the plugin ("ext:torbox_provider" / "torbox_provider[.py]"). A blank id falls back to the provider's label.
 */
fun isTorBoxSource(providerId: String, providerLabel: String = ""): Boolean {
    val id = providerId.ifBlank { providerLabel }.trim().lowercase().removePrefix("ext:").removeSuffix(".py")
    return id == TORBOX_PLUGIN_ID || id == "torbox"
}

fun isTorBoxSource(s: StreamSource) = isTorBoxSource(s.providerId, s.provider)

fun sourceTab(s: StreamSource): SourceTab = if (isTorBoxSource(s)) SourceTab.TORBOX else SourceTab.CINEO

fun streamsFor(tab: SourceTab, streams: List<StreamSource>): List<StreamSource> = streams.filter { sourceTab(it) == tab }

fun tabCounts(streams: List<StreamSource>): Map<SourceTab, Int> =
    SourceTab.entries.associateWith { t -> streams.count { sourceTab(it) == t } }

/**
 * The tab shown first: [preferred] (the category the previous episode played from) when it has sources, otherwise Cineo,
 * and TorBox only when Cineo is empty and TorBox is not.
 */
fun defaultSourceTab(streams: List<StreamSource>, preferred: SourceTab? = null): SourceTab {
    val c = tabCounts(streams)
    if (preferred != null && (c[preferred] ?: 0) > 0) return preferred
    return if ((c[SourceTab.CINEO] ?: 0) == 0 && (c[SourceTab.TORBOX] ?: 0) > 0) SourceTab.TORBOX else SourceTab.CINEO
}

/** Focusing a pill selects it at once; false when it already is the active one (nothing to reset). */
fun shouldSwitchTab(current: SourceTab, focused: SourceTab) = current != focused

/** Pill text, e.g. "Cineo · 12". */
fun tabLabel(tab: SourceTab, count: Int) = "${tab.label} · $count"

/** What an empty tab says instead of an empty list. */
fun emptyTabMessage(tab: SourceTab, hasTorBoxKey: Boolean): Pair<String, String> = when (tab) {
    SourceTab.CINEO -> "Brak źródeł Cineo" to "Żaden dostawca nie znalazł tego tytułu. Sprawdź zakładkę TorBox albo włącz więcej dostawców."
    SourceTab.TORBOX ->
        if (hasTorBoxKey) "Brak źródeł TorBox" to "Nie ma w Twoim TorBoxie plików pasujących do tego tytułu."
        else "TorBox nie jest połączony" to "Zaloguj się do TorBoxa w Ustawieniach, aby zobaczyć swoje pliki."
}

/**
 * Autoplay of the next episode: starts the source that played last time, but ONLY from the same category (TorBox -> TorBox,
 * Cineo -> not TorBox), and - as before - only from the same provider, preferring the same host, language and quality.
 * Null = nothing fitting in that category: the sources list is shown (on that category's tab) instead of silently
 * jumping to the other category.
 */
fun chooseForAutoplay(pick: SourceMemory.Pick?, streams: List<StreamSource>): StreamSource? {
    if (pick == null) return null
    val tab = if (isTorBoxSource(pick.providerId)) SourceTab.TORBOX else SourceTab.CINEO
    return SourceMemory.choose(pick, streamsFor(tab, streams))
}

/** The category a series was last watched from, kept for this app session only (never saved to disk). */
object SourceTabSession {
    private val tabs = HashMap<String, SourceTab>()
    private fun key(movie: Movie) = "${movie.mediaType}:${movie.id}"

    @Synchronized fun remember(movie: Movie, source: StreamSource) { if (movie.isTv) tabs[key(movie)] = sourceTab(source) }
    @Synchronized fun last(movie: Movie): SourceTab? = if (movie.isTv) tabs[key(movie)] else null
    @Synchronized fun clear() = tabs.clear()
}
