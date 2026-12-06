package com.tvplayer.poc

import okhttp3.Cache
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress

/** Resolves IPv4 addresses first (IPv6 stays as a fallback): broken IPv6 routing (emulator, some TV boxes) must not break TMDb / images. */
object Ipv4FirstDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> =
        Dns.SYSTEM.lookup(hostname).sortedBy { if (it is Inet4Address) 0 else 1 }
}

object Net {
    /** One client for TMDb and Coil (shared connection pool). */
    val client: OkHttpClient by lazy { OkHttpClient.Builder().dns(Ipv4FirstDns).build() }

    private var cacheDir: File? = null
    fun init(cacheRoot: File) { cacheDir = cacheRoot }

    /**
     * TMDb only: same connection pool / dispatcher / DNS as [client], plus a 15 MB disk cache. TMDb sends
     * `Cache-Control: max-age` (10 min for lists, ~35-80 min for details / seasons) and ETags, so a plain cache is
     * enough. Deliberately NOT on [client]: Coil (own disk cache) and the player's streams share that one.
     */
    val tmdb: OkHttpClient by lazy {
        val dir = cacheDir
        if (dir == null) client else client.newBuilder().cache(Cache(File(dir, "tmdb_http"), 15L * 1024 * 1024)).build()
    }
}
