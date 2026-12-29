package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The Cineo server's repository: the local dev server in debug builds, cineo-tv.pages.dev in release. */
private val DEFAULT_REPO = BuildConfig.CINEO_SERVER_URL.trimEnd('/') + "/repo.json"

/** Everything the panels need (the same object on the TV and on touch screens). */
internal class SettingsState(
    val signedIn: Boolean,
    val rows: List<ProviderRow>?,
    val busy: Boolean,
    val repoNote: Pair<Boolean, String>?,
    val appNote: String?,
    val listNote: Pair<Boolean, String>?,
    /** Attach to the first focusable element of the panel: ▶ on the list moves focus there. */
    val panelEntry: FocusRequester,
    /** Phone / tablet: stacked rows instead of side by side. */
    val compact: Boolean,
    val onToggle: (ProviderRow, Boolean) -> Unit,
    val onConfig: (ProviderRow) -> Unit,
    val onInstallDefault: () -> Unit,
    val onUpdateProviders: () -> Unit,
    val onCheckUpdate: () -> Unit,
    val onTorBox: () -> Unit,
    val onLogin: () -> Unit,
    /** Shows another category (TorBox -> "Zaloguj kontem Cineo" opens the account). */
    val onSelect: (SettingsCategory) -> Unit,
)

/**
 * The "Ustawienia" tab (and the full-screen version opened from the sources screen / the phone's bottom bar when [onBack] is
 * set). TV: the list of categories on the left, the selected category's settings on the right (▲▼ change the category at once,
 * ▶ enters the panel, ◀ goes back to the list, Back goes to the island). Phone: the list, a tap opens the category; a wide
 * tablet shows both panes.
 */
@Composable
fun SettingsScreen(
    onBack: (() -> Unit)? = null,
    entryRequester: FocusRequester? = null,
    startPadding: Dp = 56.dp,
    /** Top inset instead of the TV safe area (top navigation island); null = the usual one. */
    topPadding: Dp? = null,
    autoFocus: Boolean = onBack != null,
    onAutoFocused: () -> Unit = {},
    /** Opens TorBox management (files, delete). */
    onTorBox: () -> Unit = {},
) {
    // Settings keep the orange focus and selection look (buttons, pills, fields, dialogs opened from here)
    androidx.compose.runtime.CompositionLocalProvider(com.tvplayer.poc.ui.LocalAccentFocus provides true) {
        SettingsScreenContent(onBack, entryRequester, startPadding, topPadding, autoFocus, onAutoFocused, onTorBox)
    }
}

