package com.tvplayer.poc

import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.BrandBrush
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Panel
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** The Cineo mark for the account card: "C" on the Cineo orange gradient. */
@Composable
private fun CineoBadge(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 3.6f)).background(BrandBrush), contentAlignment = Alignment.Center) {
        Text("C", style = Typo.Label.copy(fontSize = (size.value * 0.46f).sp, fontWeight = FontWeight.Bold), color = Ink.Base)
    }
}

/**
 * "Konto Cineo" on the Providers screen: sign in with a code (QR), then "Synchronizuj" / "Wyloguj konto Cineo".
 * The plugins the user chose on the website arrive here; the card also shows the result of the last sync.
 */
@Composable
fun CineoAccountCard(mobile: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var login by remember { mutableStateOf(false) }
    val signedIn = CineoAccount.signedIn
    val syncing = CineoAccount.syncing
    if (login) CineoLoginDialog(onDismiss = { login = false }, onDone = { login = false })
    Panel(modifier.fillMaxWidth(), padding = if (mobile) 14.dp else 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CineoBadge(if (mobile) 40.dp else 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Konto Cineo", style = Typo.Headline)
                Text(
                    if (signedIn) "✓ Połączono" + (CineoAccount.lastSyncMs.takeIf { it > 0 }?.let { "  ·  ostatnia synchronizacja: " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) } ?: "")
                    else "Dostawcy z Twojego konta na stronie, na każdym urządzeniu. Zaloguj się kodem QR.",
                    style = Typo.Caption,
                    color = if (signedIn) Ink.Success else Ink.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            if (!mobile) AccountButtons(signedIn, syncing, onLogin = { login = true }, onSync = { CineoAccount.syncNow(context) }, onLogout = { CineoAccount.logout() })
        }
        if (mobile) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AccountButtons(signedIn, syncing, onLogin = { login = true }, onSync = { CineoAccount.syncNow(context) }, onLogout = { CineoAccount.logout() })
            }
        }
        CineoAccount.status?.let { (isErr, msg) ->
            Spacer(Modifier.height(10.dp))
            Text(msg, style = Typo.Caption, color = if (isErr) Ink.Danger else Ink.Success, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AccountButtons(signedIn: Boolean, syncing: Boolean, onLogin: () -> Unit, onSync: () -> Unit, onLogout: () -> Unit) {
    if (signedIn) {
        TvButton(if (syncing) "Synchronizuję…" else "Synchronizuj", onSync, kind = ButtonKind.Primary, compact = true, enabled = !syncing)
        Spacer(Modifier.width(8.dp))
        TvButton("Wyloguj konto Cineo", onLogout, kind = ButtonKind.Danger, compact = true)
    } else TvButton("Zaloguj kontem Cineo", onLogin, kind = ButtonKind.Primary, compact = true)
}

private enum class Phase { Starting, Waiting, Denied, Expired, Failed }

/**
 * Device-code login: a QR code with the verification link and the code XXXX-XXXX under it. The user approves on the
 * phone (or types the code at <server>/link); meanwhile the TV polls every `interval` seconds until it is approved,
 * denied or expired. The token (delivered once) is saved at once and the first sync starts.
 */
@Composable
fun CineoLoginDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    // phone / tablet: the login page opens in the browser (no QR / code to copy); TV keeps the QR code and the code to type
    if (LocalMobile.current) { CineoMobileLoginDialog(onDismiss, onDone); return }
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(Phase.Starting) }
    var start by remember { mutableStateOf<DeviceStart?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { firstButton.requestFocus() } }

    LaunchedEffect(attempt) {
        phase = Phase.Starting; start = null; info = null
        val s = try { CineoAccount.startDevice(deviceDisplayName(Build.MODEL)) }
        catch (e: CancellationException) { throw e }
        catch (t: Throwable) {
            info = "Nie udało się połączyć z serwerem: " + (t.message ?: t.toString()).lines().first(); phase = Phase.Failed; return@LaunchedEffect
        }
        start = s; phase = Phase.Waiting
        var interval = s.interval
        val deadline = SystemClock.elapsedRealtime() + s.expiresIn * 1000L
        while (true) {
            delay(interval * 1000L)
            if (SystemClock.elapsedRealtime() > deadline) { phase = Phase.Expired; return@LaunchedEffect }
            val r = try { CineoAccount.poll(s.deviceCode) }
            catch (e: CancellationException) { throw e }
            catch (t: Throwable) { info = "Brak połączenia z serwerem, ponawiam…"; continue }
            info = null
            when (r) {
                DevicePoll.Pending -> Unit
                DevicePoll.SlowDown -> interval = (interval + 2).coerceAtMost(15)
                DevicePoll.Denied -> { phase = Phase.Denied; return@LaunchedEffect }
                DevicePoll.Expired -> { phase = Phase.Expired; return@LaunchedEffect }
                is DevicePoll.Approved -> {
                    CineoAccount.saveToken(r.token)
                    CineoAccount.syncNow(context)
                    onDone()
                    return@LaunchedEffect
                }
            }
        }
    }

    TvDialog(onDismiss = onDismiss, width = 760.dp) {
        Text("KONTO CINEO", style = Typo.Overline.copy(color = Ink.Accent))
        Spacer(Modifier.height(6.dp))
        Text("Zaloguj kontem Cineo", style = Typo.Headline)
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(220.dp).clip(RoundedCornerShape(18.dp)).background(androidx.compose.ui.graphics.Color.White), contentAlignment = Alignment.Center) {
                val s = start
                if (s != null && phase == Phase.Waiting) QrImage(s.verificationUrl, Modifier.size(208.dp))
                else Text(if (phase == Phase.Starting) "…" else "—", style = Typo.Headline, color = Ink.Base)
            }
            Spacer(Modifier.width(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    start?.userCode?.takeIf { phase == Phase.Waiting } ?: "····-····",
                    style = Typo.Headline.copy(fontSize = 38.sp, letterSpacing = 4.sp, fontWeight = FontWeight.Bold),
                    color = if (phase == Phase.Waiting) Ink.Accent else Ink.TextTertiary,
                    maxLines = 1,
                )
                Text("Zeskanuj telefonem albo wejdź na ${linkDisplay(CineoAccount.serverUrl)} i wpisz kod.", style = Typo.BodySecondary)
                Text("Zaloguj się na swoje konto Cineo i zatwierdź urządzenie.", style = Typo.Caption)
            }
        }
        Spacer(Modifier.height(18.dp))
        when (phase) {
            Phase.Starting -> PulseText("Łączę z serwerem…", color = Ink.AccentSoft)
            Phase.Waiting -> if (info != null) Text(info!!, style = Typo.Caption, color = Ink.Danger) else PulseText("Czekam na zatwierdzenie na telefonie…", color = Ink.AccentSoft)
            Phase.Denied -> Text("Odrzucono na telefonie. Możesz wygenerować nowy kod.", style = Typo.Caption, color = Ink.Danger)
            Phase.Expired -> Text("Kod wygasł. Wygeneruj nowy.", style = Typo.Caption, color = Ink.Danger)
            Phase.Failed -> Text(info ?: "Błąd połączenia.", style = Typo.Caption, color = Ink.Danger, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(20.dp))
        Row {
            if (phase == Phase.Waiting || phase == Phase.Starting) {
                TvButton("Anuluj", onDismiss, Modifier.focusRequester(firstButton), kind = ButtonKind.Primary)
            } else {
                TvButton("Nowy kod", { attempt++ }, Modifier.focusRequester(firstButton), kind = ButtonKind.Primary)
                Spacer(Modifier.width(12.dp))
                TvButton("Anuluj", onDismiss)
            }
        }
    }
}
