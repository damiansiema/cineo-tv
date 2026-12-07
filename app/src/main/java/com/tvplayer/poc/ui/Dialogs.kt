package com.tvplayer.poc.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.window.DialogProperties
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.graphics.graphicsLayer

/**
 * Modal dialog in its own window: D-pad focus cannot escape to the screen behind it, Back dismisses it
 * (after the IME, if open), and the underlying screen gets its focus back when it closes.
 */
@Composable
fun TvDialog(onDismiss: () -> Unit, width: Dp = 620.dp, content: @Composable ColumnScope.() -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        // the press that opened the dialog (OK held on a card) must not click the dialog's first button
        val gate = remember { FreshPressGate() }
        // entry: the scrim fades in, the glass card grows from 94 % and rises a little (about 0.25 s)
        val enter = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            enter.animateTo(1f, tween(260, easing = LinearOutSlowInEasing))
        }
        // phone / tablet: a tap outside the card closes it, the card fits the screen width and scrolls when tall
        val mobile = com.tvplayer.poc.LocalMobile.current
        Box(
            Modifier.fillMaxSize().graphicsLayer { this.alpha = 0.4f + 0.6f * enter.value }.background(Ink.Scrim).onPreviewKeyEvent { e ->
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                ok && !gate.allow(e.type == KeyEventType.KeyDown, e.nativeKeyEvent.repeatCount)
            }.then(if (mobile) Modifier.pointerInput(Unit) { detectTapGestures { onDismiss() } } else Modifier)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    // the cap first: after fillMaxWidth() the minimum is already the whole screen and widthIn is ignored
                    .widthIn(max = width)
                    .fillMaxWidth()
                    .then(
                        if (mobile) Modifier.pointerInput(Unit) { detectTapGestures { } }.verticalScroll(rememberScrollState())
                        else Modifier,
                    )
                    .graphicsLayer {
                        val p = enter.value
                        this.alpha = p
                        scaleX = 0.94f + 0.06f * p; scaleY = scaleX
                        translationY = (1f - p) * 18.dp.toPx()
                    }
                    .liquidGlass(RoundedCornerShape(26.dp), baseAlpha = 0.96f, rimAlpha = 0.10f)
                    .padding(28.dp),
                content = content,
            )
        }
    }
}
