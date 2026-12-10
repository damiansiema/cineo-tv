package com.tvplayer.poc

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import com.tvplayer.poc.ui.SkeletonBox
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Panel
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.TvToggle
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.launch

private const val DEFAULT_REPO = "cineo-tv.pages.dev"

/**
 * Providers management. Two modes: full screen (opened from the sources screen; [onBack] set) and as the
 * "Providery" tab of the shell ([onBack] = null, [entryRequester] = the shell's entry point, inset by [startPadding]).
 */
@Composable
fun ProvidersScreen(
    onBack: (() -> Unit)? = null,
    entryRequester: FocusRequester? = null,
    startPadding: Dp = 56.dp,
    autoFocus: Boolean = onBack != null,
    onAutoFocused: () -> Unit = {},
    /** Opens TorBox management (files, add, delete). */
    onTorBox: () -> Unit = {},
) {
    // as a tab, Back is handled by the shell (it moves focus to the rail)
    BackHandler(enabled = onBack != null) { onBack?.invoke() }
    val appContext = LocalContext.current.applicationContext
    val paths = remember { ProviderPaths(appContext.filesDir) }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    // Initial focus must NOT land on the text field: it would pop up the on-screen keyboard that swallows the D-pad.
    val ownFocus = remember { FocusRequester() }
    val installFocus = entryRequester ?: ownFocus
    // full screen: focus "Zainstaluj" right away; as a tab the shell moves focus here when the user presses RIGHT on the rail
    val mobile = LocalMobile.current // phone / tablet: its own vertical touch layout (below)
    LaunchedEffect(Unit) { if (autoFocus) { if (!mobile) runCatching { installFocus.requestFocus() }; onAutoFocused() } }
    var providers by remember { mutableStateOf<List<ProviderInfo>?>(null) }
    var url by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // (isError, message)
    var busy by remember { mutableStateOf(false) }
    var repoCount by remember { mutableStateOf(ProviderManager.repos(paths).size) }
    var credsFor by remember { mutableStateOf<ProviderInfo?>(null) }   // open ⚙ dialog
    var confirmDelete by remember { mutableStateOf<ProviderInfo?>(null) }

    suspend fun refresh() {
        try { providers = ProviderManager.list(paths) }
        catch (t: Throwable) { status = true to ("Błąd listy dostawców: " + t.message) }
    }
    LaunchedEffect(Unit) { refresh() }
    // the Cineo account sync installed / switched off plugins: reload the list
    LaunchedEffect(CineoAccount.syncTick) { if (CineoAccount.syncTick > 0) refresh() }

    fun install(target: String = url) {
        if (busy || target.isBlank()) return
        busy = true; status = false to "Instalowanie…"
        scope.launch {
            status = try {
                val m = ProviderManager.install(paths, target)
                url = ""
                repoCount = ProviderManager.repos(paths).size
                false to m
            } catch (t: Throwable) { true to ("Błąd: " + (t.message ?: t.toString()).lines().first()) }
            refresh(); busy = false
        }
    }

    fun update() {
        if (busy) return
        busy = true; status = false to "Aktualizowanie…"
        scope.launch {
            status = try { false to ProviderManager.update(paths) }
            catch (t: Throwable) { true to ("Błąd: " + (t.message ?: t.toString()).lines().first()) }
            refresh(); busy = false
        }
    }

    if (mobile) LazyColumn(
        Modifier.fillMaxSize().background(Ink.Base),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    BackArrowButton(onBack)
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("Dostawcy", style = Typo.Title.copy(fontSize = 26.sp))
                    val l = providers
                    Text(
                        if (l == null) "Ładowanie…" else "${l.size} wykrytych  ·  ${l.count { it.enabled }} włączonych",
                        style = Typo.Caption,
                    )
                }
            }
        }
        item(key = "add") {
            Panel(Modifier.fillMaxWidth(), padding = 14.dp) {
                Text("DODAJ REPOZYTORIUM LUB DOSTAWCĘ (.PY)", style = Typo.Overline)
                Spacer(Modifier.height(10.dp))
                AppTextField(
                    value = url,
                    onValueChange = { url = it },
                    hint = "example.com  lub  https://…/provider.py",
                    modifier = Modifier.fillMaxWidth(),
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    onDone = { focusManager.clearFocus(); install() },
                )
                Spacer(Modifier.height(10.dp))
                TvButton("Zainstaluj", { focusManager.clearFocus(); install() }, Modifier.fillMaxWidth(), kind = ButtonKind.Primary, enabled = !busy)
                status?.let { (isErr, msg) ->
                    Spacer(Modifier.height(10.dp))
                    Text(msg, style = Typo.Caption, color = if (isErr) Ink.Danger else Ink.Success, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        item(key = "actions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TvButton("Zainstaluj domyślne repozytorium", { url = DEFAULT_REPO; install(DEFAULT_REPO) }, Modifier.fillMaxWidth(), compact = true, enabled = !busy)
                if (repoCount > 0) TvButton("Aktualizuj dostawców", ::update, Modifier.fillMaxWidth(), compact = true, enabled = !busy)
                TvButton(
                    "Sprawdź aktualizacje aplikacji (v${BuildConfig.VERSION_NAME})",
                    { Updater.check(manual = true) { status = false to it } },
                    Modifier.fillMaxWidth(), compact = true, enabled = !Updater.checking,
                )
            }
        }
        item(key = "torbox") {
            Column {
                Text("KONTA", style = Typo.Overline, modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
                CineoAccountCard(mobile = true)
                Spacer(Modifier.height(10.dp))
                TorBoxProviderCard(onTorBox, mobile = true)
            }
        }
        item(key = "title") { Text("WYKRYCI DOSTAWCY", style = Typo.Overline, modifier = Modifier.padding(top = 6.dp)) }
        val list = providers
        when {
            list == null -> items(3, key = { "skeleton-$it" }) { SkeletonBox(Modifier.fillMaxWidth().height(96.dp), radius = 16.dp) }
            list.isEmpty() -> item(key = "empty") {
                Panel(Modifier.fillMaxWidth(), padding = 16.dp) {
                    Text("Brak dostawców", style = Typo.Headline)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Aplikacja nie zawiera wbudowanych dostawców. Wpisz powyżej adres repozytorium (np. example.com) i wybierz „Zainstaluj”.",
                        style = Typo.BodySecondary,
                    )
                }
            }
            else -> items(list, key = { it.id }) { p ->
                PhoneProviderCard(
                    p,
                    onToggle = { on ->
                        scope.launch {
                            try { ProviderManager.setEnabled(paths, p.id, on) }
                            catch (t: Throwable) { status = true to ("Błąd: " + t.message) }
                            refresh()
                        }
                    },
                    onConfig = { credsFor = p },
                    onDelete = { confirmDelete = p },
                )
            }
        }
    } else Column(Modifier.fillMaxSize().background(Ink.Base).padding(start = startPadding, end = 48.dp, top = 28.dp, bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Dostawcy", style = Typo.Title)
                val l = providers
                Text(
                    if (l == null) "Ładowanie…" else "${l.size} wykrytych  ·  ${l.count { it.enabled }} włączonych",
                    style = Typo.BodySecondary,
                )
            }
            TvButton("Sprawdź aktualizacje (v${BuildConfig.VERSION_NAME})", {
                Updater.check(manual = true) { status = false to it }
            }, compact = true, enabled = !Updater.checking)
        }
        Spacer(Modifier.height(14.dp))

        Panel(Modifier.fillMaxWidth(), padding = 16.dp) {
            Text("DODAJ REPOZYTORIUM LUB DOSTAWCĘ (.PY)", style = Typo.Overline)
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(
                    value = url,
                    onValueChange = { url = it },
                    hint = "example.com  lub  https://…/provider.py",
                    modifier = Modifier.weight(1f),
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                    leaveHorizontally = true,
                    onDone = { focusManager.moveFocus(FocusDirection.Right) },
                )
                Spacer(Modifier.width(16.dp))
                TvButton("Zainstaluj", { install() }, Modifier.focusRequester(installFocus), kind = ButtonKind.Primary, enabled = !busy)
            }
            status?.let { (isErr, msg) ->
                Spacer(Modifier.height(10.dp))
                Text(msg, style = Typo.Caption, color = if (isErr) Ink.Danger else Ink.Success, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Zainstaluj domyślne repozytorium", {
                url = DEFAULT_REPO
                install(DEFAULT_REPO)
            }, enabled = !busy)
            if (repoCount > 0) {
                TvButton("Aktualizuj dostawców", ::update, enabled = !busy)
            }
        }

        Spacer(Modifier.height(14.dp))
        CineoAccountCard(mobile = false)
        Spacer(Modifier.height(10.dp))
        TorBoxProviderCard(onTorBox, mobile = false)

        Spacer(Modifier.height(16.dp))
        Text("WYKRYCI DOSTAWCY", style = Typo.Overline)
        Spacer(Modifier.height(10.dp))
        val list = providers
        if (list != null && list.isEmpty()) {
            Panel(Modifier.fillMaxWidth(), padding = 20.dp) {
                Text("Brak dostawców", style = Typo.Headline)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Aplikacja nie zawiera wbudowanych dostawców. Wpisz powyżej adres repozytorium (np. example.com) i wybierz „Zainstaluj”.",
                    style = Typo.BodySecondary,
                )
            }
        } else if (list == null) Column(Modifier.fillMaxWidth().padding(6.dp)) {
            repeat(3) {
                SkeletonBox(Modifier.fillMaxWidth().height(72.dp), radius = 16.dp)
                Spacer(Modifier.height(8.dp))
            }
        } else LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 6.dp, horizontal = 6.dp),
        ) {
            items(list, key = { it.id }) { p ->
                ProviderRow(
                    p,
                    onToggle = { on ->
                        scope.launch {
                            try { ProviderManager.setEnabled(paths, p.id, on) }
                            catch (t: Throwable) { status = true to ("Błąd: " + t.message) }
                            refresh()
                        }
                    },
                    onConfig = { credsFor = p },
                    onDelete = { confirmDelete = p },
                )
            }
        }
    }

    credsFor?.let { p ->
        CredentialsDialog(
            provider = p,
            paths = paths,
            onDismiss = { credsFor = null },
            onSaved = { msg -> status = false to msg; credsFor = null },
            onError = { msg -> status = true to msg },
        )
    }
    confirmDelete?.let { p ->
        ConfirmDeleteDialog(
            p,
            onCancel = { confirmDelete = null },
            onConfirm = {
                confirmDelete = null
                scope.launch {
                    try { ProviderManager.delete(paths, p.filename); status = false to "Usunięto ${p.filename}" }
                    catch (t: Throwable) { status = true to ("Błąd: " + t.message) }
                    refresh()
                    if (!mobile) runCatching { installFocus.requestFocus() } // the focused row is gone
                }
            },
        )
    }
}

