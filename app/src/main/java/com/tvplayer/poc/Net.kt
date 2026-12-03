package com.tvplayer.poc

import okhttp3.Dns
import okhttp3.OkHttpClient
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
}
