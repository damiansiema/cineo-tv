package com.tvplayer.poc

/** The provider's text for a purchased link that stopped working (MSG_EXPIRED of tb7_provider: "[LINK WYGASŁ] ..."). */
const val EXPIRED_MARKER = "LINK WYGASŁ"

fun isExpiredLink(message: String?) = message != null && EXPIRED_MARKER in message

/** The red banner under the header after a failed resolve: a plain "Link wygasł" for an expired link, otherwise the generic text. */
fun resolveFailureText(src: StreamSource, message: String): String =
    if (isExpiredLink(message)) "Link wygasł"
    else "Nie udało się rozwiązać źródła (${src.provider}): " + message.take(200)

/**
 * Autoplay (next episode / continue) may start a source only when it costs nothing: a file the provider marks `owned: false`
 * would be bought, and that needs the user's answer, so then the list is shown instead (no buying, no dialog).
 */
fun mayAutoplay(src: StreamSource?) = src != null && !needsPurchaseConfirm(src)

/** After an expired link the same source stays in the list but counts as not owned: the next press asks first. Other rows are untouched. */
fun markNotOwned(streams: List<StreamSource>, src: StreamSource): List<StreamSource> =
    streams.map { if (it == src) it.copy(owned = false) else it }
