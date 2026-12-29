package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Panel
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.launch

/** "Moje pliki TorBox": what is on the user's own TorBox account, playable in the Cineo player. */
@Composable
fun TorBoxScreen(onBack: () -> Unit, onPlay: (StreamSource) -> Unit) {
    // part of Settings: keeps the orange focus look
    androidx.compose.runtime.CompositionLocalProvider(com.tvplayer.poc.ui.LocalAccentFocus provides true) { TorBoxScreenContent(onBack, onPlay) }
}

@Composable
private fun TorBoxScreenContent(onBack: () -> Unit, onPlay: (StreamSource) -> Unit) {
    BackHandler(onBack = onBack)
    val mobile = LocalMobile.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val firstFocus = remember { FocusRequester() }

    var entries by remember { mutableStateOf<List<TorBoxItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val editKey = TorBox.apiKey.isBlank()
    var login by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<TorBoxItem?>(null) }
    var link by remember { mutableStateOf("") }
    var info by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        if (TorBox.apiKey.isBlank()) return
        scope.launch {
            busy = true
            error = null
            try { entries = TorBox.list() } catch (t: Throwable) { error = t.safeMessage("Błąd połączenia z TorBox.") }
            busy = false
        }
    }

    fun play(item: TorBoxItem, file: TorBoxFile) {
        scope.launch {
            busy = true
            error = null
            try {
                val url = TorBox.link(item, file)
                onPlay(
                    StreamSource(
                        title = file.name.substringBeforeLast('.'),
                        url = url,
                        quality = qualityFromName(file.name),
                        headers = emptyMap(),
                        host = "TorBox",
                        provider = "TorBox",
                    )
                )
            } catch (t: Throwable) { error = t.safeMessage("Nie udało się pobrać linku.") }
            busy = false
        }
    }

    LaunchedEffect(TorBox.apiKey) {
        refresh()
        if (TorBox.apiKey.isNotBlank()) runCatching { TorBox.me() }
        if (!mobile) { androidx.compose.runtime.withFrameNanos { }; runCatching { firstFocus.requestFocus() } }
    }
    if (login) TorBoxLoginDialog(onDismiss = { login = false }, onDone = { login = false })

    LazyColumn(
        Modifier.fillMaxSize().background(Ink.Base),
        contentPadding = if (mobile) PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp)
        else PaddingValues(start = 56.dp, end = 48.dp, top = 28.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (mobile) {
                    BackArrowButton(onBack)
                    Spacer(Modifier.width(12.dp))
                }
                TorBoxBadge(if (mobile) 40.dp else 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("TorBox", style = if (mobile) Typo.Title.copy(fontSize = 26.sp) else Typo.Title)
                    val a = TorBox.account
                    Text(
                        when {
                            TorBox.apiKey.isBlank() -> "Nie zalogowano"
                            a != null -> listOf(a.email, a.plan.takeIf { it.isNotBlank() }?.let { "plan $it" }, a.expires.takeIf { it.isNotBlank() }?.let { "do $it" })
                                .filterNotNull().filter { it.isNotBlank() }.joinToString("  ·  ")
                            else -> "Zalogowano"
                        },
                        style = if (mobile) Typo.Caption else Typo.BodySecondary,
                        color = if (TorBox.apiKey.isBlank()) Ink.TextSecondary else Ink.Success,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (TorBox.apiKey.isNotBlank()) {
                    TvButton("Odśwież", { if (!busy) refresh() }, Modifier.focusRequester(firstFocus), compact = true)
                    Spacer(Modifier.width(8.dp))
                    TvButton("Wyloguj", { TorBox.logout(); entries = null }, kind = ButtonKind.Danger, compact = true)
                }
            }
        }

        if (editKey) item(key = "login") {
            Panel(Modifier.fillMaxWidth(), padding = if (mobile) 14.dp else 20.dp) {
                Text("Zaloguj się do TorBox", style = Typo.Headline)
                Spacer(Modifier.height(6.dp))
                Text("Twoje pliki z TorBox pojawią się tutaj i na liście źródeł filmów.", style = Typo.BodySecondary)
                Spacer(Modifier.height(16.dp))
                TvButton("Zaloguj", { login = true }, Modifier.focusRequester(firstFocus), kind = ButtonKind.Primary)
            }
        }

        if (!editKey && TorBox.apiKey.isNotBlank()) item(key = "add") {
            Panel(Modifier.fillMaxWidth(), padding = if (mobile) 14.dp else 16.dp) {
                Text("DODAJ DO TORBOX", style = Typo.Overline)
                Spacer(Modifier.height(10.dp))
                fun add() {
                    focusManager.clearFocus()
                    val l = link.trim()
                    if (l.isEmpty()) return
                    scope.launch {
                        busy = true
                        error = null
                        try { TorBox.add(l); link = ""; info = "Dodano. Pobieranie widać poniżej."; entries = TorBox.list() }
                        catch (t: Throwable) { error = t.safeMessage("Nie udało się dodać.") }
                        busy = false
                    }
                }
                if (mobile) {
                    AppTextField(link, { link = it }, "Link magnet lub https://…", Modifier.fillMaxWidth(),
                        keyboardType = KeyboardType.Uri, onDone = { add() })
                    Spacer(Modifier.height(10.dp))
                    TvButton("Dodaj", { if (!busy) add() }, Modifier.fillMaxWidth(), kind = ButtonKind.Primary)
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    AppTextField(link, { link = it }, "Link magnet lub https://…", Modifier.weight(1f),
                        keyboardType = KeyboardType.Uri, leaveHorizontally = true, onDone = { focusManager.moveFocus(FocusDirection.Right) })
                    Spacer(Modifier.width(16.dp))
                    TvButton("Dodaj", { if (!busy) add() }, kind = ButtonKind.Primary)
                }
                info?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, style = Typo.Caption, color = Ink.Success)
                }
            }
        }

        if (!editKey && TorBox.apiKey.isNotBlank()) item(key = "title") {
            Text("MOJE PLIKI", style = Typo.Overline, modifier = Modifier.padding(top = 4.dp))
        }

        error?.let { e ->
            item(key = "error") { Text(e, style = Typo.Caption, color = Ink.Danger, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }

        val list = entries
        when {
            editKey || TorBox.apiKey.isBlank() -> Unit
            list == null -> items(3, key = { "sk-$it" }) { SkeletonBox(Modifier.fillMaxWidth().height(88.dp), radius = 16.dp) }
            list.isEmpty() -> item(key = "empty") {
                Panel(Modifier.fillMaxWidth(), padding = 16.dp) {
                    Text("Brak plików", style = Typo.Headline)
                    Spacer(Modifier.height(6.dp))
                    Text("Na Twoim koncie TorBox nie ma jeszcze żadnych pobrań. Dodaj je na torbox.app i wybierz „Odśwież”.", style = Typo.BodySecondary)
                }
            }
            else -> items(list, key = { "${it.kind}-${it.id}" }) { item ->
                TorBoxItemCard(item, mobile, busy, onPlay = { f -> play(item, f) }, onDelete = { confirmDelete = item })
            }
        }
    }

    confirmDelete?.let { item ->
        val cancelFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
        TvDialog(onDismiss = { confirmDelete = null }, width = 540.dp) {
            Text("Usunąć z TorBox?", style = Typo.Headline)
            Spacer(Modifier.height(8.dp))
            Text("„${item.name}” zostanie usunięty z Twojego konta TorBox. Tej operacji nie można cofnąć.", style = Typo.BodySecondary)
            Spacer(Modifier.height(24.dp))
            Row {
                TvButton("Anuluj", { confirmDelete = null }, Modifier.focusRequester(cancelFocus), kind = ButtonKind.Primary)
                Spacer(Modifier.width(12.dp))
                TvButton("Usuń", {
                    confirmDelete = null
                    scope.launch {
                        busy = true
                        try { TorBox.delete(item); entries = entries?.filterNot { it.kind == item.kind && it.id == item.id } }
                        catch (t: Throwable) { error = t.safeMessage("Nie udało się usunąć.") }
                        busy = false
                        // the deleted card (and its focused button) is gone: put focus back on top
                        if (!mobile) { androidx.compose.runtime.withFrameNanos { }; runCatching { firstFocus.requestFocus() } }
                    }
                }, kind = ButtonKind.Danger)
            }
        }
    }
}

