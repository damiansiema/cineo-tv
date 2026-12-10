package com.tvplayer.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.BrandBrush
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo

/**
 * "Zaloguj telefonem": a QR code that opens a small form on the phone (same Wi-Fi); what the user sends there comes
 * back through [onResult]. [attempt] restarts the link (e.g. after a wrong key). [onManual] offers typing with the
 * remote instead. [status] is shown under the steps (e.g. "Sprawdzam…" / an error in red when [statusError]).
 */
@Composable
fun PhoneLoginDialog(
    overline: String,
    title: String,
    fields: List<LinkField>,
    onResult: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
    onManual: (() -> Unit)? = null,
    helpUrl: String? = null,
    attempt: Int = 0,
    status: String? = null,
    statusError: Boolean = false,
) {
    val result by rememberUpdatedState(onResult)
    var url by remember { mutableStateOf<String?>(null) }
    var noNetwork by remember { mutableStateOf(false) }
    DisposableEffect(attempt) {
        val link = PhoneLink(title, "Wpisz dane poniżej i wyślij — telewizor zaloguje się sam.", fields, helpUrl) { result(it) }
        url = link.start()
        noNetwork = url == null
        onDispose { link.stop() }
    }
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstButton.requestFocus() } }

    TvDialog(onDismiss = onDismiss, width = 760.dp) {
        Text(overline, style = Typo.Overline.copy(color = Ink.Accent))
        Spacer(Modifier.height(6.dp))
        Text(title, style = Typo.Headline)
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(220.dp).clip(RoundedCornerShape(18.dp)).background(androidx.compose.ui.graphics.Color.White),
                contentAlignment = Alignment.Center,
            ) {
                val u = url
                if (u != null) QrImage(u, Modifier.size(208.dp))
                else Text(if (noNetwork) "Brak sieci" else "…", style = Typo.Label, color = Ink.Base)
            }
            Spacer(Modifier.width(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Step(1, "Zeskanuj kod aparatem telefonu", "Telefon musi być w tej samej sieci Wi‑Fi co telewizor.")
                Step(2, "Wpisz dane na telefonie", "Wygodnie, na zwykłej klawiaturze.")
                Step(3, "Wyślij", "Cineo zaloguje się samo — wrócisz od razu do Dostawców.")
                url?.let { Text(it.removePrefix("http://"), style = Typo.Caption.copy(color = Ink.TextTertiary, fontSize = 12.sp)) }
            }
        }
        Spacer(Modifier.height(18.dp))
        when {
            status != null -> Text(status, style = Typo.Caption, color = if (statusError) Ink.Danger else Ink.Success)
            noNetwork -> Text("Telewizor nie jest w sieci lokalnej. Użyj pilota.", style = Typo.Caption, color = Ink.Danger)
            else -> PulseText("Czekam na telefon…", color = Ink.AccentSoft)
        }
        Spacer(Modifier.height(20.dp))
        Row {
            if (onManual != null) {
                TvButton("Wpisz pilotem", onManual, Modifier.focusRequester(firstButton), kind = ButtonKind.Primary)
                Spacer(Modifier.width(12.dp))
                TvButton("Anuluj", onDismiss)
            } else {
                TvButton("Anuluj", onDismiss, Modifier.focusRequester(firstButton), kind = ButtonKind.Primary)
            }
        }
    }
}

@Composable
private fun Step(n: Int, title: String, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(BrandBrush), contentAlignment = Alignment.Center) {
            Text("$n", style = Typo.Label.copy(fontSize = 13.sp), color = Ink.Base)
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, style = Typo.Label)
            Text(text, style = Typo.Caption)
        }
    }
}
