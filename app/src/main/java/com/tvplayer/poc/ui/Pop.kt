package com.tvplayer.poc.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer

/**
 * A bounce each time [trigger] grows (a toggle switched on: rated, added to my list): up to 118 % and back with a
 * springy settle. 0 = never bounced.
 */
fun Modifier.pop(trigger: Int): Modifier = composed {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        if (trigger == 0) return@LaunchedEffect
        scale.animateTo(1.18f, tween(150, easing = FastOutSlowInEasing))
        scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** How long a menu stays open after a toggle was switched on, so its bounce and colour are seen. */
const val CLOSE_AFTER_TOGGLE_MS = 700L
