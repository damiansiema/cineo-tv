package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.BrandBrush
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val DEFAULT_REPO = "cineo-tv.pages.dev"
private const val SETTINGS_SITE = "cineo-tv.pages.dev/dostawcy"
private const val SETTINGS_HOST = "cineo-tv.pages.dev"

// Mockup (design/ustawienia): 1280x720 px = 960x540 dp, so dp = px x 0.75.
private val CardShape = RoundedCornerShape(16.dp)
private val BtnShape = RoundedCornerShape(10.5.dp)
private val SmallBtnShape = RoundedCornerShape(9.dp)
private val RowShape = RoundedCornerShape(10.5.dp)
private val Overline = Color(0xFF8E93A1)

/**
 * The "Ustawienia" tab (and the full-screen version opened from the sources screen when [onBack] is set): Cineo account,
 * TorBox, the app version / update check, and the providers list with a switch per provider. Phone / tablet: the same
 * elements in one column.
 */
@Composable
fun SettingsScreen(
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
    val context = LocalContext.current
    val appContext = context.applicationContext
    val paths = remember { ProviderPaths(appContext.filesDir) }
    val scope = rememberCoroutineScope()
    val mobile = LocalMobile.current
    val ownFocus = remember { FocusRequester() }
    val firstFocus = entryRequester ?: ownFocus
    LaunchedEffect(Unit) { if (autoFocus) { if (!mobile) runCatching { firstFocus.requestFocus() }; onAutoFocused() } }

    var providers by remember { mutableStateOf<List<ProviderInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }            // install / update of the default repository
    var repoCount by remember { mutableStateOf(ProviderManager.repos(paths).size) }
    var repoNote by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // (isError, message) under the repository buttons
    var appNote by remember { mutableStateOf<String?>(null) }
    var listNote by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // switch could not be saved, etc.
    var credsFor by remember { mutableStateOf<ProviderRow?>(null) }
    val overrides = remember { mutableStateMapOf<String, Boolean>() } // file name -> switch position while a change is in flight
    val inFlight = remember { mutableStateMapOf<String, Boolean>() }

    val signedIn = CineoAccount.signedIn
    val view = CineoAccount.view

    suspend fun refresh() {
        try { providers = ProviderManager.list(paths) }
        catch (t: Throwable) { listNote = true to ("Błąd listy dostawców: " + t.safeMessage()) }
    }
    LaunchedEffect(Unit) { refresh() }
    // the account sync installed / switched off plugins: reload the list
    LaunchedEffect(CineoAccount.syncTick) { if (CineoAccount.syncTick > 0) refresh() }
    // opening Settings while signed in: refresh from the account (at most once a minute)
    LaunchedEffect(Unit) { CineoAccount.syncIfStale(appContext) }
    LaunchedEffect(listNote) { if (listNote != null) { delay(6000); listNote = null } }

    val rows: List<ProviderRow>? = remember(providers, signedIn, view, overrides.toMap()) {
        providers?.let { l -> buildProviderRows(l, signedIn, view).map { r -> overrides[r.filename]?.let { r.copy(enabled = it) } ?: r } }
    }

    fun toggle(row: ProviderRow, on: Boolean) {
        if (inFlight[row.filename] == true) return
        inFlight[row.filename] = true
        overrides[row.filename] = on // the switch moves at once; it moves back if the change cannot be saved
        scope.launch {
            var failure: String? = null
            try {
                if (row.localId != null) ProviderManager.setEnabled(paths, row.localId, on)
                val accountId = row.accountId
                if (signedIn && accountId != null) {
                    val r = CineoAccount.setProviderOnAccount(accountId, on)
                    if (r != ToggleResult.Ok) {
                        if (row.localId != null) runCatching { ProviderManager.setEnabled(paths, row.localId, !on) } // undo the local change
                        failure = toggleFailureMessage(r)
                        if (r == ToggleResult.NotOnAccount) CineoAccount.syncNow(appContext, manual = false)
                    } else if (on && row.localId == null) {
                        CineoAccount.noteToggled(accountId, row.filename, row.name, on)
                        CineoAccount.syncNow(appContext, manual = false) // the plugin file is not on this device yet
                    } else CineoAccount.noteToggled(accountId, row.filename, row.name, on)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                failure = "Nie udało się zmienić: " + t.safeMessage()
            }
            if (failure != null) listNote = true to failure
            refresh()
            overrides.remove(row.filename)
            inFlight.remove(row.filename)
        }
    }

    fun installDefault() {
        if (busy) return
        busy = true; repoNote = false to "Instalowanie…"
        scope.launch {
            repoNote = try {
                val m = ProviderManager.install(paths, DEFAULT_REPO)
                repoCount = ProviderManager.repos(paths).size
                false to m
            } catch (t: Throwable) { true to ("Błąd: " + t.safeMessage()) }
            refresh(); busy = false
        }
    }

    fun updateProviders() {
        if (busy) return
        busy = true; repoNote = false to "Aktualizowanie…"
        scope.launch {
            repoNote = try { false to ProviderManager.update(paths) }
            catch (t: Throwable) { true to ("Błąd: " + t.safeMessage()) }
            refresh(); busy = false
        }
    }

    val subtitle = settingsSubtitle(signedIn, rows)
    val content = SettingsActions(
        signedIn = signedIn,
        rows = rows,
        firstFocus = firstFocus,
        repoCount = repoCount,
        busy = busy,
        repoNote = repoNote,
        appNote = appNote,
        listNote = listNote,
        onToggle = ::toggle,
        onConfig = { credsFor = it },
        onInstallDefault = ::installDefault,
        onUpdateProviders = ::updateProviders,
        onCheckUpdate = { Updater.check(manual = true) { appNote = it } },
        onTorBox = onTorBox,
    )

    if (mobile) SettingsPhone(subtitle, content, onBack, Modifier.fillMaxSize())
    else SettingsTv(subtitle, content, startPadding, Modifier.fillMaxSize())

    credsFor?.let { r ->
        val info = providers?.firstOrNull { it.filename == r.filename }
        if (info != null) CredentialsDialog(
            provider = info,
            paths = paths,
            onDismiss = { credsFor = null },
            onSaved = { msg -> listNote = false to msg; credsFor = null },
            onError = { msg -> listNote = true to msg },
        ) else credsFor = null
    }
}

/** Everything the layouts need, so that the TV and the phone variants show exactly the same elements. */
private class SettingsActions(
    val signedIn: Boolean,
    val rows: List<ProviderRow>?,
    val firstFocus: FocusRequester,
    val repoCount: Int,
    val busy: Boolean,
    val repoNote: Pair<Boolean, String>?,
    val appNote: String?,
    val listNote: Pair<Boolean, String>?,
    val onToggle: (ProviderRow, Boolean) -> Unit,
    val onConfig: (ProviderRow) -> Unit,
    val onInstallDefault: () -> Unit,
    val onUpdateProviders: () -> Unit,
    val onCheckUpdate: () -> Unit,
    val onTorBox: () -> Unit,
)

// ---------------------------------------------------------------------------------------------------------------
// layouts
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun SettingsTv(subtitle: String, a: SettingsActions, startPadding: Dp, modifier: Modifier) {
    Column(modifier.background(Ink.Base).padding(start = startPadding, end = 42.dp, top = 27.dp, bottom = 24.dp)) {
        Text("Ustawienia", style = Typo.Title.copy(fontSize = 32.sp, letterSpacing = (-0.3).sp, lineHeight = 37.sp))
        Text(subtitle, style = Typo.BodySecondary.copy(fontSize = 16.sp, lineHeight = 20.sp), modifier = Modifier.padding(top = 1.5.dp))
        Row(Modifier.padding(top = 15.dp).fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Cards are as tall as their content needs (so a bigger font scale / lower density never clips a button) and
            // only the spare height is shared out, so the column still ends level with the providers panel.
            // If the content is still taller than the screen allows (huge font scale), the column scrolls instead of
            // running over the bar below.
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.width(345.dp).fillMaxHeight()) {
                val available = maxHeight
                Box(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    FlexColumn(10.5.dp, listOf(1.25f, 1.1f, 0.8f), Modifier.fillMaxWidth().heightIn(min = available)) {
                        AccountCard(a)
                        TorBoxCard(a)
                        AppCard(a)
                    }
                }
            }
            ProvidersPanel(a, Modifier.weight(1f).fillMaxHeight())
        }
        Spacer(Modifier.height(10.5.dp))
        InfoBar(a.signedIn)
    }
}