@Composable
private fun TorBoxItemCard(item: TorBoxItem, mobile: Boolean, busy: Boolean, onPlay: (TorBoxFile) -> Unit, onDelete: () -> Unit) {
    Panel(Modifier.fillMaxWidth(), padding = if (mobile) 14.dp else 18.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.name, style = Typo.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                val status = if (item.ready) "gotowe" else "${item.state.ifBlank { "pobieranie" }} ${(item.progress * 100).toInt()}%"
                Text(
                    "${if (item.kind == TorBoxItem.Kind.TORRENT) "Torrent" else "Link"}  ·  ${humanSize(item.size)}  ·  $status",
                    style = Typo.Caption,
                    color = if (item.ready) Ink.Success else Ink.TextSecondary,
                )
            }
        }
        if (!item.ready) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Ink.Border)) {
                Box(Modifier.fillMaxWidth(item.progress).height(4.dp).background(Ink.Accent))
            }
        }
        val videos = item.videos
        if (item.ready && videos.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                videos.forEach { f ->
                    val q = qualityFromName(f.name)
                    TvButton(
                        "▶  ${f.name}  ·  ${humanSize(f.size)}${if (q.isNotEmpty()) "  ·  $q" else ""}",
                        { if (!busy) onPlay(f) },
                        Modifier.fillMaxWidth(),
                        compact = true,
                    )
                }
            }
        } else if (item.ready) {
            Spacer(Modifier.height(6.dp))
            Text("Brak plików wideo do odtworzenia.", style = Typo.Caption, color = Ink.TextTertiary)
        }
        // "Usuń" under the files (not in the corner): Up / Down reaches every button of the card in order,
        // and it never gets disabled while focused
        Spacer(Modifier.height(10.dp))
        TvButton("Usuń z TorBox", { if (!busy) onDelete() }, kind = ButtonKind.Danger, compact = true)
    }
}