@Composable
private fun SettingsScreenContent(
    onBack: (() -> Unit)?,
    entryRequester: FocusRequester?,
    startPadding: Dp,
    topPadding: Dp?,
    autoFocus: Boolean,
    onAutoFocused: () -> Unit,
    onTorBox: () -> Unit,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val paths = remember { ProviderPaths(appContext.filesDir) }
    val scope = rememberCoroutineScope()
    val mobile = LocalMobile.current
    val ownFocus = remember { FocusRequester() }
    val firstFocus = entryRequester ?: ownFocus
    val panelEntry = remember { FocusRequester() }
    val tileReq = remember { SettingsCategory.entries.associateWith { FocusRequester() } }

    var selected by rememberSaveable { mutableStateOf(SettingsCategory.ACCOUNT) }
    var openCat by rememberSaveable { mutableStateOf<SettingsCategory?>(null) } // phone: the category shown full screen
    var providers by remember { mutableStateOf<List<ProviderInfo>?>(null) }
    var busy by remember { mutableStateOf(false) }            // install / update of the default repository
    var repoNote by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var appNote by remember { mutableStateOf<String?>(null) }
    var listNote by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var credsFor by remember { mutableStateOf<ProviderRow?>(null) }
    var withLogin by remember { mutableStateOf<Set<String>>(emptySet()) }
    var login by remember { mutableStateOf(false) }
    val overrides = remember { mutableStateMapOf<String, Boolean>() } // file name -> switch position while a change is in flight
    val inFlight = remember { mutableStateMapOf<String, Boolean>() }

    val signedIn = CineoAccount.signedIn
    val view = CineoAccount.view

    suspend fun refresh() {
        // tb7 without a login on this device is never listed (it is removed at the next sync / update)
        try {
            val list = ProviderManager.list(paths).filter { it.filename != "$TB7_PLUGIN_ID.py" || tb7Allowed(Tb7.configured()) }
            // which login providers have a login saved here (only "is it set", never the values)
            withLogin = list.filter { loginProvider(it.filename, it.requiresConfig) }.filter { p ->
                runCatching { ProviderManager.getCredentials(paths, p.id).let { it.login.isNotBlank() && it.passwordSet } }.getOrDefault(false)
            }.map { it.filename }.toSet()
            providers = list
        }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (t: Throwable) { listNote = true to ("Błąd listy dostawców: " + t.safeMessage()) }
    }
    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(Unit) { ProviderUpdates.checkNotesIfDue() } // "Dostawcy z uwagami": notes from repo.json
    LaunchedEffect(Unit) { ProviderUpdates.checkIfDue(paths) } // the "!" badge: at most once per TTL, signed out only
    LaunchedEffect(CineoAccount.syncTick) { if (CineoAccount.syncTick > 0) refresh() }
    LaunchedEffect(Unit) { CineoAccount.syncIfStale(appContext) }
    LaunchedEffect(listNote) { if (listNote != null) { delay(6000); listNote = null } }
    LaunchedEffect(Unit) { if (autoFocus) { if (!mobile) runCatching { firstFocus.requestFocus() }; onAutoFocused() } }

    val rows: List<ProviderRow>? = remember(providers, signedIn, view, overrides.toMap(), withLogin) {
        providers?.let { l -> buildProviderRows(l, signedIn, view, withLogin).map { r -> overrides[r.filename]?.let { r.copy(enabled = it) } ?: r } }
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
            repoNote = try { false to ProviderManager.install(paths, DEFAULT_REPO) }
            catch (t: Throwable) { true to ("Błąd: " + t.safeMessage()) }
            refresh(); busy = false
        }
    }

    fun updateProviders() {
        if (busy) return
        busy = true; repoNote = false to "Aktualizowanie…"
        scope.launch {
            repoNote = try {
                val (msg, clean) = ProviderManager.update(paths)
                if (clean) ProviderUpdates.markUpdated()
                !clean to msg
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (t: Throwable) { true to ("Błąd: " + t.safeMessage()) }
            refresh(); busy = false
        }
    }

    val wide = mobile && LocalConfiguration.current.screenWidthDp >= 840
    val state = SettingsState(
        signedIn = signedIn,
        rows = rows,
        busy = busy,
        repoNote = repoNote,
        appNote = appNote,
        listNote = listNote,
        panelEntry = panelEntry,
        compact = mobile,
        onToggle = ::toggle,
        onConfig = { credsFor = it },
        onInstallDefault = ::installDefault,
        onUpdateProviders = ::updateProviders,
        onCheckUpdate = { Updater.check(manual = true) { appNote = it } },
        onTorBox = onTorBox,
        onLogin = { login = true },
        // TV: also put the focus on the category's tile
        onSelect = { c -> selected = c; if (mobile && !wide) openCat = c; if (!mobile) scope.launch { delay(60); runCatching { tileReq.getValue(c).requestFocus() } } },
    )

    // phone: Back closes an open category first; as a tab on the TV, Back is handled by the shell (focus to the island)
    BackHandler(enabled = onBack != null && openCat == null) { onBack?.invoke() }
    BackHandler(enabled = openCat != null) { openCat = null }

    val subtitle = settingsSubtitle(signedIn, rows)
    // TV: sizes for a 540 dp tall screen, scaled to the real height; touch screens keep the larger sizes
    val dimens = if (mobile) SettingsDimens.Touch else SettingsDimens.tv(LocalConfiguration.current.screenHeightDp)
    androidx.compose.runtime.CompositionLocalProvider(LocalSettingsDimens provides dimens) {
        when {
            !mobile -> SettingsTv(state, subtitle, selected, { selected = it }, firstFocus, startPadding, tileReq, topPadding)
            wide -> SettingsWide(state, subtitle, selected, { selected = it }, onBack)
            else -> SettingsPhone(state, subtitle, openCat, { openCat = it }, onBack)
        }
    }

    if (login) CineoLoginDialog(onDismiss = { login = false }, onDone = { login = false })
    credsFor?.let { r ->
        val info = providers?.firstOrNull { it.filename == r.filename }
        if (info != null) CredentialsDialog(
            provider = info,
            paths = paths,
            onDismiss = { credsFor = null },
            onSaved = { msg -> listNote = false to msg; credsFor = null; scope.launch { refresh() } },
            onError = { msg -> listNote = true to msg },
        ) else credsFor = null
    }
}