/**
 * Fixed control columns (⚙ | Usuń | switch) so each control always sits in the same column and D-pad up/down is
 * predictable; the switch is the right-most one so moving down from the header never lands on "Usuń".
 */
@Composable
private fun ProviderRow(p: ProviderInfo, onToggle: (Boolean) -> Unit, onConfig: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(Ink.Surface, RoundedCornerShape(14.dp))
            .border(BorderStroke(1.dp, Ink.Border), RoundedCornerShape(14.dp))
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name.removeSuffix("_provider"), style = Typo.Headline.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (p.type == "builtin") "Wbudowany" else "Zewnętrzny  ·  ${p.filename}",
                style = Typo.Caption,
            )
        }
        Text(
            if (p.enabled) "Włączony" else "Wyłączony",
            style = Typo.Caption,
            color = if (p.enabled) Ink.Success else Ink.TextTertiary,
            modifier = Modifier.width(96.dp),
        )
        Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
            if (p.requiresConfig) TvButton("⚙", onConfig, compact = true)
        }
        Box(Modifier.width(104.dp), contentAlignment = Alignment.Center) {
            if (p.type == "external") TvButton("Usuń", onDelete, kind = ButtonKind.Danger, compact = true)
        }
        Box(Modifier.width(76.dp), contentAlignment = Alignment.CenterEnd) {
            TvToggle(p.enabled, onToggle)
        }
    }
}

