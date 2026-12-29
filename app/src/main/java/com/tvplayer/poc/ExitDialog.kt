package com.tvplayer.poc

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo

/**
 * "Wyjść z Cineo?" - shown by Back where the app would otherwise close (the navigation on TV, Główna on a phone).
 * Focus starts on "Zostań"; Back (or a tap outside on a phone) closes the dialog and the app stays.
 */
@Composable
fun ExitConfirmDialog(onStay: () -> Unit) {
    val context = LocalContext.current
    val stay = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; stay.tryFocus() }
    TvDialog(onDismiss = onStay, width = 440.dp) {
        Text("Wyjść z Cineo?", style = Typo.Title.copy(fontSize = 26.sp))
        Spacer(Modifier.height(24.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvButton("Zostań", onStay, Modifier.weight(1f).focusRequester(stay), kind = ButtonKind.Primary)
            TvButton("Wyjdź", { (context as? Activity)?.finish() }, Modifier.weight(1f))
        }
    }
}