/** The tile's second line. */
@Composable
private fun categorySubtitle(cat: SettingsCategory, s: SettingsState): String = when (cat) {
    SettingsCategory.ACCOUNT -> if (!s.signedIn) "Nie zalogowano" else CineoAccount.view.email?.takeIf { it.length <= 26 } ?: "Zalogowano" // longer: would not fit the tile's one line
    SettingsCategory.PROVIDERS -> s.rows?.let { enabledOfTotal(it) } ?: "Ładowanie…"
    SettingsCategory.TORBOX -> if (TorBox.apiKey.isNotBlank()) "Połączony" else "Niepołączony"
    SettingsCategory.APPEARANCE -> appearanceSubtitle(com.tvplayer.poc.ui.ThemeState.theme, AppSettings.navPosition, tv = !s.compact)
    SettingsCategory.SUBTITLES -> if (AppSettings.autoSubtitles) "Automatycznie dla ENG" else "Bez automatycznych"
    SettingsCategory.PLAYER -> "Dźwięk: " + AppSettings.audioPref.label.lowercase()
    SettingsCategory.APP -> "Wersja ${BuildConfig.VERSION_NAME}"
    SettingsCategory.SUPPORT -> "Dołącz do wspierających"
}

// ---------------------------------------------------------------------------------------------------------------
// TV: two panes
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun SettingsTv(
    s: SettingsState,
    subtitle: String,
    selected: SettingsCategory,
    onSelected: (SettingsCategory) -> Unit,
    entry: FocusRequester,
    startPadding: Dp,
    tileReq: Map<SettingsCategory, FocusRequester>,
    topPadding: Dp? = null,
) {
    var panelFocused by remember { mutableStateOf(false) }
    val d = LocalSettingsDimens.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(Ink.Base).padding(start = startPadding, end = d.screenEnd, top = topPadding ?: d.screenTop, bottom = d.screenBottom)) {
        Text("Ustawienia", style = Typo.Title.copy(fontSize = d.title, lineHeight = d.title * 1.15f))
        Text(subtitle, style = Typo.BodySecondary.copy(fontSize = d.subtitle, lineHeight = d.subtitle * 1.3f))
        Row(Modifier.padding(top = d.headerGap).fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(d.columnGap)) {
            // the eight tiles share the list's height, so the list ends level with the panel; if they would get shorter than
            // the minimum (huge font scale), they keep their size and the list scrolls instead
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.width(d.listWidth).fillMaxHeight()) {
                val n = SettingsCategory.entries.size
                val fits = maxHeight >= d.tileMin * n + d.tileGap * (n - 1) + 6.dp
                Column(
                    Modifier.fillMaxSize().let { if (fits) it else it.verticalScroll(rememberScrollState()) }.padding(3.dp),
                    verticalArrangement = Arrangement.spacedBy(d.tileGap),
                ) {
                SettingsCategory.entries.forEach { c ->
                    val isSel = c == selected
                    CategoryTile(
                        cat = c,
                        subtitle = categorySubtitle(c, s),
                        selected = isSel && panelFocused,
                        onClick = { runCatching { s.panelEntry.requestFocus() } },
                        onFocus = { if (it) onSelected(c) },
                        fill = fits,
                        modifier = (if (fits) Modifier.weight(1f).heightIn(min = d.tileMin, max = d.tileMax) else Modifier.height(d.tileHeight))
                            .focusRequester(tileReq.getValue(c))
                            .let { if (isSel) it.focusRequester(entry) else it }
                            // while the panel has focus only the selected tile can take it back (◀ lands on it, not on a neighbour)
                            .focusProperties { canFocus = !panelFocused || isSel }
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) { runCatching { s.panelEntry.requestFocus() }; true } else false
                            },
                    )
                }
                }
            }
            val panelShape = RoundedCornerShape(18.dp)
            Box(
                Modifier.weight(1f).fillMaxHeight()
                    .background(Ink.Surface, panelShape).border(1.dp, Ink.Border, panelShape)
                    .onFocusChanged { panelFocused = it.hasFocus },
            ) {
                key(selected) {
                    // fixed height: the panel's content scrolls inside it above the pinned action bar (see PanelBody)
                    Box(Modifier.fillMaxSize().padding(horizontal = d.panelPadH, vertical = d.panelPadV)) {
                        androidx.compose.runtime.CompositionLocalProvider(LocalPanelFixed provides true, LocalCategoryEntry provides entry) {
                            CategoryPanel(selected, s)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// touch: phone (list -> category) and wide tablet (two panes)
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun TouchHeader(title: String, subtitle: String?, onBack: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { BackArrowButton(onBack); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = Typo.Title.copy(fontSize = 26.sp, lineHeight = 30.sp))
            if (subtitle != null) Text(subtitle, style = Typo.Caption)
        }
    }
}

@Composable
private fun SettingsPhone(
    s: SettingsState,
    subtitle: String,
    openCat: SettingsCategory?,
    onOpen: (SettingsCategory?) -> Unit,
    onBack: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize().background(Ink.Base)) {
        if (openCat == null) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TouchHeader("Ustawienia", subtitle, onBack)
                SettingsCategory.entries.forEach { c ->
                    CategoryTile(c, categorySubtitle(c, s), selected = false, onClick = { onOpen(c) }, onFocus = {})
                }
                Spacer(Modifier.height(16.dp))
            }
        } else {
            key(openCat) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    TouchHeader("Ustawienia", null) { onOpen(null) }
                    Spacer(Modifier.height(8.dp))
                    CategoryPanel(openCat, s)
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
private fun SettingsWide(
    s: SettingsState,
    subtitle: String,
    selected: SettingsCategory,
    onSelected: (SettingsCategory) -> Unit,
    onBack: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize().background(Ink.Base).padding(horizontal = 20.dp, vertical = 8.dp)) {
        TouchHeader("Ustawienia", subtitle, onBack)
        Row(Modifier.padding(top = 8.dp).fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsCategory.entries.forEach { c ->
                    CategoryTile(c, categorySubtitle(c, s), selected = c == selected, onClick = { onSelected(c) }, onFocus = {})
                }
            }
            val shape = RoundedCornerShape(18.dp)
            Box(Modifier.weight(1f).fillMaxHeight().background(Ink.Surface, shape).border(1.dp, Ink.Border, shape)) {
                key(selected) {
                    Box(Modifier.fillMaxSize().padding(20.dp)) { androidx.compose.runtime.CompositionLocalProvider(LocalPanelFixed provides true) { CategoryPanel(selected, s) } }
                }
            }
        }
    }
}
