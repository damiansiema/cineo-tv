package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.chaquo.python.Python
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Panel
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

suspend fun fetchFirstStream(): StreamSource = withContext(Dispatchers.IO) {
    val json = Python.getInstance().getModule("runner").callAttr("get_test_streams").toString()
    parseStreams(json).first()
}

private suspend fun runPythonSmokeTest(): String = withContext(Dispatchers.IO) {
    try {
        Python.getInstance().getModule("runner").callAttr("run_smoke_test").toString()
    } catch (t: Throwable) {
        "Python call failed:\n" + t.stackTraceToString()
    }
}

@Composable
fun DebugScreen(onPlay: (StreamSource) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var output by remember { mutableStateOf("(brak wyniku)") }
    var running by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Column(Modifier.fillMaxSize().background(Ink.Base).padding(horizontal = 56.dp, vertical = 32.dp)) {
        Text("Debug", style = Typo.Title)
        Text("Test środowiska Python (Chaquopy) i odtwarzacza", style = Typo.BodySecondary)
        Spacer(Modifier.height(24.dp))
        Row {
            TvButton("Uruchom test Pythona", {
                if (!running) {
                    running = true
                    output = "Uruchamianie…"
                    scope.launch { output = runPythonSmokeTest(); running = false }
                }
            }, Modifier.focusRequester(focus), kind = ButtonKind.Primary)
            Spacer(Modifier.width(14.dp))
            TvButton("Odtwórz testowy stream z Pythona", {
                if (!running) {
                    running = true
                    output = "Pobieranie streamu z Pythona…"
                    scope.launch {
                        try { onPlay(fetchFirstStream()) }
                        catch (t: Throwable) { output = "get_test_streams failed:\n" + t.stackTraceToString() }
                        running = false
                    }
                }
            })
        }
        Spacer(Modifier.height(20.dp))
        Panel(Modifier.weight(1f).fillMaxSize()) {
            Text(
                output,
                style = Typo.Caption.copy(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Ink.TextPrimary),
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            )
        }
    }
}
