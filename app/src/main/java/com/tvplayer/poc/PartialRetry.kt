package com.tvplayer.poc

import org.json.JSONObject

/** A provider may hand back a partial result (resolve_data.partial = true) and keep working; we ask again shortly. */
const val PARTIAL_RETRY_MAX = 2
const val PARTIAL_RETRY_DELAY_MS = 4_000L

fun isPartial(src: StreamSource): Boolean =
    runCatching { JSONObject(src.resolveData).optBoolean("partial", false) }.getOrDefault(false)

/** Ids of the providers that returned at least one partial source. */
fun partialProviders(streams: List<StreamSource>): Set<String> =
    streams.filter { isPartial(it) }.map { it.providerId }.filter { it.isNotBlank() }.toSet()

/** Providers to search again after [attempt] retries already made; null = stop (nothing partial, or the limit is reached). */
fun nextRetry(streams: List<StreamSource>, attempt: Int): Set<String>? =
    if (attempt >= PARTIAL_RETRY_MAX) null else partialProviders(streams).takeIf { it.isNotEmpty() }

/** The fresh sources of [ids] replace the old ones of those providers in place (same position of the first one); other providers stay as they are. */
fun mergeProviderResults(old: List<StreamSource>, fresh: List<StreamSource>, ids: Set<String>): List<StreamSource> {
    val replacement = fresh.filter { it.providerId in ids }
    val out = ArrayList<StreamSource>(old.size + replacement.size)
    var placed = false
    for (s in old) {
        if (s.providerId in ids) { if (!placed) { out += replacement; placed = true } } else out += s
    }
    if (!placed) out += replacement
    return out
}

/** Index in [newShown] of the source that was focused in [oldShown] (same provider, url and title); [oldIndex] when it is gone. */
fun remapFocus(oldShown: List<StreamSource>, newShown: List<StreamSource>, oldIndex: Int): Int {
    val f = oldShown.getOrNull(oldIndex) ?: return oldIndex
    val i = newShown.indexOfFirst { it.providerId == f.providerId && it.url == f.url && it.title == f.title }
    return if (i >= 0) i else oldIndex.coerceAtMost((newShown.size - 1).coerceAtLeast(0))
}
