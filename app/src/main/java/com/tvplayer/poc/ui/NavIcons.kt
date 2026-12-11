package com.tvplayer.poc.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class NavIcon { Home, Film, Tv, Search, Extensions, Sliders }

/** Thin-line icons drawn on a 24x24 grid (no icon-font / extra dependency). */
@Composable
fun NavIconView(icon: NavIcon, color: Color, modifier: Modifier = Modifier, size: Dp = 28.dp) {
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        val stroke = Stroke(width = 1.9f * s, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * s, y * s)
        when (icon) {
            NavIcon.Home -> {
                val p = Path().apply {
                    moveTo(3.5f * s, 11f * s); lineTo(12f * s, 3.8f * s); lineTo(20.5f * s, 11f * s)
                    moveTo(5.5f * s, 9.6f * s); lineTo(5.5f * s, 20f * s); lineTo(18.5f * s, 20f * s); lineTo(18.5f * s, 9.6f * s)
                    moveTo(10f * s, 20f * s); lineTo(10f * s, 14f * s); lineTo(14f * s, 14f * s); lineTo(14f * s, 20f * s)
                }
                drawPath(p, color, style = stroke)
            }
            NavIcon.Film -> {
                drawRoundRect(color, o(3f, 4.5f), Size(18f * s, 15f * s), CornerRadius(2.5f * s), style = stroke)
                drawLine(color, o(7.5f, 4.5f), o(7.5f, 19.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                drawLine(color, o(16.5f, 4.5f), o(16.5f, 19.5f), strokeWidth = stroke.width, cap = StrokeCap.Round)
                for (y in listOf(8.5f, 12f, 15.5f)) {
                    drawLine(color, o(3.2f, y), o(7.3f, y), strokeWidth = 1.4f * s, cap = StrokeCap.Round)
                    drawLine(color, o(16.7f, y), o(20.8f, y), strokeWidth = 1.4f * s, cap = StrokeCap.Round)
                }
            }
            NavIcon.Tv -> {
                drawRoundRect(color, o(3f, 7f), Size(18f * s, 12f * s), CornerRadius(2.5f * s), style = stroke)
                val p = Path().apply { moveTo(8f * s, 3.2f * s); lineTo(12f * s, 7f * s); lineTo(16f * s, 3.2f * s) }
                drawPath(p, color, style = stroke)
                drawLine(color, o(8.5f, 21.8f), o(15.5f, 21.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            NavIcon.Search -> {
                drawCircle(color, radius = 6.6f * s, center = o(10.5f, 10.5f), style = stroke)
                drawLine(color, o(15.4f, 15.4f), o(20.8f, 20.8f), strokeWidth = stroke.width, cap = StrokeCap.Round)
            }
            NavIcon.Sliders -> {
                // two lines with a knob each: M4 7h9 M17 7h3 (knob at 15,7) and M4 17h3 M11 17h9 (knob at 9,17)
                for ((x1, x2, y) in listOf(Triple(4f, 13f, 7f), Triple(17f, 20f, 7f), Triple(4f, 7f, 17f), Triple(11f, 20f, 17f))) {
                    drawLine(color, o(x1, y), o(x2, y), strokeWidth = stroke.width, cap = StrokeCap.Round)
                }
                drawCircle(color, radius = 2f * s, center = o(15f, 7f), style = stroke)
                drawCircle(color, radius = 2f * s, center = o(9f, 17f), style = stroke)
            }
            NavIcon.Extensions -> {
                val r = CornerRadius(2.2f * s)
                drawRoundRect(color, o(3.5f, 3.5f), Size(7f * s, 7f * s), r, style = stroke)
                drawRoundRect(color, o(13.5f, 3.5f), Size(7f * s, 7f * s), r, style = stroke)
                drawRoundRect(color, o(3.5f, 13.5f), Size(7f * s, 7f * s), r, style = stroke)
                // the 4th tile is "pulled out" - the extension/plugin hint
                drawRoundRect(color, o(14.5f, 14.5f), Size(7f * s, 7f * s), r, style = stroke)
            }
        }
    }
}
