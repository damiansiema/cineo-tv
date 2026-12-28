package com.tvplayer.poc

import okhttp3.Cache
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.OkHttpClient
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress

/** Resolves IPv4 addresses first (IPv6 stays as a fallback): broken IPv6 routing (emulator, some TV boxes) must not break TMDb / images. */
object Ipv4FirstDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        Dns.SYSTEM.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
}

/** The app's own connection refused plain http (Net.client is https-only). No address in the message. */
class CleartextBlockedException : java.io.IOException("cleartext blocked: the app's own connections use https only")

/** A stream that started on https was redirected to plain http: not followed (provider headers would leak). */
class InsecureRedirectException : java.io.IOException("https -> http redirect blocked")

/** The rules of the two clients, pure so that they can be unit-tested. */
object NetPolicy {
    /** The emulator's alias for the host machine: the local Cineo dev server, over http in DEBUG builds only. */
    const val DEV_HOST = "10.0.2.2"

    /** App client: https always; http only to [DEV_HOST] and only when [debug]. */
    fun appAllows(url: HttpUrl, debug: Boolean): Boolean =
        url.isHttps || (debug && url.host == DEV_HOST)

    /** Stream client: an https hop is always fine; an http hop only when the source itself ([original]) is http. */
    fun streamAllows(original: HttpUrl, hop: HttpUrl): Boolean = hop.isHttps || !original.isHttps
}

/** Rejects every request [NetPolicy.appAllows] refuses, before any connection is made. */
internal class HttpsOnlyInterceptor(private val debug: Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!NetPolicy.appAllows(chain.request().url, debug)) throw CleartextBlockedException()
        return chain.proceed(chain.request())
    }
}

/** Runs on every hop (redirects included): an https source may not continue over http. */
internal class NoDowngradeInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!NetPolicy.streamAllows(chain.call().request().url, chain.request().url)) throw InsecureRedirectException()
        return chain.proceed(chain.request())
    }
}

/**
 * All HTTP of the app goes through here (a unit test forbids other OkHttpClient / HttpURLConnection). The system lets
 * plain http through (network_security_config), so https for the app's own connections is enforced HERE.
 */
object Net {
    /** One connection pool / dispatcher / DNS for both clients. */
    private val base: OkHttpClient by lazy { OkHttpClient.Builder().dns(Ipv4FirstDns).build() }

    /**
     * The app's own connections (Cineo account, TorBox, updates, plugin downloads, TMDb, Coil images): https only,
     * a redirect to http is not followed (followSslRedirects = false); debug builds may also reach the local dev server.
     */
    val client: OkHttpClient by lazy {
        base.newBuilder().addInterceptor(HttpsOnlyInterceptor(BuildConfig.DEBUG)).followSslRedirects(false).build()
    }

    /**
     * Streams (player, StreamProbe, subtitles from the provider): plain http allowed for an http source; an https
     * source may be redirected to https only. Never use it for the app's own requests.
     */
    val stream: OkHttpClient by lazy { base.newBuilder().addNetworkInterceptor(NoDowngradeInterceptor()).build() }

    private var cacheDir: File? = null
    fun init(cacheRoot: File) { cacheDir = cacheRoot }

    /**
     * TMDb only: same connection pool / dispatcher / DNS as [client], plus a 15 MB disk cache. TMDb sends
     * `Cache-Control: max-age` (10 min for lists, ~35-80 min for details / seasons) and ETags, so a plain cache is
     * enough. Deliberately NOT on [client]: Coil has its own disk cache.
     */
    val tmdb: OkHttpClient by lazy {
        val dir = cacheDir
        if (dir == null) client else client.newBuilder().cache(Cache(File(dir, "tmdb_http"), 15L * 1024 * 1024)).build()
    }
}
