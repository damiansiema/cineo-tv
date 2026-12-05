package com.tvplayer.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo

@Composable
fun UpdateDialog() {
    val state = Updater.ui ?: return
    val context = LocalContext.current
    TvDialog(onDismiss = { Updater.dismiss() }) {
        when (state) {
            is UpdateUi.Available -> {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Text("Dostępna aktualizacja (v${state.info.version})", style = Typo.Headline)
                Spacer(Modifier.height(12.dp))
                Text(
                    state.info.changelog.trim().ifEmpty { "Brak opisu zmian." },
                    style = Typo.BodySecondary,
                    modifier = Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                )
                state.message?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, style = Typo.Caption, color = Ink.Danger)
                }
                Spacer(Modifier.height(20.dp))
                Row {
                    TvButton("Zaktualizuj", { Updater.startUpdate(context) }, Modifier.focusRequester(focus), kind = ButtonKind.Primary)
                    Spacer(Modifier.width(12.dp))
                    TvButton("Później", { Updater.dismiss() })
                }
            }
            is UpdateUi.Downloading -> {
                Text("Pobieranie aktualizacji… ${state.percent}%", style = Typo.Headline)
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Ink.Border)) {
                    Box(Modifier.fillMaxWidth(state.percent / 100f).height(8.dp).background(Ink.Accent))
                }
            }
        }
    }
}
