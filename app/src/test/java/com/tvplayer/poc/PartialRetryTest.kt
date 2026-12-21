package com.tvplayer.poc

import org.junit.Assert.*
import org.junit.Test

class PartialRetryTest {
    private fun src(provider: String, url: String, partial: Boolean? = null) = StreamSource(
        title = url, url = url, quality = "", headers = emptyMap(), providerId = provider,
        resolveData = if (partial == null) "{}" else """{"partial":$partial}""",
    )

    @Test fun partialSourceSchedulesRetryForThatProviderOnly() {
        val l = listOf(src("ext:a", "1", true), src("ext:b", "2"), src("ext:c", "3", false))
        assertEquals(setOf("ext:a"), nextRetry(l, 0))
    }
    @Test fun noPartialMeansNoRetry() {
        assertNull(nextRetry(listOf(src("ext:a", "1"), src("ext:b", "2", false)), 0))
        assertNull(nextRetry(emptyList(), 0))
        assertFalse(isPartial(StreamSource(title = "t", url = "u", quality = "", headers = emptyMap(), resolveData = "not json")))
    }
    @Test fun atMostTwoRetries() {
        val l = listOf(src("ext:a", "1", true))
        assertNotNull(nextRetry(l, 0)); assertNotNull(nextRetry(l, 1)); assertNull(nextRetry(l, 2))
        assertEquals(2, PARTIAL_RETRY_MAX)
    }
    @Test fun fullResultStopsTheLoop() {
        val full = mergeProviderResults(listOf(src("ext:a", "1", true)), listOf(src("ext:a", "1"), src("ext:a", "9")), setOf("ext:a"))
        assertEquals(2, full.size)
        assertNull(nextRetry(full, 1))
    }
    @Test fun mergeReplacesOnlyThatProviderInPlace() {
        val old = listOf(src("ext:b", "b1"), src("ext:a", "a1", true), src("ext:c", "c1"), src("ext:a", "a2", true))
        val fresh = listOf(src("ext:a", "a1"), src("ext:a", "a3"), src("ext:b", "zzz"))
        assertEquals(listOf("b1", "a1", "a3", "c1"), mergeProviderResults(old, fresh, setOf("ext:a")).map { it.url })
        assertEquals(listOf("b1", "c1", "a1", "a3"), mergeProviderResults(listOf(src("ext:b", "b1"), src("ext:c", "c1")), fresh, setOf("ext:a")).map { it.url })
    }
    @Test fun focusFollowsTheSelectedSourceOrStaysInRange() {
        val old = listOf(src("ext:b", "b1"), src("ext:a", "a1"), src("ext:c", "c1"))
        val new = listOf(src("ext:a", "a0"), src("ext:b", "b1"), src("ext:a", "a1"), src("ext:c", "c1"))
        assertEquals(2, remapFocus(old, new, 1))
        assertEquals(1, remapFocus(old, listOf(src("ext:x", "x"), src("ext:y", "y")), 2))
    }
}
