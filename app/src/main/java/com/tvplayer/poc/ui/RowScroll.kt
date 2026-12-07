package com.tvplayer.poc.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Vertical focus scrolling for a list of rows: the focused card is always placed [top] below the list's top edge
 * (room for its row title), so nothing of the row above peeks in. Moving sideways inside a row keeps the same
 * vertical offset, so the list does not move then.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowsBringIntoView(top: Dp, enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val density = LocalDensity.current
    val spec = remember(top, density) {
        val lead = with(density) { top.toPx() }
        object : BringIntoViewSpec {
            // a critically damped spring, not a fixed-time tween: with the D-pad held, every new press takes over the
            // current speed instead of restarting from zero, so the list glides instead of jerking
            override val scrollAnimationSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val d = offset - lead
                return if (kotlin.math.abs(d) < 1f) 0f else d
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Predictable horizontal focus scrolling for a LazyRow placed inside [content]: an item that is already fully visible
 * never moves the list; one clipped on the left is aligned to [leading] (off the dock), one clipped on the right
 * is brought in with a [trailing] margin. Applies only to scrollables below it (the parent vertical list keeps its own spec).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowBringIntoView(leading: Dp, trailing: Dp = 48.dp, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val spec = remember(leading, trailing, density) {
        val lead = with(density) { leading.toPx() }
        val trail = with(density) { trailing.toPx() }
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f)
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                offset < lead - 1f -> offset - lead
                offset + size > containerSize - trail + 1f -> (offset + size) - (containerSize - trail)
                else -> 0f
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
