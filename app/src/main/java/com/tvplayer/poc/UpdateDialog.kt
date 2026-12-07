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
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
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
                val textFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Text("Dostępna aktualizacja (v${state.info.version})", style = Typo.Headline)
                Spacer(Modifier.height(12.dp))
                ChangelogBox(state.info.changelog, textFocus, below = focus)
                state.message?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, style = Typo.Caption, color = Ink.Danger)
                }
                Spacer(Modifier.height(20.dp))
                // D-pad Up from either button goes back to the text (only focusable when it is long enough to scroll)
                Row {
                    TvButton(
                        "Zaktualizuj", { Updater.startUpdate(context) },
                        Modifier.focusRequester(focus).onPreviewKeyEvent { upTo(it, textFocus) },
                        kind = ButtonKind.Primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    TvButton("Później", { Updater.dismiss() }, Modifier.onPreviewKeyEvent { upTo(it, textFocus) })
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

private fun upTo(e: KeyEvent, target: FocusRequester): Boolean =
    e.key == Key.DirectionUp && e.type == KeyEventType.KeyDown && runCatching { target.requestFocus() }.getOrDefault(false)

/**
 * The release notes in a box of limited height, so the title and the buttons always stay on screen. With a remote the
 * box takes focus: Up / Down scroll it, Down at the end moves on to [below]. A thin scrollbar shows there is more.
 */
@Composable
private fun ChangelogBox(markdown: String, focus: FocusRequester, below: FocusRequester) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    val scrollable by remember { derivedStateOf { scroll.maxValue in 1 until Int.MAX_VALUE } }
    val maxHeight = (LocalConfiguration.current.screenHeightDp - 240).coerceIn(120, 300).dp
    val step = with(LocalDensity.current) { 72.dp.toPx() }
    val text = remember(markdown) {
        formatChangelog(markdown.ifBlank { "Brak opisu zmian." }, SpanStyle(fontWeight = FontWeight.Bold, color = Ink.TextPrimary))
    }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .border(1.dp, if (focused) Color.White.copy(alpha = 0.28f) else Color.Transparent, shape)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                val down = e.key == Key.DirectionDown
                if (!down && e.key != Key.DirectionUp) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) {
                    when {
                        down && scroll.canScrollForward -> scope.launch { scroll.animateScrollBy(step) }
                        down -> runCatching { below.requestFocus() }
                        else -> scope.launch { scroll.animateScrollBy(-step) }
                    }
                }
                true
            }
            .focusable(enabled = scrollable)
            .drawWithContent {
                drawContent()
                if (!scrollable) return@drawWithContent
                val w = 3.dp.toPx()
                val inset = 4.dp.toPx()
                val track = size.height - 2 * inset
                val thumb = (track * size.height / (size.height + scroll.maxValue)).coerceAtLeast(24.dp.toPx())
                val top = inset + (track - thumb) * scroll.value / scroll.maxValue
                val x = size.width - w - inset
                drawRoundRect(Color.White.copy(alpha = 0.08f), Offset(x, inset), Size(w, track), CornerRadius(w / 2))
                drawRoundRect(Color.White.copy(alpha = 0.40f), Offset(x, top), Size(w, thumb), CornerRadius(w / 2))
            },
    ) {
        Text(
            text,
            style = Typo.BodySecondary.copy(fontSize = 13.sp, lineHeight = 18.sp),
            modifier = Modifier.verticalScroll(scroll).padding(start = 10.dp, end = 18.dp, top = 6.dp, bottom = 6.dp),
        )
    }
}