/**
 * Column whose children get their natural (intrinsic) height; spare height is shared between them by [weights].
 * When the content is taller than the space, nothing is squeezed: the children keep their natural height.
 */
@Composable
private fun FlexColumn(gap: Dp, weights: List<Float>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, modifier) { measurables, c ->
        val w = c.maxWidth
        val gapPx = gap.roundToPx()
        val natural = measurables.map { it.maxIntrinsicHeight(w) }
        val total = natural.sum() + gapPx * (measurables.size - 1).coerceAtLeast(0)
        val target = if (c.hasBoundedHeight) c.maxHeight else c.minHeight
        val extra = (target - total).coerceAtLeast(0)
        val sumW = weights.take(measurables.size).sum().takeIf { it > 0f } ?: 1f
        val heights = measurables.indices.map { natural[it] + (extra * (weights.getOrElse(it) { 1f } / sumW)).toInt() }
        val placeables = measurables.mapIndexed { i, m -> m.measure(androidx.compose.ui.unit.Constraints.fixed(w, heights[i])) }
        val height = heights.sum() + gapPx * (measurables.size - 1).coerceAtLeast(0)
        layout(w, height) {
            var y = 0
            placeables.forEach { it.placeRelative(0, y); y += it.height + gapPx }
        }
    }
}

