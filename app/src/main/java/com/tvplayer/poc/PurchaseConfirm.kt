package com.tvplayer.poc

import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** No answer within this time = Cancel (and the next-episode autoplay stops). */
const val CONFIRM_TIMEOUT_MS = 30_000L

/** Only a source the provider marks `owned: false` (a file that is bought / downloaded on pressing it) asks first; no field = no question. */
fun needsPurchaseConfirm(src: StreamSource) = src.owned == false

/** "12,5" / "0,3" / "9,74": up to two decimals, decimal comma, no trailing zeros. */
fun formatGb(x: Double): String {
    val t = String.format(Locale.US, "%.2f", x).trimEnd('0').trimEnd('.')
    return t.replace('.', ',')
}

/** What is left on the account after this file: the provider's remaining transfer minus the file's size; null when either is unknown. */
fun transferLeftAfter(remainingGb: Double?, src: StreamSource): Double? {
    val size = sizeGb(src.size) ?: return null
    return if (remainingGb == null) null else maxOf(0.0, remainingGb - size)
}

/** The question under the file name. [remainingGb] = what `transfer_info()` of the provider returned (null = no data). */
fun purchaseQuestion(src: StreamSource, remainingGb: Double?): String {
    transferLeftAfter(remainingGb, src)?.let { return "Po pobraniu tego pliku zostanie Ci: ${formatGb(it)} GB. Kontynuować?" }
    sizeGb(src.size)?.let { return "Ten plik zużyje ${formatGb(it)} GB transferu. Kontynuować?" }
    return "Ten plik zużyje transfer. Kontynuować?"
}

/** The decision of the dialog: true = Tak. No answer in [timeoutMs] = false (Cancel). */
suspend fun awaitDecision(decision: CompletableDeferred<Boolean>, timeoutMs: Long = CONFIRM_TIMEOUT_MS): Boolean =
    withTimeoutOrNull(timeoutMs) { decision.await() } ?: false

/** `{"ok":true,"remaining_gb":12.5}` -> 12.5; anything else (error, null, no number) -> null = no data. */
fun parseTransferInfo(json: String): Double? = try {
    val o = JSONObject(json)
    if (!o.optBoolean("ok") || o.isNull("remaining_gb")) null else o.optDouble("remaining_gb", Double.NaN).takeIf { !it.isNaN() && it >= 0 }
} catch (_: Exception) { null }
