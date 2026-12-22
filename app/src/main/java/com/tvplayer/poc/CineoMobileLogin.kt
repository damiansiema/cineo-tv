package com.tvplayer.poc

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * The login page is opened only when it is on the Cineo server itself and over https (the device code travels in the address);
 * debug builds may also use plain http to their own dev server (same rule as every other request, see [isUrlAllowed]).
 */
fun canOpenLoginPage(url: String, serverUrl: String, debug: Boolean = BuildConfig.DEBUG): Boolean = isUrlAllowed(url, debug, serverUrl) && sameOrigin(url, serverUrl)

private enum class MPhase { Starting, Waiting, NotApproved, Denied, Expired, Failed }

private fun openInBrowser(context: Context, url: String): Boolean {
    if (!canOpenLoginPage(url, CineoAccount.serverUrl)) return false
    return try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) { false }
}

/**
 * Phone / tablet sign-in with the same device-code flow as on TV, but without a QR code or a code to copy: the Cineo page
 * (/link?code=…) opens in the browser, where the user signs in and approves. Polling runs only while the app is in the foreground
 * and resumes at once when the user comes back; coming back without approval shows a message with "Spróbuj ponownie" / "Anuluj".
 * The device code is never logged.
 */
@Composable
fun CineoMobileLoginDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val owner = context.findLifecycleOwner()
    var attempt by remember { mutableIntStateOf(0) }
    var phase by remember { mutableStateOf(MPhase.Starting) }
    var start by remember { mutableStateOf<DeviceStart?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    val flags = remember { object { @Volatile var left = false } } // the app went to the background after the page was opened

    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE && start != null) flags.left = true }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs) }
    }

    LaunchedEffect(attempt) {
        phase = MPhase.Starting; start = null; info = null; flags.left = false
        val s = try { CineoAccount.startDevice(deviceDisplayName(Build.MODEL)) }
        catch (e: CancellationException) { throw e }
        catch (t: Throwable) { info = "Nie udało się połączyć z serwerem: " + (t.message ?: t.toString()).lines().first(); phase = MPhase.Failed; return@LaunchedEffect }
        start = s; phase = MPhase.Waiting
        if (!openInBrowser(context, s.verificationUrl)) { info = "Nie udało się otworzyć przeglądarki."; phase = MPhase.Failed }
    }

    val s = start
    if (s != null && phase != MPhase.Failed) {
        LaunchedEffect(s) {
            val deadline = SystemClock.elapsedRealtime() + s.expiresIn * 1000L
            var interval = s.interval
            owner?.lifecycle?.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var returning = flags.left
                flags.left = false
                while (true) {
                    if (!returning) delay(interval * 1000L)
                    if (SystemClock.elapsedRealtime() > deadline) { phase = MPhase.Expired; return@repeatOnLifecycle }
                    val r = try { CineoAccount.poll(s.deviceCode) }
                    catch (e: CancellationException) { throw e }
                    catch (t: Throwable) { info = "Brak połączenia z serwerem, ponawiam…"; returning = false; continue }
                    info = null
                    when (r) {
                        DevicePoll.Pending -> if (returning) phase = MPhase.NotApproved
                        DevicePoll.SlowDown -> interval = (interval + 2).coerceAtMost(15)
                        DevicePoll.Denied -> { phase = MPhase.Denied; return@repeatOnLifecycle }
                        DevicePoll.Expired -> { phase = MPhase.Expired; return@repeatOnLifecycle }
                        is DevicePoll.Approved -> {
                            CineoAccount.saveToken(r.token)
                            CineoAccount.syncNow(context)
                            onDone()
                            return@repeatOnLifecycle
                        }
                    }
                    returning = false
                }
            }
        }
    }

    TvDialog(onDismiss = onDismiss, width = 440.dp) {
        Text("KONTO CINEO", style = Typo.Overline.copy(color = Ink.Accent))
        Spacer(Modifier.height(6.dp))
        Text("Zaloguj kontem Cineo", style = Typo.Headline)
        Spacer(Modifier.height(14.dp))
        when (phase) {
            MPhase.Starting -> PulseText("Łączę z serwerem…", color = Ink.AccentSoft)
            MPhase.Waiting -> {
                Text("Otworzyłem przeglądarkę. Zaloguj się na swoje konto Cineo i zatwierdź to urządzenie, potem wróć tutaj.", style = Typo.BodySecondary)
                Spacer(Modifier.height(10.dp))
                if (info != null) Text(info!!, style = Typo.Caption, color = Ink.Danger) else PulseText("Czekam na zatwierdzenie…", color = Ink.AccentSoft)
            }
            MPhase.NotApproved -> Text("Logowanie nie zostało jeszcze zatwierdzone. Zatwierdź urządzenie w przeglądarce albo spróbuj ponownie.", style = Typo.BodySecondary, color = Ink.Danger)
            MPhase.Denied -> Text("Odrzucono w przeglądarce. Możesz spróbować ponownie.", style = Typo.BodySecondary, color = Ink.Danger)
            MPhase.Expired -> Text("Kod wygasł. Spróbuj ponownie.", style = Typo.BodySecondary, color = Ink.Danger)
            MPhase.Failed -> Text(info ?: "Błąd połączenia.", style = Typo.BodySecondary, color = Ink.Danger)
        }
        Spacer(Modifier.height(18.dp))
        Row {
            if (phase == MPhase.Starting || phase == MPhase.Waiting) {
                if (phase == MPhase.Waiting && s != null) {
                    TvButton("Otwórz stronę", { openInBrowser(context, s.verificationUrl) }, kind = ButtonKind.Primary)
                    Spacer(Modifier.width(12.dp))
                }
                TvButton("Anuluj", onDismiss)
            } else {
                TvButton("Spróbuj ponownie", { attempt++ }, kind = ButtonKind.Primary)
                Spacer(Modifier.width(12.dp))
                TvButton("Anuluj", onDismiss)
            }
        }
        // the same code can be approved on a computer: handy when the phone's browser is not signed in
        if (phase == MPhase.Waiting && s != null) {
            Spacer(Modifier.height(12.dp))
            Text(mobileCodeHint(s.userCode, CineoAccount.serverUrl), style = Typo.Caption)
        }
    }
}

private fun Context.findLifecycleOwner(): LifecycleOwner? {
    var c: Context? = this
    while (c is android.content.ContextWrapper) { if (c is LifecycleOwner) return c; c = c.baseContext }
    return null
}

/** "lub wpisz kod ABCD12 na cineo-tv.pages.dev/link"; a debug build's emulator address becomes the computer's localhost. */
internal fun mobileCodeHint(userCode: String, serverUrl: String): String {
    val host = serverUrl.trimEnd('/').substringAfter("://").replace("10.0.2.2", "localhost")
    return "lub wpisz kod $userCode na $host/link"
}