/** Phone / tablet: one card per provider: name and kind, the on / off switch, and "Konfiguracja" / "Usuń" below. */
@Composable
private fun PhoneProviderCard(p: ProviderInfo, onToggle: (Boolean) -> Unit, onConfig: () -> Unit, onDelete: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Ink.Surface, RoundedCornerShape(16.dp))
            .border(BorderStroke(1.dp, Ink.Border), RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.name.removeSuffix("_provider"), style = Typo.Headline.copy(fontSize = 17.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (p.type == "builtin") "Wbudowany" else "Zewnętrzny  ·  ${p.filename}",
                    style = Typo.Caption.copy(fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (p.enabled) "Włączony" else "Wyłączony",
                    style = Typo.Caption.copy(fontSize = 12.sp),
                    color = if (p.enabled) Ink.Success else Ink.TextTertiary,
                )
            }
            TvToggle(p.enabled, onToggle)
        }
        if (p.requiresConfig || p.type == "external") {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (p.requiresConfig) TvButton("⚙  Konfiguracja", onConfig, compact = true)
                if (p.type == "external") TvButton("Usuń", onDelete, kind = ButtonKind.Danger, compact = true)
            }
        }
    }
}

@Composable
private fun ConfirmDeleteDialog(p: ProviderInfo, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { cancelFocus.requestFocus() } }
    TvDialog(onDismiss = onCancel, width = 540.dp) {
        Text("Usunąć dostawcę?", style = Typo.Headline)
        Spacer(Modifier.height(8.dp))
        Text("${p.filename} zostanie usunięty z urządzenia. Tej operacji nie można cofnąć.", style = Typo.BodySecondary)
        Spacer(Modifier.height(24.dp))
        Row {
            TvButton("Anuluj", onCancel, Modifier.focusRequester(cancelFocus), kind = ButtonKind.Primary)
            Spacer(Modifier.width(12.dp))
            TvButton("Usuń", onConfirm, kind = ButtonKind.Danger)
        }
    }
}