@Composable
private fun SettingsPhone(subtitle: String, a: SettingsActions, onBack: (() -> Unit)?, modifier: Modifier) {
    LazyColumn(
        modifier.background(Ink.Base),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) { BackArrowButton(onBack); Spacer(Modifier.width(12.dp)) }
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text("Ustawienia", style = Typo.Title.copy(fontSize = 26.sp))
                    Text(subtitle, style = Typo.Caption)
                }
            }
        }
        item(key = "account") { AccountCard(a) }
        item(key = "torbox") { TorBoxCard(a) }
        item(key = "app") { AppCard(a) }
        item(key = "bar") { InfoBar(a.signedIn) }
        if (!a.signedIn) item(key = "repo") { RepoButtons(a) }
        item(key = "title") {
            Text(if (a.signedIn) "AKTYWNI DOSTAWCY" else "WYKRYCI DOSTAWCY", style = Typo.Overline.copy(color = Overline), modifier = Modifier.padding(top = 6.dp))
        }
        a.listNote?.let { (isErr, msg) -> item(key = "note") { Text(msg, style = Typo.Caption, color = if (isErr) Ink.Danger else Ink.Success) } }
        val rows = a.rows
        when {
            rows == null -> item(key = "loading") { Text("Ładowanie…", style = Typo.Caption) }
            rows.isEmpty() -> item(key = "empty") { EmptyList(a.signedIn) }
            else -> items(rows, key = { it.filename }) { r -> ProviderRowItem(r, { a.onToggle(r, it) }, { a.onConfig(r) }) }
        }
    }
}

