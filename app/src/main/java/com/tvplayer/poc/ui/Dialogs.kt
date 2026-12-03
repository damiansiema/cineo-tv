package com.tvplayer.poc.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.window.DialogProperties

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
        Box(Modifier.fillMaxSize().background(Ink.Scrim), contentAlignment = Alignment.Center) {
            Column(
                Modifier
                    .width(width)
                    .background(Ink.SurfaceHigh, RoundedCornerShape(22.dp))
                    .border(BorderStroke(1.dp, Ink.BorderStrong), RoundedCornerShape(22.dp))
                    .padding(28.dp),
                content = content,
            )
        }
    }
}
