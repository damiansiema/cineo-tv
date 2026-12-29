package com.tvplayer.poc

/**
 * Masks secrets before anything is logged or shown as an error text. Resolved stream URLs can carry the user's TorBox
 * API key (`...?token=<key>`), exceptions and Python tracebacks repeat those URLs, and a `Bearer` header may be echoed.
 * Only for LOGS and MESSAGES: the real URL is still what the player opens.
 */
object LogMask {
    private const val MASK = "***"

    /** `Bearer <token>` (case-insensitive). */
    /** Torrent info-hashes (magnet `xt=urn:btih:<hash>`, a bare 40-hex hash). */
    private val BTIH = Regex("""(?i)(btih:)[0-9a-z]{32,40}|\b[0-9a-f]{40}\b""")
    private val BEARER = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=\-]+""")

    /** `name=value` in query strings / form bodies, `"name": "value"` in JSON, and `Authorization: value`. */
    private val PARAM = Regex(
        """(?i)(^|[?&#;,\s"'(\[{])""" +
            """((?:access_|api_|x-api-|auth_|refresh_)?(?:token|key)|apikey|auth|authorization|password|passwd|secret|signature|sig)""" +
            """("?\s*[=:]\s*"?)([^&\s"'),;\]}]+)""",
        RegexOption.MULTILINE,
    )

    /** tb7 download links: everything after `tb7.pl/mojekonto/sciagaj` is a one-off id of the user's file. */
    private val TB7_PATH = Regex("""(?i)((?:tb7|xt7)\.pl/mojekonto/sciagaj)(/[^\s"')\],;]*)?""")

    /** `download_token=<value>` (tb7 hosters); the general PARAM rule needs a known prefix and misses it. */
    private val DOWNLOAD_TOKEN = Regex("""(?i)(download_token"?\s*[=:]\s*"?)[^&\s"'),;\]}]+""")

    fun mask(text: String?): String {
        if (text.isNullOrEmpty()) return text.orEmpty()
        val a = TB7_PATH.replace(text) { m -> m.groupValues[1] + if (m.groupValues[2].isEmpty()) "" else "/$MASK" }
        val b = BTIH.replace(DOWNLOAD_TOKEN.replace(a) { m -> m.groupValues[1] + MASK }) { m -> m.groupValues[1] + MASK }
        return PARAM.replace(BEARER.replace(b, "Bearer $MASK")) { m -> m.groupValues[1] + m.groupValues[2] + m.groupValues[3] + MASK }
    }

    /** One line for a log: exception class + masked message, and the same for up to 3 causes. No stack trace. */
    fun describe(t: Throwable?): String {
        val parts = mutableListOf<String>()
        var cur = t
        while (cur != null && parts.size < 4) {
            val msg = mask(cur.message).lineSequence().firstOrNull().orEmpty().take(300)
            parts += cur.javaClass.simpleName + if (msg.isNotBlank()) ": $msg" else ""
            cur = cur.cause?.takeIf { it !== cur }
        }
        return parts.joinToString(" <- ")
    }
}

/** First line of an exception's message, masked: for status lines and error cards. */
internal fun Throwable.safeMessage(fallback: String? = null): String =
    LogMask.mask((message ?: fallback ?: toString()).lines().first())

/**
 * Media3 logs its own errors (HLS playlist exceptions carry the playlist URL as their message, with its query).
 * This replaces its logger so every line and exception goes through [LogMask]; stack traces become one description line.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object Media3LogMask {
    fun install() {
        androidx.media3.common.util.Log.setLogger(object : androidx.media3.common.util.Log.Logger {
            private fun line(msg: String, t: Throwable?) = LogMask.mask(msg) + if (t != null) " [" + LogMask.describe(t) + "]" else ""
            override fun d(tag: String, message: String, throwable: Throwable?) { android.util.Log.d(tag, line(message, throwable)) }
            override fun i(tag: String, message: String, throwable: Throwable?) { android.util.Log.i(tag, line(message, throwable)) }
            override fun w(tag: String, message: String, throwable: Throwable?) { android.util.Log.w(tag, line(message, throwable)) }
            override fun e(tag: String, message: String, throwable: Throwable?) { android.util.Log.e(tag, line(message, throwable)) }
        })
    }
}