@Composable
private fun ProvidersPanel(a: SettingsActions, modifier: Modifier) {
    Column(modifier.background(Ink.Surface, CardShape).border(1.dp, Ink.Border, CardShape).padding(16.dp)) {
        if (!a.signedIn) {
            RepoButtons(a)
            a.repoNote?.let { (isErr, msg) ->
                Text(msg, style = Typo.Caption.copy(fontSize = 11.sp), color = if (isErr) Ink.Danger else Ink.Success, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            }
            Text("WYKRYCI DOSTAWCY", style = OverlineStyle, modifier = Modifier.padding(top = 14.dp))
            Spacer(Modifier.height(9.dp))
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("AKTYWNI DOSTAWCY", style = OverlineStyle)
                Text(a.rows?.let { enabledOfTotal(it) }.orEmpty(), style = Typo.Caption.copy(fontSize = 13.sp))
            }
            Spacer(Modifier.height(10.5.dp))
        }
        a.listNote?.let { (isErr, msg) ->
            Text(msg, style = Typo.Caption.copy(fontSize = 12.sp), color = if (isErr) Ink.Danger else Ink.Success, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
        }
        ProviderList(a, Modifier.weight(1f).fillMaxWidth())
    }
}

private val OverlineStyle = Typo.Overline.copy(fontSize = 12.sp, letterSpacing = 1.2.sp, color = Overline)

@Composable
private fun RepoButtons(a: SettingsActions) {
    Row(horizontalArrangement = Arrangement.spacedBy(7.5.dp)) {
        SettingsButton("Zainstaluj domyślne repozytorium", a.onInstallDefault, kind = SKind.Secondary, enabled = !a.busy, small = true)
        SettingsButton("Aktualizuj dostawców", a.onUpdateProviders, kind = SKind.Secondary, enabled = !a.busy, small = true)
    }
}

@Composable
private fun EmptyList(signedIn: Boolean) {
    Text(
        if (signedIn) "Brak dostawców na koncie. Dodaj je na stronie $SETTINGS_SITE."
        else "Brak dostawców. Wybierz „Zainstaluj domyślne repozytorium”.",
        style = Typo.BodySecondary.copy(fontSize = 14.sp),
        modifier = Modifier.padding(top = 4.dp),
    )
}

/** The scrolling list: rows are focusable, a thin orange scrollbar sits on the right and the bottom fades out. */
@Composable
private fun ProviderList(a: SettingsActions, modifier: Modifier) {
    val rows = a.rows
    Box(modifier) {
        when {
            rows == null -> Text("Ładowanie…", style = Typo.Caption)
            rows.isEmpty() -> EmptyList(a.signedIn)
            else -> {
                val state = rememberLazyListState()
                LazyColumn(
                    state = state,
                    modifier = Modifier.fillMaxSize().scrollbar(state),
                    verticalArrangement = Arrangement.spacedBy(4.5.dp),
                    contentPadding = PaddingValues(end = 9.dp, top = 3.dp, bottom = 3.dp),
                ) {
                    items(rows, key = { it.filename }) { r -> ProviderRowItem(r, { a.onToggle(r, it) }, { a.onConfig(r) }) }
                }
                val more by remember { derivedStateOf { state.canScrollForward } }
                if (more) Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(end = 13.5.dp).height(30.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.Surface))),
                )
            }
        }
    }
}

/** Thin orange scrollbar (4.5 dp) on a faint track, only when the list is longer than its box. */
private fun Modifier.scrollbar(state: LazyListState): Modifier = drawWithContent {
    drawContent()
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo
    if (total == 0 || visible.isEmpty() || visible.size >= total && !state.canScrollForward && !state.canScrollBackward) return@drawWithContent
    val w = 4.5.dp.toPx()
    val x = size.width - w
    drawRoundRect(Color.White.copy(alpha = 0.06f), Offset(x, 0f), Size(w, size.height), CornerRadius(w / 2))
    val itemH = visible.first().size.toFloat().coerceAtLeast(1f)
    val scrolled = state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset / itemH
    val maxScroll = (total - visible.size).coerceAtLeast(1).toFloat()
    val thumbH = (size.height * visible.size / total).coerceIn(24.dp.toPx(), size.height)
    val top = ((size.height - thumbH) * (scrolled / maxScroll).coerceIn(0f, 1f))
    drawRoundRect(Color(0xFFFF9500), Offset(x, top), Size(w, thumbH), CornerRadius(w / 2))
}