/** The TorBox mark: "TB" on the Cineo orange gradient (the app's accent, not TorBox's own logo). */
@Composable
fun TorBoxBadge(size: androidx.compose.ui.unit.Dp) {
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 3.6f)).background(com.tvplayer.poc.ui.BrandBrush),
        contentAlignment = Alignment.Center,
    ) {
        Text("TB", style = Typo.Label.copy(fontSize = (size.value * 0.36f).sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = Ink.Base)
    }
}

/**
 * Signing in to TorBox: on a TV the QR code (the key is typed on the phone), or the key typed with the remote;
 * on a phone / tablet straight to the field. The key is checked with TorBox before it is saved.
 */
@Composable
fun TorBoxLoginDialog(onDismiss: () -> Unit, onDone: () -> Unit) {
    val mobile = LocalMobile.current
    val scope = rememberCoroutineScope()
    var manual by remember { mutableStateOf(mobile) }
    var key by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }

    fun check(k: String) {
        if (k.isBlank() || checking) return
        checking = true
        status = "Sprawdzam klucz…"
        statusError = false
        scope.launch {
            try {
                TorBox.validate(k)
                TorBox.saveKey(k)
                runCatching { TorBox.me() }
                onDone()
            } catch (t: Throwable) {
                status = t.safeMessage("Nie udało się zalogować.")
                statusError = true
                attempt++ // a fresh QR link for another try
            }
            checking = false
        }
    }

    if (!manual) {
        PhoneLoginDialog(
            overline = "DOSTAWCA  ·  TORBOX",
            title = "Zaloguj się telefonem",
            fields = listOf(LinkField("key", "Klucz API TorBox", secret = true, hint = "wklej klucz z torbox.app")),
            helpUrl = "https://torbox.app/settings",
            onResult = { check(it["key"].orEmpty()) },
            onDismiss = onDismiss,
            onManual = { manual = true; status = null },
            attempt = attempt,
            status = status,
            statusError = statusError,
        )
    } else {
        val field = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
        TvDialog(onDismiss = onDismiss, width = 620.dp) {
            Text("DOSTAWCA  ·  TORBOX", style = Typo.Overline.copy(color = Ink.Accent))
            Spacer(Modifier.height(6.dp))
            Text("Klucz API", style = Typo.Headline)
            Spacer(Modifier.height(4.dp))
            Text("torbox.app → Settings → API Key. Klucz zostaje tylko na tym urządzeniu.", style = Typo.Caption)
            Spacer(Modifier.height(18.dp))
            AppTextField(
                value = key, onValueChange = { key = it }, hint = "Klucz API",
                modifier = Modifier.fillMaxWidth().focusRequester(field),
                secret = true, imeAction = ImeAction.Done, onDone = { check(key) },
            )
            status?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, style = Typo.Caption, color = if (statusError) Ink.Danger else Ink.Success)
            }
            Spacer(Modifier.height(22.dp))
            Row {
                TvButton("Zaloguj", { check(key) }, kind = ButtonKind.Primary, enabled = !checking)
                Spacer(Modifier.width(12.dp))
                if (!mobile) {
                    TvButton("Kod QR", { manual = false; status = null })
                    Spacer(Modifier.width(12.dp))
                }
                TvButton("Anuluj", onDismiss)
            }
        }
    }
}

