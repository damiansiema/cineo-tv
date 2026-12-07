package com.tvplayer.poc

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

private val HEADING = Regex("^\\s*#{1,6}\\s+(.*)$")
private val BULLET = Regex("^(\\s*)[-*]\\s+(.*)$")
private val BOLD = Regex("\\*\\*(.+?)\\*\\*")

/**
 * The little Markdown a GitHub release body uses: "#" headings and **bold** become bold text, "-" lists (also nested)
 * get bullets, backticks are dropped. Anything else stays as written.
 */
internal fun formatChangelog(markdown: String, heading: SpanStyle = SpanStyle(fontWeight = FontWeight.Bold)): AnnotatedString =
    buildAnnotatedString {
        markdown.trim().lines().forEachIndexed { i, raw ->
            if (i > 0) append('\n')
            val line = raw.trimEnd().replace("`", "")
            val title = HEADING.find(line)
            if (title != null) {
                withStyle(heading) { append(title.groupValues[1].replace("**", "")) }
                return@forEachIndexed
            }
            val item = BULLET.find(line)
            val text = if (item != null) {
                val (indent, body) = item.destructured
                append(if (indent.isEmpty()) "• " else "    ◦ ")
                body
            } else line
            var from = 0
            BOLD.findAll(text).forEach { m ->
                append(text.substring(from, m.range.first))
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(m.groupValues[1]) }
                from = m.range.last + 1
            }
            append(text.substring(from))
        }
    }
