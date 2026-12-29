package com.tvplayer.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTheme
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.ThemeState
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SITE = "cineo-tv.pages.dev"

/** The sizes of the current screen (TV or touch), see [SettingsDimens]. */
private val D: SettingsDimens @Composable get() = LocalSettingsDimens.current

/** The right-hand panel of one category; every panel is built from the pieces in SettingsKit.kt. */
@Composable
internal fun CategoryPanel(cat: SettingsCategory, s: SettingsState) {
    when (cat) {
        SettingsCategory.ACCOUNT -> AccountPanel(s)
        SettingsCategory.PROVIDERS -> ProvidersPanel(s)
        SettingsCategory.TORBOX -> TorBoxPanel(s)
        SettingsCategory.APPEARANCE -> AppearancePanel(s)
        SettingsCategory.SUBTITLES -> SubtitlesPanel(s)
        SettingsCategory.PLAYER -> PlayerPanel(s)
        SettingsCategory.APP -> AppPanel(s)
        SettingsCategory.SUPPORT -> SupportPanel()
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Konto Cineo
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun AccountPanel(s: SettingsState) {
    val context = LocalContext.current
    val header = "Twoi dostawcy, klucz TorBox i ustawienia na każdym urządzeniu."
    if (!s.signedIn) {
        PanelBody(
            SettingsCategory.ACCOUNT, header,
            bottom = {
                ParagraphText("Nie masz konta? Założysz je za darmo na $SITE")
                ActionBar(s, Action("Zaloguj kontem Cineo", s.onLogin, entry = true))
            },
        ) {
            // the ticked points read as one list: tighter than the gap between sections
            Column(verticalArrangement = Arrangement.spacedBy(D.listGap)) {
                listOf(
                    "Dostawców włączasz raz na stronie, aplikacja pobiera je sama",
                    "Klucz TorBox przekazywany bez wpisywania pilotem",
                    "Te same ustawienia na każdym urządzeniu",
                    "Dane do tb7.pl i xt7.pl wpisujesz na stronie, nie pilotem",
                ).forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SIconView(SIcon.Check, Ink.Accent, D.icon)
                        Spacer(Modifier.width(D.gap))
                        Text(t, style = Typo.Body.copy(fontSize = D.body, lineHeight = D.body * 1.3f))
                    }
                }
            }
            TileRow { m ->
                if (LocalMobile.current) { // phone / tablet: the login page opens in the browser, no code to type
                    StepTile("1", "Wybierz „Zaloguj”, otworzy się strona logowania", m)
                    StepTile("2", "Zaloguj się na $SITE i zatwierdź to urządzenie", m)
                } else {
                    StepTile("1", "Wybierz „Zaloguj”, pokażemy kod", m)
                    StepTile("2", "Wpisz go na $SITE/link lub zeskanuj kod telefonem", m)
                }
                StepTile("3", "Gotowe", m)
            }
        }
        return
    }
    val syncing = CineoAccount.syncing
    val focusScope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    PanelBody(
        SettingsCategory.ACCOUNT, header,
        bottom = {
            ParagraphText("Dostawcami, urządzeniami i kluczem TorBox zarządzasz na $SITE.")
            ActionBar(
                s,
                Action(if (syncing) "Synchronizuję…" else "Synchronizuj teraz", { CineoAccount.syncNow(context) }, enabled = !syncing, entry = true),
                Action("Wyloguj", {
                    CineoAccount.logout()
                    // the focused "Wyloguj" disappears: put the focus on "Zaloguj kontem Cineo" (or, failing that, the Konto tile)
                    focusScope.launch {
                        repeat(5) { delay(60); if (s.panelEntry.tryFocus()) return@launch }
                        s.onSelect(SettingsCategory.ACCOUNT)
                    }
                }, primary = false),
            )
        },
    ) {
        val ago = syncAgo(now, CineoAccount.lastSyncMs)
        // the masked e-mail comes with the sync (older servers: none, then just "Zalogowano"); the number of devices is not sent: no "Urządzenia" row
        SettingRow("Zalogowano jako", CineoAccount.view.email ?: "Zalogowano") {
            StatusValue(
                when { syncing -> "Synchronizuję…"; ago != null -> "Synchronizacja: $ago"; else -> "Jeszcze nie zsynchronizowano" },
                if (syncing) Ink.Accent else StatusOk,
            )
        }
        s.rows?.let { SettingRow("Dostawcy") { ValueText("${enabledCount(it)} włączonych") } }
        SettingRow("TorBox") { ValueText(if (TorBox.apiKey.isNotBlank()) "Połączony" else "Niepołączony") }
        CineoAccount.status?.takeIf { it.first }?.let { (_, msg) -> ParagraphText(msg, color = Ink.Danger) }
    }
}