@Composable
private fun CredentialsDialog(
    provider: ProviderInfo,
    paths: ProviderPaths,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordSet by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf("") }
    val loginFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    var viaPhone by remember { mutableStateOf(false) }
    val mobile = LocalMobile.current

    fun save() {
        if (saving) return
        saving = true
        scope.launch {
            try {
                ProviderManager.saveCredentials(paths, provider.id, login.trim(), password)
                onSaved("Zapisano dane logowania: ${provider.name.removeSuffix("_provider")}")
            } catch (t: Throwable) {
                saving = false
                onError("Błąd zapisu: " + (t.message ?: t.toString()).lines().first())
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            val c = ProviderManager.getCredentials(paths, provider.id)
            login = c.login
            passwordSet = c.passwordSet
        } catch (t: Throwable) { info = "Błąd odczytu: " + (t.message ?: t.toString()) }
        runCatching { loginFocus.requestFocus() }
    }

    if (viaPhone) {
        // the same login + password, typed on the phone: saved as soon as they arrive
        PhoneLoginDialog(
            overline = "DOSTAWCA  ·  ${provider.name.removeSuffix("_provider").uppercase()}",
            title = "Zaloguj się telefonem",
            fields = listOf(LinkField("login", "Login"), LinkField("password", "Hasło", secret = true)),
            onResult = { v ->
                login = v["login"].orEmpty().ifBlank { login }
                password = v["password"].orEmpty()
                save()
            },
            onDismiss = { viaPhone = false },
            onManual = { viaPhone = false },
            status = if (saving) "Zapisuję…" else null,
        )
        return
    }

    TvDialog(onDismiss = onDismiss) {
        Text("Konfiguracja", style = Typo.Overline)
        Spacer(Modifier.height(6.dp))
        Text(provider.name.removeSuffix("_provider"), style = Typo.Headline)
        Spacer(Modifier.height(4.dp))
        Text("Dane logowania są zapisywane lokalnie na tym urządzeniu.", style = Typo.Caption)
        Spacer(Modifier.height(20.dp))

        AppTextField(
            value = login, onValueChange = { login = it }, hint = "Login",
            modifier = Modifier.fillMaxWidth().focusRequester(loginFocus),
            keyboardType = KeyboardType.Text, imeAction = ImeAction.Next, // Next -> password (default: focus down)
        )
        Spacer(Modifier.height(12.dp))
        AppTextField(
            value = password, onValueChange = { password = it },
            hint = if (passwordSet) "Hasło (pozostaw puste, by nie zmieniać)" else "Hasło",
            modifier = Modifier.fillMaxWidth(),
            secret = true, imeAction = ImeAction.Done,
            onDone = { runCatching { saveFocus.requestFocus() } }, // IME "Done" -> "Zapisz" (not the geometrically nearest button)
        )
        if (info.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(info, style = Typo.Caption, color = Ink.Danger)
        }
        Spacer(Modifier.height(24.dp))
        Row {
            TvButton("Zapisz", ::save, Modifier.focusRequester(saveFocus), kind = ButtonKind.Primary, enabled = !saving)
            Spacer(Modifier.width(12.dp))
            if (!mobile) {
                TvButton("Zaloguj telefonem", { viaPhone = true })
                Spacer(Modifier.width(12.dp))
            }
            TvButton("Anuluj", onDismiss)
        }
    }
}
