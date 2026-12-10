package com.tvplayer.poc

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.SecureRandom
import kotlin.concurrent.thread

/** One field of the phone form ("Login", "Hasło", "Klucz API"…). */
data class LinkField(val key: String, val label: String, val secret: Boolean = false, val hint: String = "")

/**
 * "Zaloguj telefonem": a tiny web page served by the TV itself on the home network. The QR code on the TV opens
 * `http://<TV>:<port>/<token>` on the phone, the user types there (a real keyboard) and the values come back to
 * [onSubmit] on the main thread. It only lives while the dialog is open, answers only its random token and takes one
 * submission; nothing leaves the local network.
 */
class PhoneLink(
    private val title: String,
    private val subtitle: String,
    private val fields: List<LinkField>,
    private val helpUrl: String? = null,
    private val onSubmit: (Map<String, String>) -> Unit,
) {
    private var server: ServerSocket? = null
    private val token = buildString { val r = SecureRandom(); repeat(10) { append("abcdefghjkmnpqrstuvwxyz23456789"[r.nextInt(31)]) } }
    @Volatile private var done = false

    /** The address to show / encode, or null when the TV has no local network address. */
    var url: String? = null
        private set

    fun start(): String? {
        val ip = localIp() ?: return null
        val s = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        server = s
        url = "http://$ip:${s.localPort}/$token"
        thread(name = "phone-link", isDaemon = true) {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { c.use { handle(it) } }.onFailure { Log.w(PythonBridge.TAG, "PhoneLink", it) } }
            }
        }
        return url
    }

    fun stop() { runCatching { server?.close() }; server = null }

    private fun handle(c: Socket) {
        c.soTimeout = 15_000
        val input = BufferedInputStream(c.getInputStream())
        val head = readHead(input) ?: return
        val lines = head.split("\r\n")
        val (method, path) = lines.first().split(" ").let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        val length = lines.firstOrNull { it.startsWith("content-length:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
        val out = c.getOutputStream()
        fun reply(code: String, html: String) {
            val body = html.toByteArray()
            out.write("HTTP/1.1 $code\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(body)
            out.flush()
        }
        if (path.substringBefore('?') != "/$token") { reply("404 Not Found", page("Nie znaleziono", "<p>Zeskanuj kod QR z telewizora jeszcze raz.</p>")); return }
        when {
            method == "GET" -> reply("200 OK", if (done) page("Gotowe", "<p>Dane zostały już wysłane do telewizora.</p>") else form())
            method == "POST" && length in 1..16_384 -> {
                val body = ByteArray(length)
                var read = 0
                while (read < length) { val n = input.read(body, read, length - read); if (n < 0) break; read += n }
                val values = String(body, 0, read).split('&').mapNotNull { kv ->
                    val k = kv.substringBefore('=', "")
                    if (k.isEmpty()) null else URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8")
                }.toMap().filterKeys { k -> fields.any { it.key == k } }
                if (done) { reply("200 OK", page("Gotowe", "<p>Dane zostały już wysłane.</p>")); return }
                done = true
                Handler(Looper.getMainLooper()).post { onSubmit(values) }
                reply("200 OK", page("Wysłano ✓", "<p>Wróć do telewizora — Cineo już ma Twoje dane.</p>"))
            }
            else -> reply("400 Bad Request", page("Błąd", "<p>Nieprawidłowe żądanie.</p>"))
        }
    }

    private fun readHead(input: BufferedInputStream): String? {
        val buf = ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 16_384) {
            val b = input.read()
            if (b < 0) return null
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buf.toString("UTF-8")
        }
        return null
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun form(): String = page(
        esc(title),
        buildString {
            append("<p>").append(esc(subtitle)).append("</p><form method=\"post\" action=\"/").append(token).append("\">")
            fields.forEach { f ->
                append("<label>").append(esc(f.label)).append("</label>")
                append("<input name=\"").append(esc(f.key)).append("\" type=\"").append(if (f.secret) "password" else "text")
                append("\" placeholder=\"").append(esc(f.hint)).append("\" autocomplete=\"off\" autocapitalize=\"off\" spellcheck=\"false\">")
            }
            append("<button type=\"submit\">Wyślij do telewizora</button></form>")
            helpUrl?.let { append("<p class=\"help\"><a href=\"").append(esc(it)).append("\" target=\"_blank\">Gdzie to znaleźć?</a></p>") }
        },
    )

    /** Dark page with the Cineo orange, matching the app. */
    private fun page(heading: String, body: String) = """<!doctype html><html lang="pl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Cineo</title><style>
body{margin:0;background:#0B0C10;color:#F5F5F7;font-family:system-ui,-apple-system,Roboto,sans-serif;display:flex;justify-content:center}
main{width:100%;max-width:420px;padding:32px 22px}
.brand{font-size:28px;font-weight:700;margin-bottom:28px}.brand span{background:linear-gradient(180deg,#FFB347,#FF9500,#FF5E00);-webkit-background-clip:text;color:transparent}
h1{font-size:22px;margin:0 0 8px}p{color:#A1A1AA;line-height:1.5;margin:0 0 20px}
label{display:block;font-size:12px;letter-spacing:1.2px;text-transform:uppercase;color:#6E7280;margin:14px 0 6px}
input{box-sizing:border-box;width:100%;padding:14px 16px;border-radius:12px;border:1px solid #2A2D36;background:#12141A;color:#fff;font-size:16px;outline:none}
input:focus{border-color:#FF9500}
button{margin-top:24px;width:100%;padding:15px;border:0;border-radius:999px;background:linear-gradient(90deg,#FFB347,#FF9500,#FF5E00);color:#0A0B0F;font-size:16px;font-weight:700}
a{color:#FFB347}.help{margin-top:18px;text-align:center}
</style></head><body><main><div class="brand"><span>C</span> Cineo</div><h1>$heading</h1>$body</main></body></html>"""

    companion object {
        /** The TV's address on the home network (Wi-Fi or Ethernet), IPv4. */
        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        }.getOrNull()
    }
}