@Composable
private fun StepTile(number: String, text: String, modifier: Modifier) {
    Column(modifier.kitTile().padding(D.stepPad), verticalArrangement = Arrangement.spacedBy(D.gap * 0.3f)) {
        Text(number, style = Typo.Title.copy(fontSize = D.stepNumber, lineHeight = D.stepNumber * 1.2f, color = Ink.Accent))
        Text(text, style = Typo.Body.copy(fontSize = D.caption, lineHeight = D.caption * 1.35f))
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Dostawcy (same list, switches, gear and buttons as before)
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun ProvidersPanel(s: SettingsState) {
    val rows = s.rows
    val count = rows?.size ?: 0
    val text = if (rows == null) "Ładowanie…" else "$count " + (if (count == 1) "wykryte źródło" else "wykrytych źródeł") + " filmów i seriali."
    PanelBody(
        SettingsCategory.PROVIDERS, text,
        bottom = {
            s.repoNote?.let { (isErr, msg) -> ParagraphText(msg, color = if (isErr) Ink.Danger else null) }
            if (showTb7Hint(s.signedIn, CineoAccount.view.tb7Offered, Tb7.configured())) ParagraphText(
                "Dane tb7/xt7 nie są zapisane na tym urządzeniu. Wyślij je ponownie na $SITE w zakładce tb7 / xt7, a potem naciśnij Synchronizuj teraz w Konto Cineo.",
            )
            // as before: the repository buttons only without an account (signed in, the account decides)
            if (!s.signedIn) ActionBar(
                s,
                Action("Zainstaluj domyślne repozytorium", s.onInstallDefault, primary = false, enabled = !s.busy),
                Action("Aktualizuj dostawców", s.onUpdateProviders, enabled = !s.busy, badge = ProviderUpdates.badge),
            )
        },
    ) {
        s.listNote?.let { (isErr, msg) -> ParagraphText(msg, color = if (isErr) Ink.Danger else StatusOk) }
        when {
            rows == null -> ParagraphText("Ładowanie…")
            rows.isEmpty() -> ParagraphText(if (s.signedIn) "Brak dostawców na koncie. Dodaj je na stronie $SITE." else "Brak dostawców. Wybierz „Zainstaluj domyślne repozytorium”.")
            else -> rows.forEachIndexed { i, r -> ProviderRowItem(r, { s.onToggle(r, it) }, { s.onConfig(r) }, if (i == 0) s.panelEntry else null) }
        }
    }
}

@Composable
private fun ProviderRowItem(row: ProviderRow, onToggle: (Boolean) -> Unit, onConfig: () -> Unit, entry: FocusRequester?) {
    // the row is not focusable: the gear and the switch are; whichever gets focus scrolls the whole row into view
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val onChildFocus: (Boolean) -> Unit = { if (it) scope.launch { bring.bringIntoView() } }
    val d = D
    SettingRow(row.name, row.filename, Modifier.bringIntoViewRequester(bring), note = if (row.needsLogin) "wymaga zalogowania" else null) {
        val entryMod = if (entry != null) Modifier.focusRequester(entry) else Modifier
        if (row.requiresConfig) {
            Focusable(onConfig, entryMod.size(width = d.switchW, height = d.segmentHeight), radius = 9.dp, onFocus = onChildFocus) {
                Box(Modifier.size(width = d.switchW, height = d.segmentHeight).background(Ink.SurfaceHigh, RoundedCornerShape(9.dp)).border(1.dp, Ink.BorderStrong, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    Text("⚙", style = Typo.Label.copy(fontSize = d.rowText, fontWeight = FontWeight.SemiBold))
                }
            }
        }
        Focusable({ onToggle(!row.enabled) }, if (row.requiresConfig) Modifier else entryMod, radius = 12.dp, onFocus = onChildFocus) { SwitchVisual(row.enabled) }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// TorBox
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun TorBoxPanel(s: SettingsState) {
    val context = LocalContext.current
    val header = "Twoje pliki TorBox jako źródła do odtwarzania."
    if (TorBox.apiKey.isNotBlank()) {
        val fromAccount = remember(TorBox.apiKey) { TorBox.keyFromAccount }
        PanelBody(
            SettingsCategory.TORBOX, header,
            bottom = {
                ParagraphText("Klucz API zmienisz na $SITE w zakładce Konto → TorBox.")
                ActionBar(s, Action("Zarządzaj plikami", s.onTorBox))
            },
        ) {
            SettingRow("Status", if (fromAccount) "Klucz przekazany z Twojego konta Cineo" else "Klucz zapisany na tym urządzeniu") { StatusValue("Połączony", StatusOk) }
            ToggleRow(
                "Pokazuj pliki TorBox jako źródła", "Twoje pliki pojawiają się obok źródeł od dostawców",
                AppSettings.showTorBoxSources, AppSettings::setShowTorBox, Modifier.focusRequester(s.panelEntry),
            )
            ToggleRow("Pokazuj źródła 4K", "Wyłącz, jeśli Twój telewizor nie obsługuje 4K", AppSettings.showTorBox4k, AppSettings::changeShowTorBox4k)
        }
        return
    }
    val syncing = CineoAccount.syncing
    PanelBody(
        SettingsCategory.TORBOX, header,
        bottom = {
            ParagraphText(
                // the account has TorBox but this device has no key (logout, or synced after the 10 minutes)
                if (showTorBoxHint(s.signedIn, CineoAccount.view.torboxOffered, TorBox.apiKey.isNotBlank()))
                    "Klucz TorBox nie jest zapisany na tym urządzeniu. Wyślij go ponownie na $SITE w zakładce TorBox, a potem naciśnij Synchronizuj teraz w Konto Cineo."
                else if (s.signedIn) "Klucz API wklejasz na stronie $SITE w zakładce Konto → TorBox. Aplikacja odbierze go przy synchronizacji. Nie wpisujesz go pilotem."
                else "TorBoxa dodajesz przez konto Cineo. Zaloguj się kontem, a klucz API wklejasz na stronie $SITE w zakładce Konto → TorBox. Po dodaniu synchronizacja w aplikacji następuje w zakładce Konto Cineo.",
            )
            // signed in to Cineo but no key yet: fetch it; otherwise sign in first (shows the account)
            if (s.signedIn) ActionBar(s, Action(if (syncing) "Synchronizuję…" else "Synchronizuj teraz", { CineoAccount.syncNow(context) }, enabled = !syncing, entry = true))
            else ActionBar(s, Action("Zaloguj kontem Cineo", { s.onSelect(SettingsCategory.ACCOUNT) }, entry = true))
        },
    ) {
        // not connected: only the status and the referral tile (the switches and "Zarządzaj plikami" appear once connected)
        SettingRow("Status") { StatusValue("Niepołączony", Ink.TextTertiary) }
        LinkOrQr(
            Links.TORBOX_REFERRAL, "Załóż konto TorBox (7 dni gratis)", Modifier.fillMaxWidth(),
            title = "Nie masz TorBoxa?", caption = "Załóż konto z naszego linku polecającego, dostaniesz 7 dni gratis",
            shownUrl = "torbox.app (link polecający)",
            qrSize = LocalSettingsDimens.current.qrApp * 1.6f, // the panel has room left: a bigger code, easier to scan
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Wygląd
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun AppearancePanel(s: SettingsState) {
    PanelBody(SettingsCategory.APPEARANCE, if (s.compact) "Motyw kolorów" else "Motyw kolorów i układ nawigacji") {
        TileRow { m ->
            AppTheme.entries.forEachIndexed { i, t ->
                ThemeCard(t, t == ThemeState.theme, { AppSettings.setTheme(t) }, if (i == 0) m.focusRequester(s.panelEntry) else m)
            }
        }
        // the top island exists only on TV (the phone has its own bottom bar)
        if (!s.compact) {
            SectionLabel("Nawigacja")
            ChoiceRow("Położenie nawigacji", null, NavPosition.entries, AppSettings.navPosition, { it.label }, AppSettings::setNav)
        }
    }
}

/** A theme with a small preview of its background and tiles; the active one has an orange frame and a tick. */
@Composable
private fun ThemeCard(theme: AppTheme, active: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Focusable(onClick, modifier, radius = 12.dp) {
        val p = theme.palette
        Column(
            Modifier.fillMaxWidth().fillMaxHeight().background(RowFill, KitShape)
                .border(if (active) 2.dp else 1.dp, if (active) Ink.Accent else Ink.Border, KitShape).padding(D.rowPadH * 0.85f),
        ) {
            val inner = RoundedCornerShape(10.dp)
            Column(Modifier.fillMaxWidth().background(p.base, inner).border(1.dp, p.border, inner).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.width(48.dp).height(7.dp).background(p.surfaceHigh, RoundedCornerShape(4.dp)))
                repeat(2) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        repeat(4) { Box(Modifier.weight(1f).height(D.themeTile).background(p.surfaceHigh, RoundedCornerShape(5.dp))) }
                    }
                }
            }
            Spacer(Modifier.height(D.gap))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(theme.label, style = Typo.Headline.copy(fontSize = D.rowText, lineHeight = D.rowText * 1.25f))
                    Text(theme.caption, style = Typo.Caption.copy(fontSize = D.rowCaption, lineHeight = D.rowCaption * 1.3f))
                }
                if (active) Box(Modifier.size(22.dp).background(Ink.Accent, CircleShape), contentAlignment = Alignment.Center) {
                    SIconView(SIcon.Check, Ink.OnAccent, 14.dp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Napisy
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun SubtitlesPanel(s: SettingsState) {
    PanelBody(SettingsCategory.SUBTITLES, "Wygląd i język napisów w odtwarzaczu.") {
        ToggleRow(
            "Włączaj napisy automatycznie dla źródeł angielskich", "Przy lektorze i dubbingu napisy nie są włączane",
            AppSettings.autoSubtitles, AppSettings::setAutoSubs, Modifier.focusRequester(s.panelEntry),
        )
        ChoiceRow("Język napisów", "Szukane automatycznie dla źródeł angielskich", SubLang.entries, AppSettings.subLang, { it.label }, AppSettings::setSubLanguage)
        ChoiceRow("Rozmiar", null, SubSize.entries, AppSettings.subSize, { it.label }, AppSettings::setSubtitleSize)
        ChoiceRow("Tło napisów", null, SubBackground.entries, AppSettings.subBackground, { it.label }, AppSettings::setSubtitleBackground)
        SubtitlePreview(AppSettings.subSize, AppSettings.subBackground)
    }
}

/** A dark "frame" (same radius and border as the rows) with a sample line in the chosen size and background. */
@Composable
private fun SubtitlePreview(size: SubSize, background: SubBackground) {
    Box(
        Modifier.fillMaxWidth().height(D.previewHeight)
            .background(Brush.verticalGradient(listOf(Color(0xFF2A211B), Color(0xFF0B0908))), KitShape)
            .border(1.dp, Ink.Border, KitShape),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val fontSize = D.previewText[size.ordinal]
        val shadow = if (background == SubBackground.NONE) Shadow(Color.Black, blurRadius = 4f) else null
        Text(
            "Przykładowy napis do podglądu",
            style = Typo.Body.copy(fontSize = fontSize, lineHeight = fontSize * 1.3f, color = Color.White, shadow = shadow),
            modifier = Modifier.padding(bottom = D.gap)
                .background(Color.Black.copy(alpha = background.alpha), RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Odtwarzacz
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun PlayerPanel(s: SettingsState) {
    PanelBody(SettingsCategory.PLAYER, "Dźwięk i odtwarzanie kolejnych odcinków.") {
        ChoiceRow(
            "Język dźwięku w plikach MULTi",
            "Dotyczy plików z kilkoma ścieżkami dźwięku",
            AudioPref.entries, AppSettings.audioPref, { it.label }, AppSettings::setAudio,
            firstModifier = Modifier.focusRequester(s.panelEntry),
        )
        ToggleRow("Następny odcinek automatycznie", "Po odcinku serialu następny włącza się sam po odliczaniu", AppSettings.autoNextEpisode, AppSettings::setAutoNext)
        ParagraphText(if (LocalMobile.current) "W trakcie filmu dźwięk i napisy zmienisz w panelu Dźwięk w odtwarzaczu" else "W trakcie filmu dźwięk i napisy zmienisz klawiszem ▼, w panelu Dźwięk")
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Aplikacja
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun AppPanel(s: SettingsState) {
    val mode = rememberLinkMode()
    PanelBody(
        SettingsCategory.APP, "Wersja ${BuildConfig.VERSION_NAME}" + if (BuildConfig.DEBUG) " - debug" else "",
        bottom = {
            LinkOrQr(Links.DISCORD, "Napisz na Discordzie", Modifier.fillMaxWidth(), title = "Coś nie działa?", caption = if (mode == LinkMode.QR) "Napisz na Discordzie" else "Napisz do nas na Discordzie.", mode = mode)
            // the result of "Sprawdź aktualizacje" (or an update on offer), right above the button
            val status = if (Updater.ui != null) "Dostępna jest nowsza wersja" else s.appNote
            if (status != null) ParagraphText(status)
            ActionBar(s, Action(if (Updater.checking) "Sprawdzam…" else "Sprawdź aktualizacje", s.onCheckUpdate, enabled = !Updater.checking, entry = true))
        },
    ) {
        SectionLabel("Dostawcy z uwagami")
        val notes = providerNoteList(s.rows.orEmpty(), AppSettings.providerNotes, ProviderUpdates.notes)
        when {
            s.rows == null -> SettingRow("Ładowanie…")
            notes.isEmpty() -> SettingRow("Brak uwag")
            else -> notes.forEach { (name, note) -> SettingRow(name, note) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Wesprzyj projekt
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun SupportPanel() {
    val mode = rememberLinkMode()
    val text = "Wkładamy w Cineo dużo pracy i dokładamy do niej z własnego portfela. Jeśli chcesz pomóc w rozwoju, możesz nas wesprzeć. Osoby, które nas wspierają, dostają specjalną rangę na naszym Discordzie."
    if (mode == LinkMode.QR && LocalPanelFixed.current) {
        // TV: the two QR tiles fill the whole height under the text
        PanelBody(SettingsCategory.SUPPORT, "Cineo jest aplikacją open-source.", scrollable = false) {
            ParagraphText(text, strong = true)
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(D.gap)) {
                QrTile(Links.SUPPORT, "Wesprzyj", Modifier.weight(1f).fillMaxHeight())
                QrTile(Links.DISCORD, "Discord", Modifier.weight(1f).fillMaxHeight())
            }
        }
        return
    }
    PanelBody(SettingsCategory.SUPPORT, "Cineo jest aplikacją open-source.") {
        ParagraphText(text, strong = true)
        TileRow { m ->
            LinkOrQr(Links.SUPPORT, "Wesprzyj", m, title = "Wesprzyj", caption = "Wybierz kwotę na stronie wsparcia.", mode = mode)
            LinkOrQr(Links.DISCORD, "Dołącz na Discorda", m, title = "Discord", mode = mode)
        }
    }
}
