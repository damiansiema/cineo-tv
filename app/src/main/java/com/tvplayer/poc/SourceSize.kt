package com.tvplayer.poc

import java.util.Locale

/** A size text as shown on a source row: trimmed, one space before the unit, decimal comma ("9.74 GB" -> "9,74 GB"). */
fun normalizeSize(raw: String): String {
    val t = raw.trim().replace(Regex("\\s+"), " ")
    if (t.isEmpty()) return ""
    val m = Regex("^([0-9]+(?:[.,][0-9]+)?)\\s*([A-Za-z]+)$").find(t) ?: return t
    return m.groupValues[1].replace('.', ',') + " " + m.groupValues[2].uppercase().replace("IB", "B")
}

/** Size in bytes -> "9,74 GB" / "700 MB" (what a provider sends as a plain number). */
fun sizeTextFromBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale("pl"), "%.2f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "${bytes shr 20} MB"
    bytes > 0 -> "${maxOf(1L, bytes shr 10)} KB"
    else -> ""
}

/** The size in GB parsed from a size text ("9,74 GB", "700 MB", "1.2 TB"); null when it has no number or no known unit. */
fun sizeGb(size: String): Double? {
    val m = Regex("^([0-9]+(?:[.,][0-9]+)?)\\s*(KB|MB|GB|TB)$", RegexOption.IGNORE_CASE).find(normalizeSize(size).replace(',', '.')) ?: return null
    val n = m.groupValues[1].toDoubleOrNull() ?: return null
    return when (m.groupValues[2].uppercase()) { "KB" -> n / (1024.0 * 1024.0); "MB" -> n / 1024.0; "GB" -> n; else -> n * 1024.0 }
}

/**
 * The second line of a source row split in two: the provider / host label and, after it, the size (shown in grey):
 * "tb7 · POBIERAJ" + " · 9,74 GB". The size is only decoration: it is not part of what the source memory matches on.
 */
fun rowSubtitleParts(subtitle: String, size: String): Pair<String, String?> {
    val s = normalizeSize(size)
    return subtitle to if (s.isEmpty()) null else " · $s"
}