/** TorBox on the Providers screen: status, "Zaloguj" / "Zarządzaj" / "Wyloguj". */
@Composable
fun TorBoxProviderCard(onManage: () -> Unit, mobile: Boolean, modifier: Modifier = Modifier) {
    var login by remember { mutableStateOf(false) }
    val signedIn = TorBox.apiKey.isNotBlank()
    LaunchedEffect(signedIn) { if (signedIn && TorBox.account == null) runCatching { TorBox.me() } }
    if (login) TorBoxLoginDialog(onDismiss = { login = false }, onDone = { login = false })
    Panel(modifier.fillMaxWidth(), padding = if (mobile) 14.dp else 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TorBoxBadge(if (mobile) 40.dp else 44.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("TorBox", style = Typo.Headline)
                val a = TorBox.account
                Text(
                    when {
                        !signedIn -> "Twoja chmura — pliki z konta jako źródła. Zaloguj się kodem QR."
                        a != null -> "✓ ${a.email}" + (a.plan.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: "")
                        else -> "✓ Zalogowano"
                    },
                    style = Typo.Caption,
                    color = if (signedIn) Ink.Success else Ink.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            if (!mobile) {
                if (signedIn) {
                    TvButton("Zarządzaj", onManage, kind = ButtonKind.Primary, compact = true)
                    Spacer(Modifier.width(8.dp))
                    TvButton("Wyloguj", { TorBox.logout() }, kind = ButtonKind.Danger, compact = true)
                } else TvButton("Zaloguj", { login = true }, kind = ButtonKind.Primary, compact = true)
            }
        }
        if (mobile) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (signedIn) {
                    TvButton("Zarządzaj", onManage, Modifier.weight(1f), kind = ButtonKind.Primary, compact = true)
                    TvButton("Wyloguj", { TorBox.logout() }, kind = ButtonKind.Danger, compact = true)
                } else TvButton("Zaloguj", { login = true }, Modifier.weight(1f), kind = ButtonKind.Primary, compact = true)
            }
        }
    }
}
