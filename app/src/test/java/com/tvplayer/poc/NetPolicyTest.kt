package com.tvplayer.poc

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

class NetPolicyTest {
    private fun u(s: String) = s.toHttpUrl()

    @Test fun appClientAcceptsOnlyHttps() {
        assertTrue(NetPolicy.appAllows(u("https://example.org/a"), debug = false))
        assertFalse(NetPolicy.appAllows(u("http://example.org/a"), debug = false))
        assertFalse(NetPolicy.appAllows(u("http://example.org/a"), debug = true))
        assertFalse(NetPolicy.appAllows(u("http://127.0.0.1:8788/a"), debug = true))
    }

    @Test fun devServerOverHttpOnlyInDebug() {
        assertTrue(NetPolicy.appAllows(u("http://10.0.2.2:8788/api"), debug = true))
        assertFalse(NetPolicy.appAllows(u("http://10.0.2.2:8788/api"), debug = false))
    }

    @Test fun streamClientAllowsHttpSourcesButNoDowngrade() {
        assertTrue(NetPolicy.streamAllows(u("http://a.test/v.m3u8"), u("http://a.test/v.m3u8")))
        assertTrue(NetPolicy.streamAllows(u("http://a.test/v.m3u8"), u("https://b.test/v.m3u8")))
        assertTrue(NetPolicy.streamAllows(u("https://a.test/v.m3u8"), u("https://b.test/v.m3u8")))
        assertFalse(NetPolicy.streamAllows(u("https://a.test/v.m3u8"), u("http://b.test/v.m3u8")))
    }

    @Test fun clientsAreWiredWithTheirRules() {
        assertFalse(Net.client.followSslRedirects)
        assertTrue(Net.client.interceptors.any { it is HttpsOnlyInterceptor })
        assertTrue(Net.tmdb.interceptors.any { it is HttpsOnlyInterceptor })
        assertTrue(Net.stream.networkInterceptors.any { it is NoDowngradeInterceptor })
        assertTrue(Net.stream.interceptors.none { it is HttpsOnlyInterceptor })
        // same pool: one set of connections for both
        assertTrue(Net.client.connectionPool === Net.stream.connectionPool)
    }

    /** A one-shot local http server answering 200 "ok"; returns its port. */
    private fun serveOnce(): Int {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            server.use { s ->
                s.accept().use { c ->
                    val r = c.getInputStream().bufferedReader()
                    while (r.readLine().orEmpty().isNotEmpty()) Unit
                    c.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".toByteArray())
                }
            }
        }
        return server.localPort
    }

    @Test fun appClientRefusesPlainHttpBeforeConnecting() {
        val port = serveOnce()
        try {
            Net.client.newCall(Request.Builder().url("http://127.0.0.1:$port/").build()).execute().close()
            fail("http must be refused")
        } catch (e: CleartextBlockedException) {
            assertFalse("no address in the message", "127.0.0.1" in e.message.orEmpty())
        }
    }

    @Test fun streamClientPlaysAnHttpSource() {
        val port = serveOnce()
        Net.stream.newCall(Request.Builder().url("http://127.0.0.1:$port/v.mp4").build()).execute().use {
            assertEquals(200, it.code)
            assertEquals("ok", it.body.string())
        }
    }

    /** No HTTP client outside Net: a new one would skip the https rule. Net.stream only for streams. */
    @Test fun noHttpClientsOutsideNet() {
        val root = File("src/main/java")
        assertTrue("run from the app module", root.isDirectory)
        val banned = listOf("OkHttpClient()", "OkHttpClient.Builder(", "HttpURLConnection", "openConnection(", ".openStream(", "HttpsURLConnection")
        val streamUsers = setOf("PlayerScreen.kt", "StreamProbe.kt")
        val problems = mutableListOf<String>()
        root.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "java") }.forEach { f ->
            val text = f.readText()
            if (f.name != "Net.kt") banned.filter { it in text }.forEach { problems += "${f.name}: $it" }
            if (f.name != "Net.kt" && f.name !in streamUsers && "Net.stream" in text) problems += "${f.name}: Net.stream"
        }
        assertEquals(emptyList<String>(), problems)
    }
}
