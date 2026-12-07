package com.tvplayer.poc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Small line icons for buttons, in the style of [NavIconView] (24x24 grid, round caps, no icon font). */
enum class UiIcon { ThumbUp, ThumbDown, Check, Plus }

/** The thumb outline (24x24): cuff on the left, hand with the raised thumb on the right. */
private val ThumbPath: Path by lazy {
    PathParser().parsePathString(
        "M7 10.5v9.5 M7 10.5l3.6-6.6c.4-.8 1.4-1.1 2.1-.6.6.4.9 1.1.7 1.8L12.6 9h5.6c1.3 0 2.2 1.2 1.9 2.4l-1.6 6.9" +
            "c-.2.9-1 1.7-2 1.7H7 M3.5 10.5H7v9.5H3.5z",
    ).toPath()
}

/** Thumb filled (an active rating): hand and cuff as solid shapes. */
private val ThumbFillPath: Path by lazy {
    PathParser().parsePathString(
        "M7 10.5l3.6-6.6c.4-.8 1.4-1.1 2.1-.6.6.4.9 1.1.7 1.8L12.6 9h5.6c1.3 0 2.2 1.2 1.9 2.4l-1.6 6.9" +
            "c-.2.9-1 1.7-2 1.7H7z M3 10.5h3v9.5H3z",
    ).toPath()
}

@Composable
fun UiIconView(icon: UiIcon, color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp, filled: Boolean = false) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.9f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * s, y * s)
        fun thumb() = scale(s, s, pivot = Offset.Zero) {
            if (filled) drawPath(ThumbFillPath, color, style = Fill)
            else drawPath(ThumbPath, color, style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        when (icon) {
            UiIcon.ThumbUp -> thumb()
            // the same hand turned upside down
            UiIcon.ThumbDown -> withTransform({ rotate(180f) }) { thumb() }
            UiIcon.Check -> {
                val p = Path().apply { moveTo(4.5f * s, 12.5f * s); lineTo(9.5f * s, 17.5f * s); lineTo(19.5f * s, 6.5f * s) }
                drawPath(p, color, style = Stroke(width = 2.3f * s, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            UiIcon.Plus -> {
                drawLine(color, o(12f, 5f), o(12f, 19f), strokeWidth = 2.1f * s, cap = StrokeCap.Round)
                drawLine(color, o(5f, 12f), o(19f, 12f), strokeWidth = 2.1f * s, cap = StrokeCap.Round)
            }
        }
    }
}
