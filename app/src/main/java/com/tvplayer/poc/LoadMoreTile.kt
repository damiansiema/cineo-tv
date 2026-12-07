package com.tvplayer.poc

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.TvCard
import com.tvplayer.poc.ui.Typo

/**
 * The last tile of a home row: "Załaduj więcej". Same size as a poster (with the two caption lines), so the row
 * keeps its height. Focus lights it orange and turns the plus; while the next page loads the ring spins.
 */
@Composable
fun LoadMoreTile(
    loading: Boolean,
    failed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 140.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val glow by animateFloatAsState(if (focused) 1f else 0f, tween(220, easing = FastOutSlowInEasing), label = "moreGlow")
    Column(Modifier.width(width)) {
        TvCard(
            { if (!loading) onClick() },
            modifier.onFocusChanged { focused = it.hasFocus || it.isFocused }.fillMaxWidth().aspectRatio(2f / 3f),
            radius = 14.dp,
        ) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Ink.Accent.copy(alpha = 0.06f + 0.16f * glow),
                        1f to Color.Transparent,
                    ),
                ),
                Alignment.Center,
            ) {
                LoadMoreIcon(focused = focused, loading = loading, glow = glow)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            when {
                loading -> "Ładowanie…"
                failed -> "Spróbuj ponownie"
                else -> "Załaduj więcej"
            },
            style = Typo.Label.copy(color = lerp(Ink.TextPrimary, Ink.Accent, glow)),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        Text(
            if (failed && !loading) "Brak połączenia z TMDb" else "Kolejne tytuły",
            style = Typo.Caption, maxLines = 1,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

/** A ring with a plus: orange and turned a quarter on focus, gently breathing; a spinning arc while loading. */
@Composable
private fun LoadMoreIcon(focused: Boolean, loading: Boolean, glow: Float) {
    val turn by animateFloatAsState(
        if (focused) 90f else 0f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow), label = "moreTurn",
    )
    val plus by animateFloatAsState(if (loading) 0f else 1f, tween(200), label = "morePlus")
    val color = lerp(Ink.TextSecondary, Ink.Accent, glow)
    Box(Modifier.size(64.dp), Alignment.Center) {
        // the breathing / spinning parts run only while needed (no endless animation on every row)
        if (loading) LoadingArc(color) else if (focused) BreathingRing(color) else StillRing(color)
        Canvas(Modifier.size(64.dp).graphicsLayer { alpha = plus; scaleX = 0.6f + 0.4f * plus; scaleY = scaleX }) {
            val w = 3.dp.toPx()
            val arm = size.minDimension * 0.2f
            val c = center
            rotate(turn, c) {
                drawLine(color, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), w, StrokeCap.Round)
                drawLine(color, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), w, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun StillRing(color: Color) {
    Canvas(Modifier.size(64.dp)) {
        val w = 2.5.dp.toPx()
        drawCircle(color.copy(alpha = 0.55f), radius = size.minDimension / 2 - w, style = Stroke(w))
    }
}

@Composable
private fun BreathingRing(color: Color) {
    val t = rememberInfiniteTransition(label = "moreBreath")
    val s by t.animateFloat(1f, 1.08f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s")
    Canvas(Modifier.size(64.dp).graphicsLayer { scaleX = s; scaleY = s }) {
        val w = 2.5.dp.toPx()
        drawCircle(color, radius = size.minDimension / 2 - w, style = Stroke(w))
    }
}

@Composable
private fun LoadingArc(color: Color) {
    val t = rememberInfiniteTransition(label = "moreSpin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "a")
    val sweep by t.animateFloat(40f, 250f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "w")
    Canvas(Modifier.size(64.dp)) {
        val w = 3.dp.toPx()
        val inset = w
        drawCircle(color.copy(alpha = 0.18f), radius = size.minDimension / 2 - w, style = Stroke(w))
        drawArc(
            color, startAngle = angle - 90f, sweepAngle = sweep, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(size.width - 2 * inset, size.height - 2 * inset),
            style = Stroke(w, cap = StrokeCap.Round),
        )
    }
}
