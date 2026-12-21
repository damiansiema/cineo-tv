package com.tvplayer.poc

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Secrets must not reach logs / error texts: resolved TorBox links carry the API key as ?token=. */
class LogMaskTest {
    private val k = "28622fAAAA-bbbb-cccc-dddd-eeeeeeeeeeee" // looks like a TorBox key

    private fun noLeak(s: String) = assertFalse("leaked: $s", s.contains("28622f") || s.contains("eeeeeeeeeeee"))

    @Test fun masksTokenInResolvedTorBoxLink() {
        val out = LogMask.mask("Player error for https://nexus-292.weur.tb-cdn.st/dld/0b1c2d3e-aaaa-bbbb-cccc-1234567890ab?token=$k ERROR_CODE_DECODING_FAILED")
        noLeak(out)
        assertEquals("Player error for https://nexus-292.weur.tb-cdn.st/dld/0b1c2d3e-aaaa-bbbb-cccc-1234567890ab?token=*** ERROR_CODE_DECODING_FAILED", out)
    }

    @Test fun masksEveryListedParameterName() {
        for (name in listOf("token", "key", "apikey", "api_key", "access_token", "TOKEN", "ApiKey", "x-api-key", "password", "secret")) {
            val out = LogMask.mask("https://h/p?a=1&$name=$k&b=2")
            noLeak(out)
            assertEquals("https://h/p?a=1&$name=***&b=2", out)
        }
    }

    @Test fun masksAuthorizationAndBearer() {
        noLeak(LogMask.mask("Authorization: Bearer $k"))
        noLeak(LogMask.mask("authorization=$k"))
        noLeak(LogMask.mask("header 'Authorization': 'Bearer $k' sent"))
        assertEquals("Bearer ***", LogMask.mask("Bearer $k"))
        noLeak(LogMask.mask("bearer $k"))
    }

    @Test fun masksJsonAndRequestsStyleErrors() {
        noLeak(LogMask.mask("""{"ok":false,"token":"$k","other":1}"""))
        noLeak(LogMask.mask("""{"key": "$k"}"""))
        noLeak(LogMask.mask("HTTPSConnectionPool(host='api.torbox.app', port=443): Max retries exceeded with url: /v1/api/torrents/requestdl?token=$k&torrent_id=5 (Caused by SSLError)"))
        noLeak(LogMask.mask("fragment #access_token=$k&x=1"))
    }

    @Test fun keepsTheRestOfTheMessageAndDoesNotTouchHarmlessText() {
        val s = "findStreams <- 12 sources in 830ms; monkey=banana; tokens=3; keyboard=on; key2=ok https://example.com/a/b?id=7&page=2"
        assertEquals(s, LogMask.mask(s))
        assertEquals("", LogMask.mask(null))
        assertEquals("", LogMask.mask(""))
    }

    @Test fun masksMultipleSecretsInOneText() {
        val out = LogMask.mask("a?token=$k and b?key=$k and Bearer $k")
        noLeak(out)
        assertEquals(3, Regex("\\*\\*\\*").findAll(out).count())
    }

    @Test fun describeKeepsClassesAndMasksMessagesAlongTheCauseChain() {
        val t = IOException("failed https://cdn/x?token=$k", IllegalStateException("inner key=$k"))
        val d = LogMask.describe(t)
        noLeak(d)
        assertTrue(d.startsWith("IOException: failed https://cdn/x?token=***"))
        assertTrue(d.contains("IllegalStateException: inner key=***"))
        assertFalse("no stack trace", d.contains("\tat "))
    }

    @Test fun safeMessageIsFirstLineMasked() {
        val t = IllegalStateException("HTTP 403 for https://cdn/x?token=$k\nsecond line key=$k")
        val m = t.safeMessage()
        noLeak(m)
        assertEquals("HTTP 403 for https://cdn/x?token=***", m)
        assertEquals("fallback", IllegalStateException(null as String?).safeMessage("fallback"))
    }

    @Test fun providerErrorsFromPythonAreMaskedWhenParsed() {
        val body = """{"ok":true,"streams":[],"errors":[{"provider":"torbox","error":"Max retries exceeded with url: /requestdl?token=$k"}]}"""
        val r = parseStreamsResult(body)
        noLeak(r.errors.joinToString { it.error })
    }

    @Test fun failedRunnerResultThrowsMaskedMessage() {
        val body = """{"ok":false,"error":"boom https://h/x?token=$k","traceback":"Traceback...\nurl=https://h/y?apikey=$k"}"""
        try { parseStreamsResult(body); error("expected exception") } catch (e: IllegalStateException) { noLeak(e.message.orEmpty()) }
    }

    // ---------- tb7 ----------
    private val tb7Id = "AbCdEf123456SECRETFILEID"

    @Test fun masksTb7DownloadPath() {
        val out = LogMask.mask("resolve -> https://tb7.pl/mojekonto/sciagaj/$tb7Id/film.mkv failed")
        assertFalse(out.contains(tb7Id)); assertFalse(out.contains("film.mkv"))
        assertEquals("resolve -> https://tb7.pl/mojekonto/sciagaj/*** failed", out)
    }

    @Test fun masksXt7DownloadPath() {
        val out = LogMask.mask("resolve -> https://xt7.pl/mojekonto/sciagaj/$tb7Id/film.mkv failed")
        assertFalse(out.contains(tb7Id)); assertFalse(out.contains("film.mkv"))
        assertEquals("resolve -> https://xt7.pl/mojekonto/sciagaj/*** failed", out)
    }

    @Test fun masksTb7DownloadPathWithQueryAndInQuotes() {
        val out = LogMask.mask("""url="https://tb7.pl/mojekonto/sciagaj/$tb7Id?x=1&y=2" next""")
        assertFalse(out.contains(tb7Id)); assertFalse(out.contains("x=1"))
        assertTrue(out.endsWith("\" next"))
    }

    @Test fun keepsTheBareTb7AddressAndOtherTb7Paths() {
        assertEquals("GET https://tb7.pl/mojekonto/szukaj ok", LogMask.mask("GET https://tb7.pl/mojekonto/szukaj ok"))
        assertEquals("https://tb7.pl/mojekonto/sciagaj", LogMask.mask("https://tb7.pl/mojekonto/sciagaj"))
    }

    @Test fun masksDownloadToken() {
        val out = LogMask.mask("https://s1.wrzucaj.pl/f/x.mkv?a=1&download_token=$k&b=2")
        noLeak(out)
        assertEquals("https://s1.wrzucaj.pl/f/x.mkv?a=1&download_token=***&b=2", out)
        noLeak(LogMask.mask("""{"download_token": "$k"}"""))
    }

    @Test fun masksTb7InExceptionDescriptions() {
        val e = IOException("failed https://tb7.pl/mojekonto/sciagaj/$tb7Id?download_token=$k")
        val d = LogMask.describe(e)
        noLeak(d); assertFalse(d.contains(tb7Id))
    }
}