// ---------------------------------------------------------------------------------------------------------------
// cards
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun SettingsCard(modifier: Modifier = Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Ink.Surface, CardShape).border(1.dp, Ink.Border, CardShape).padding(16.dp),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
private fun CardHeader(logo: Int, title: String, text: String, textColor: Color, maxLines: Int = 3) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val shape = RoundedCornerShape(12.dp)
        Box(
            Modifier.size(44.dp).clip(shape).background(Ink.SurfaceHigh).border(1.dp, Ink.BorderStrong, shape),
            contentAlignment = Alignment.Center,
        ) {
            // Bundled resources only (no network). Same Cineo mark as the dock; TorBox logo: see ic_torbox_logo.xml for its source.
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(logo),
                contentDescription = title,
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(7.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = Typo.Headline.copy(fontSize = 22.sp, lineHeight = 26.sp), maxLines = 1)
            Text(text, style = Typo.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp), color = textColor, modifier = Modifier.padding(top = 1.5.dp), maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AccountCard(a: SettingsActions, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var login by remember { mutableStateOf(false) }
    val signedIn = a.signedIn
    val syncing = CineoAccount.syncing
    if (login) CineoLoginDialog(onDismiss = { login = false }, onDone = { login = false })
    SettingsCard(modifier) {
        val synced = CineoAccount.lastSyncMs.takeIf { it > 0 }?.let { "  ·  zsynchronizowano " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) }.orEmpty()
        CardHeader(
            com.tvplayer.poc.R.drawable.ic_cineo_logo, "Konto Cineo",
            if (signedIn) "✓ Połączono$synced" else "Dostawcy z konta na każdym urządzeniu." + if (LocalMobile.current) " Zaloguj się w przeglądarce." else "",
            if (signedIn) Ink.Success else Ink.TextSecondary,
        )
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (signedIn) {
                SettingsButton(if (syncing) "Synchronizuję…" else "Synchronizuj", { CineoAccount.syncNow(context) }, Modifier.focusRequester(a.firstFocus), SKind.Primary, enabled = !syncing)
                SettingsButton("Wyloguj", { CineoAccount.logout() }, kind = SKind.Danger)
            } else SettingsButton("Zaloguj kontem Cineo", { login = true }, Modifier.focusRequester(a.firstFocus), SKind.Primary)
        }
        CineoAccount.status?.takeIf { it.first }?.let { (isErr, msg) ->
            Text(msg, style = Typo.Caption.copy(fontSize = 11.sp), color = if (isErr) Ink.Danger else Ink.Success, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun TorBoxCard(a: SettingsActions, modifier: Modifier = Modifier) {
    var login by remember { mutableStateOf(false) }
    val signedIn = TorBox.apiKey.isNotBlank()
    LaunchedEffect(signedIn) { if (signedIn && TorBox.account == null) runCatching { TorBox.me() } }
    if (login) TorBoxLoginDialog(onDismiss = { login = false }, onDone = { login = false })
    val fromAccount = remember(TorBox.apiKey) { signedIn && TorBox.keyFromAccount }
    SettingsCard(modifier) {
        val acc = TorBox.account
        CardHeader(
            com.tvplayer.poc.R.drawable.ic_torbox_logo, "TorBox",
            when {
                !signedIn -> "Twoje pliki TorBox jako źródła."
                fromAccount -> "✓ Klucz aktywny  ·  z konta Cineo"
                acc != null -> "✓ ${acc.email}" + (acc.plan.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: "")
                else -> "✓ Klucz aktywny"
            },
            if (signedIn) Ink.Success else Ink.TextSecondary,
            maxLines = 1,
        )
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (signedIn) {
                SettingsButton("Zarządzaj", a.onTorBox, kind = SKind.Secondary)
                SettingsButton("Wyloguj", { TorBox.logout() }, kind = SKind.Danger)
            } else SettingsButton("Zaloguj", { login = true }, kind = SKind.Primary)
        }
    }
}

@Composable
private fun AppCard(a: SettingsActions, modifier: Modifier = Modifier) {
    SettingsCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Aplikacja", style = Typo.Headline.copy(fontSize = 22.sp, lineHeight = 26.sp))
                Text(a.appNote ?: "Wersja ${BuildConfig.VERSION_NAME}", style = Typo.Caption.copy(fontSize = 13.sp, lineHeight = 17.sp), modifier = Modifier.padding(top = 1.5.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            SettingsButton(if (Updater.checking) "Sprawdzam…" else "Sprawdź aktualizacje", a.onCheckUpdate, kind = SKind.Secondary, enabled = !Updater.checking)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// banners
// ---------------------------------------------------------------------------------------------------------------

private val BannerShape = RoundedCornerShape(10.5.dp)
private val BannerBg = Color(0x14FF9500)      // orange 8 %
private val BannerBorder = Color(0x47FF9500)  // orange 28 %

@Composable
private fun InfoIcon(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier.size(18.dp)) {
        val s = size.minDimension / 24f
        val st = Stroke(1.8f * s, cap = StrokeCap.Round)
        drawCircle(Ink.AccentSoft, 9f * s, Offset(12f * s, 12f * s), style = st)
        drawLine(Ink.AccentSoft, Offset(12f * s, 11f * s), Offset(12f * s, 16f * s), 1.8f * s, StrokeCap.Round)
        drawLine(Ink.AccentSoft, Offset(12f * s, 8f * s), Offset(12.01f * s, 8f * s), 1.8f * s, StrokeCap.Round)
    }
}

/** The orange bar under both columns (same component, same look, signed in or out). */
@Composable
private fun InfoBar(signedIn: Boolean) {
    Row(
        Modifier.fillMaxWidth().background(BannerBg, BannerShape).border(1.dp, BannerBorder, BannerShape).padding(horizontal = 13.5.dp, vertical = 10.5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InfoIcon()
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append("Od następnej aktualizacji dostawcami i kluczem TorBox zarządzasz wyłącznie na stronie ")
                pushStyle(androidx.compose.ui.text.SpanStyle(color = Ink.AccentSoft, fontWeight = FontWeight.SemiBold))
                append(SETTINGS_HOST)
                pop()
                append(". Aplikacja będzie korzystać z tego, co włączysz na koncie. W tej wersji dostawców włączysz i wyłączysz jeszcze tutaj.")
            },
            style = Typo.Body.copy(fontSize = 13.sp, lineHeight = 18.sp),
            maxLines = if (LocalMobile.current) 8 else 3, // TV: two lines; a narrow phone wraps the whole sentence
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// controls
// ---------------------------------------------------------------------------------------------------------------

private enum class SKind { Primary, Secondary, Danger }

/**
 * A focusable, clickable box with the mockup's focus look: when [outerRing] is set a white ring (with a gap in the base
 * colour) is drawn outside and the box grows 3 %. Plain `clickable` (no Surface), as the Surface draws wrongly here.
 */
@Composable
private fun FocusBox(
    onClick: () -> Unit,
    modifier: Modifier,
    shape: Shape,
    enabled: Boolean = true,
    outerRing: Dp? = 2.25.dp,
    onFocused: () -> Unit = {},
    content: @Composable androidx.compose.foundation.layout.BoxScope.(Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused && outerRing != null) 1.03f else 1f, tween(110), label = "settingsFocusScale")
    val radius = (shape as? RoundedCornerShape)?.topStart?.let { 12f } ?: 12f
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .drawBehind {
                if (focused && outerRing != null) {
                    val w = outerRing.toPx()
                    val r = radius.dp.toPx()
                    // gap ring in the base colour, then the white ring outside it
                    drawRoundRect(Ink.Base, Offset(-w / 2, -w / 2), Size(size.width + w, size.height + w), CornerRadius(r + w / 2), style = Stroke(w))
                    drawRoundRect(Color.White, Offset(-1.5f * w, -1.5f * w), Size(size.width + 3 * w, size.height + 3 * w), CornerRadius(r + 1.5f * w), style = Stroke(w))
                }
            }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick),
    ) { content(focused) }
}

@Composable
private fun SettingsButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: SKind = SKind.Secondary,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val shape = if (small) SmallBtnShape else BtnShape
    FocusBox(onClick, modifier.height(if (small) 31.5.dp else 36.dp), shape, enabled) {
        val fill: Modifier = when (kind) {
            SKind.Primary -> Modifier.background(BrandBrush, shape)
            SKind.Secondary -> Modifier.background(Ink.SurfaceHigh, shape).border(1.dp, Ink.BorderStrong, shape)
            SKind.Danger -> Modifier.background(Ink.Danger.copy(alpha = 0.14f), shape).border(1.dp, Ink.Danger.copy(alpha = 0.45f), shape)
        }
        val fg = when (kind) { SKind.Primary -> Ink.Base; SKind.Secondary -> Ink.TextPrimary; SKind.Danger -> Ink.Danger }
        Box(
            Modifier.fillMaxHeight().graphicsLayer { alpha = if (enabled) 1f else 0.5f }.then(fill).padding(horizontal = if (small) 13.5.dp else 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Typo.Label.copy(fontSize = if (small) 12.75.sp else 14.sp, fontWeight = FontWeight.SemiBold), color = fg, maxLines = 1)
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun ProviderRowItem(row: ProviderRow, onToggle: (Boolean) -> Unit, onConfig: () -> Unit) {
    // The row itself is not focusable: only the gear and the switch are. Whichever gets focus scrolls the WHOLE row into view.
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val onChildFocus = { scope.launch { bring.bringIntoView() }; Unit }
    Row(
        Modifier.fillMaxWidth().height(42.dp)
            .bringIntoViewRequester(bring)
            .background(Color.White.copy(alpha = 0.03f), RowShape)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RowShape)
            .padding(horizontal = 13.5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, style = Typo.Headline.copy(fontSize = 16.5.sp, lineHeight = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.filename, style = Typo.Caption.copy(fontSize = 11.sp, lineHeight = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.5.dp))
        if (row.requiresConfig) {
            FocusBox(
                onClick = onConfig,
                modifier = Modifier.size(width = 39.dp, height = 28.dp),
                shape = SmallBtnShape,
                outerRing = 1.5.dp,
                onFocused = onChildFocus,
            ) {
                Box(Modifier.fillMaxSize().background(Ink.SurfaceHigh, SmallBtnShape).border(1.dp, Ink.BorderStrong, SmallBtnShape), contentAlignment = Alignment.Center) {
                    Text("⚙", style = Typo.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold))
                }
            }
        } else Spacer(Modifier.width(39.dp))
        Spacer(Modifier.width(10.5.dp))
        FocusBox(
            onClick = { onToggle(!row.enabled) },
            modifier = Modifier.size(width = 39.dp, height = 22.5.dp),
            shape = RoundedCornerShape(11.25.dp),
            outerRing = 1.5.dp,
            onFocused = onChildFocus,
        ) { SwitchVisual(row.enabled) }
    }
}

/** The mockup's switch: orange track and white thumb when on, dark track with a grey thumb when off (39 x 22.5 dp). */
@Composable
private fun SwitchVisual(on: Boolean) {
    val shape = RoundedCornerShape(11.25.dp)
    Box(
        Modifier.size(width = 39.dp, height = 22.5.dp).let {
            if (on) it.background(BrandBrush, shape) else it.background(Ink.SurfaceHigh, shape).border(1.dp, Ink.BorderStrong, shape)
        },
    ) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 2.25.dp).size(18.dp)
                .background(if (on) Color.White else Overline, androidx.compose.foundation.shape.CircleShape),
        )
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
