package com.tvplayer.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTheme
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.ThemeState
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SITE = "cineo-tv.pages.dev"

/** The right-hand panel of one category. */
@Composable
internal fun CategoryPanel(cat: SettingsCategory, s: SettingsState) {
    when (cat) {
        SettingsCategory.ACCOUNT -> AccountPanel(s)
        SettingsCategory.PROVIDERS -> ProvidersPanel(s)
        SettingsCategory.TORBOX -> TorBoxPanel(s)
        SettingsCategory.THEMES -> ThemesPanel(s)
        SettingsCategory.SUBTITLES -> SubtitlesPanel(s)
        SettingsCategory.PLAYER -> PlayerPanel(s)
        SettingsCategory.APP -> AppPanel(s)
        SettingsCategory.SUPPORT -> SupportPanel(s)
    }
}

/** The sizes of the current screen (TV or touch), see [SettingsDimens]. */
private val D: SettingsDimens @Composable get() = LocalSettingsDimens.current

/**
 * Header + sections, all [SettingsDimens.gap] apart. TV: with [pinLast] the last section (the main buttons) sits at the bottom
 * of the panel ([PanelArrangement]). Touch: sections simply follow one another.
 */
@Composable
private fun PanelBody(cat: SettingsCategory, text: String, s: SettingsState, pinLast: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = LocalPanelHeight.current),
        verticalArrangement = PanelArrangement(D.gap, pinLast && !s.compact),
    ) {
        PanelHeader(cat, text, s.compact)
        content()
    }
}

/** Side by side on the TV, one under another on a phone. */
@Composable
private fun Cells(compact: Boolean, content: @Composable (Modifier) -> Unit) {
    if (compact) Column(verticalArrangement = Arrangement.spacedBy(D.gap)) { content(Modifier.fillMaxWidth()) }
    else Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(D.gap)) { content(Modifier.weight(1f).fillMaxHeight()) }
}

// ---------------------------------------------------------------------------------------------------------------
// Konto Cineo
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun AccountPanel(s: SettingsState) {
    val context = LocalContext.current
    PanelBody(SettingsCategory.ACCOUNT, "Twoi dostawcy, klucz TorBox i ustawienia na każdym urządzeniu.", s, pinLast = true) {
        if (!s.signedIn) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))
            // the ticked points read as one list: tighter than the gap between sections
            Column(verticalArrangement = Arrangement.spacedBy(D.listGap)) {
                listOf(
                    "Dostawców włączasz raz na stronie, aplikacja pobiera je sama",
                    "Klucz TorBox przekazywany bez wpisywania pilotem",
                    "Te same ustawienia na każdym urządzeniu",
                ).forEach { t ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SIconView(SIcon.Check, Ink.Accent, D.icon)
                        Spacer(Modifier.width(12.dp))
                        Text(t, style = Typo.Body.copy(fontSize = D.body, lineHeight = D.body * 1.3f))
                    }
                }
            }
            Cells(s.compact) { m ->
                if (s.compact) { // phone / tablet: the login page opens in the browser, no code to type
                    StepCard("1", "Wybierz „Zaloguj”, otworzy się strona logowania", m)
                    StepCard("2", "Zaloguj się na $SITE i zatwierdź to urządzenie", m)
                } else {
                    StepCard("1", "Wybierz „Zaloguj”, pokażemy kod", m)
                    StepCard("2", "Wpisz go na $SITE/link lub zeskanuj kod telefonem", m)
                }
                StepCard("3", "Gotowe", m)
            }
            val signUp = "Nie masz konta? Założysz je za darmo na $SITE"
            if (s.compact) {
                SButton("Zaloguj kontem Cineo", s.onLogin, Modifier.focusRequester(s.panelEntry), BtnKind.Primary)
                Text(signUp, style = Typo.Caption.copy(fontSize = D.caption, lineHeight = D.caption * 1.3f))
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                SButton("Zaloguj kontem Cineo", s.onLogin, Modifier.focusRequester(s.panelEntry), BtnKind.Primary)
                Spacer(Modifier.width(18.dp))
                Text(signUp, style = Typo.Caption.copy(fontSize = D.caption, lineHeight = D.caption * 1.3f), modifier = Modifier.weight(1f))
            }
        } else {
            val syncing = CineoAccount.syncing
            var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
            PanelCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconSquare(SIcon.User, D.headerIconBox, D.headerIcon)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Zalogowano jako", style = Typo.Caption.copy(fontSize = D.caption))
                        Text("Konto Cineo", style = Typo.Headline.copy(fontSize = D.linkTitle, lineHeight = D.linkTitle * 1.3f))
                    }
                    if (!s.compact) SyncLine(syncing, now)
                }
                if (s.compact) { Spacer(Modifier.height(8.dp)); SyncLine(syncing, now) }
            }
            Cells(s.compact) { m ->
                s.rows?.let { StatCard(enabledCount(it).toString(), "dostawców włączonych", m) }
                val tb = TorBox.apiKey.isNotBlank()
                StatCard(if (tb) "Tak" else "Nie", if (tb) "TorBox połączony" else "TorBox niepołączony", m)
            }
            NoteBox(noteText("Dostawcami, urządzeniami i kluczem TorBox zarządzasz na " to false, SITE to true))
            CineoAccount.status?.takeIf { it.first }?.let { (_, msg) ->
                Text(msg, style = Typo.Caption.copy(fontSize = D.caption), color = Ink.Danger, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SButton(if (syncing) "Synchronizuję…" else "Synchronizuj teraz", { CineoAccount.syncNow(context) }, Modifier.focusRequester(s.panelEntry), BtnKind.Primary, enabled = !syncing)
                SButton("Wyloguj", { CineoAccount.logout() })
            }
        }
    }
}

@Composable
private fun SyncLine(syncing: Boolean, now: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(if (syncing) Ink.Accent else StatusOk)
        Spacer(Modifier.width(8.dp))
        val ago = syncAgo(now, CineoAccount.lastSyncMs)
        Text(
            when { syncing -> "Synchronizuję…"; ago != null -> "Synchronizacja: $ago"; else -> "Jeszcze nie zsynchronizowano" },
            style = Typo.Caption.copy(fontSize = D.caption, color = Ink.TextPrimary),
        )
    }
}

@Composable
private fun StepCard(number: String, text: String, modifier: Modifier) {
    Column(modifier.background(RowFill, SCardShape).border(1.dp, Ink.Border, SCardShape).padding(D.stepPad), verticalArrangement = Arrangement.spacedBy(D.gap * 0.5f)) {
        Text(number, style = Typo.Title.copy(fontSize = D.stepNumber, lineHeight = D.stepNumber * 1.3f, color = Ink.Accent))
        Text(text, style = Typo.Body.copy(fontSize = D.rowText, lineHeight = D.rowText * 1.3f))
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier) {
    Column(modifier.background(RowFill, SCardShape).border(1.dp, Ink.Border, SCardShape).padding(horizontal = D.cardPad * 1.2f, vertical = D.cardPad * 0.8f)) {
        Text(value, style = Typo.Title.copy(fontSize = D.statValue, lineHeight = D.statValue * 1.3f, color = Ink.Accent))
        Text(label, style = Typo.Body.copy(fontSize = D.rowText, lineHeight = D.rowText * 1.3f))
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Dostawcy (the same list, switches and buttons as before)
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun ProvidersPanel(s: SettingsState) {
    val rows = s.rows
    val count = rows?.size ?: 0
    PanelBody(SettingsCategory.PROVIDERS, if (rows == null) "Ładowanie…" else "$count " + (if (count == 1) "wykryte źródło" else "wykrytych źródeł") + " filmów i seriali.", s) {
        var entryUsed = false
        if (!s.signedIn) {
            val install = @Composable { SButton("Zainstaluj domyślne repozytorium", s.onInstallDefault, Modifier.focusRequester(s.panelEntry), enabled = !s.busy) }
            val update = @Composable { SButton("Aktualizuj dostawców", s.onUpdateProviders, enabled = !s.busy) }
            if (s.compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { install(); update() }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { install(); update() }
            entryUsed = true
            s.repoNote?.let { (isErr, msg) -> Text(msg, style = Typo.Caption.copy(fontSize = D.caption), color = if (isErr) Ink.Danger else StatusOk, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        }
        s.listNote?.let { (isErr, msg) -> Text(msg, style = Typo.Caption.copy(fontSize = D.caption), color = if (isErr) Ink.Danger else StatusOk, maxLines = 3, overflow = TextOverflow.Ellipsis) }
        when {
            rows == null -> Text("Ładowanie…", style = Typo.Caption)
            rows.isEmpty() -> Text(
                if (s.signedIn) "Brak dostawców na koncie. Dodaj je na stronie $SITE." else "Brak dostawców. Wybierz „Zainstaluj domyślne repozytorium”.",
                style = Typo.BodySecondary.copy(fontSize = D.rowText),
            )
            else -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEachIndexed { i, r ->
                    ProviderRowItem(r, { s.onToggle(r, it) }, { s.onConfig(r) }, entry = if (i == 0 && !entryUsed) s.panelEntry else null)
                }
            }
        }
        Text("Dostawców włączasz i wyłączasz też na $SITE.", style = Typo.Caption.copy(fontSize = D.caption))
    }
}

@Composable
private fun ProviderRowItem(row: ProviderRow, onToggle: (Boolean) -> Unit, onConfig: () -> Unit, entry: androidx.compose.ui.focus.FocusRequester?) {
    // The row itself is not focusable: the gear and the switch are; whichever gets focus scrolls the whole row into view.
    val bring = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val onChildFocus: (Boolean) -> Unit = { if (it) scope.launch { bring.bringIntoView() } }
    Row(
        Modifier.fillMaxWidth().heightIn(min = D.rowHeight).bringIntoViewRequester(bring)
            .background(RowFill, SRowShape).border(1.dp, Ink.Border, SRowShape).padding(horizontal = D.rowPadH, vertical = D.rowPadV * 0.6f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, style = Typo.Headline.copy(fontSize = D.body, lineHeight = D.body * 1.3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.filename, style = Typo.Caption.copy(fontSize = D.caption, lineHeight = D.caption * 1.3f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        val switchMod = if (entry != null && !row.requiresConfig) Modifier.focusRequester(entry) else Modifier
        if (row.requiresConfig) {
            Focusable(onConfig, (if (entry != null) Modifier.focusRequester(entry) else Modifier).size(width = D.switchW, height = D.segmentHeight), radius = 9.dp, onFocus = onChildFocus) {
                Box(Modifier.size(width = D.switchW, height = D.segmentHeight).background(Ink.SurfaceHigh, RoundedCornerShape(9.dp)).border(1.dp, Ink.BorderStrong, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                    Text("⚙", style = Typo.Label.copy(fontSize = D.body, fontWeight = FontWeight.SemiBold))
                }
            }
            Spacer(Modifier.width(10.dp))
        }
        Focusable({ onToggle(!row.enabled) }, switchMod, radius = 12.dp, onFocus = onChildFocus) { SwitchVisual(row.enabled) }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// TorBox
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun TorBoxPanel(s: SettingsState) {
    val context = LocalContext.current
    val connected = TorBox.apiKey.isNotBlank()
    // TV: the main button sits at the bottom of the panel; phone: inside the status card, as before
    val inCard = s.compact
    PanelBody(SettingsCategory.TORBOX, "Twoje pliki TorBox jako źródła do odtwarzania.", s, pinLast = true) {
        if (connected) {
            val fromAccount = remember(TorBox.apiKey) { TorBox.keyFromAccount }
            val manage = @Composable { SButton("Zarządzaj plikami", s.onTorBox, Modifier.focusRequester(s.panelEntry), BtnKind.Primary) }
            StatusCard(
                ok = true, title = "Połączony",
                text = if (fromAccount) "Klucz został przekazany z Twojego konta Cineo." else "Klucz API jest zapisany na tym urządzeniu.",
                compact = s.compact,
                action = if (inCard) manage else null,
            )
            ToggleRow("Pokazuj pliki TorBox jako źródła", "Twoje pliki pojawiają się obok źródeł od dostawców", AppSettings.showTorBoxSources, AppSettings::setShowTorBox)
            NoteBox(noteText("Klucz API zmienisz na " to false, SITE to true, " w zakładce Konto → TorBox." to false))
            if (!inCard) manage()
        } else {
            val text = if (s.signedIn) "Klucz API wklejasz na stronie $SITE w zakładce Konto → TorBox. Aplikacja odbierze go przy synchronizacji. Nie wpisujesz go pilotem."
            else "TorBoxa dodajesz przez konto Cineo. Zaloguj się kontem, a klucz API wklejasz na stronie $SITE w zakładce Konto → TorBox. Nie wpisujesz go pilotem."
            val action = @Composable {
                if (s.signedIn) SButton(if (CineoAccount.syncing) "Synchronizuję…" else "Synchronizuj teraz", { CineoAccount.syncNow(context) }, Modifier.focusRequester(s.panelEntry), BtnKind.Primary, enabled = !CineoAccount.syncing)
                else SButton("Zaloguj kontem Cineo", { s.onSelect(SettingsCategory.ACCOUNT) }, Modifier.focusRequester(s.panelEntry), BtnKind.Primary)
            }
            StatusCard(ok = false, title = "Niepołączony", text = text, compact = s.compact, action = if (inCard) action else null)
            ToggleRow("Pokazuj pliki TorBox jako źródła", "Dostępne po połączeniu TorBoxa", AppSettings.showTorBoxSources, {}, enabled = false)
            ToggleRow("Zarządzaj plikami TorBox", "Dostępne po połączeniu TorBoxa", false, {}, enabled = false, showSwitch = false)
            if (!inCard) action()
        }
    }
}

@Composable
private fun StatusCard(ok: Boolean, title: String, text: String, compact: Boolean, action: (@Composable () -> Unit)?) {
    PanelCard {
        val texts = @Composable {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (ok) StatusOk else Ink.TextTertiary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = Typo.Headline.copy(fontSize = D.linkTitle, lineHeight = D.linkTitle * 1.3f))
            }
            Text(text, style = Typo.Caption.copy(fontSize = D.caption, lineHeight = D.caption * 1.3f), modifier = Modifier.padding(top = 4.dp))
        }
        if (action == null) texts()
        else if (compact) { texts(); Spacer(Modifier.height(12.dp)); action() }
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { texts() }
            Spacer(Modifier.width(16.dp))
            action()
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Motywy / Napisy / Odtwarzacz (filled in by the next steps)
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun ThemesPanel(s: SettingsState) {
    PanelBody(SettingsCategory.THEMES, "Jak wygląda Cineo na Twoim ekranie. Zmiana działa od razu.", s) {
        Cells(s.compact) { m ->
            AppTheme.entries.forEachIndexed { i, t ->
                ThemeCard(t, t == ThemeState.theme, { AppSettings.setTheme(t) }, if (i == 0) m.focusRequester(s.panelEntry) else m)
            }
        }
        NoteBox(noteText("Motyw zmienia tło, kafelki i ramki. Kolor akcentu i tekst zostają bez zmian." to false))
    }
}

/** A theme with a small preview of its background and tiles; the active one has an orange frame and a tick. */
@Composable
private fun ThemeCard(theme: AppTheme, active: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Focusable(onClick, modifier, radius = 14.dp) {
        val p = theme.palette
        Column(
            Modifier.fillMaxWidth().fillMaxHeight().background(RowFill, SCardShape)
                .border(if (active) 2.dp else 1.dp, if (active) Ink.Accent else Ink.Border, SCardShape).padding(12.dp),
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
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(theme.label, style = Typo.Headline.copy(fontSize = D.body, lineHeight = D.body * 1.3f))
                    Text(theme.caption, style = Typo.Caption.copy(fontSize = D.caption, lineHeight = D.caption * 1.3f))
                }
                if (active) Box(Modifier.size(22.dp).background(Ink.Accent, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) {
                    SIconView(SIcon.Check, Ink.OnAccent, 14.dp)
                }
            }
        }
    }
}

@Composable
private fun SubtitlesPanel(s: SettingsState) {
    PanelBody(SettingsCategory.SUBTITLES, "Wygląd i język napisów w odtwarzaczu.", s) {
        ToggleRow(
            "Włączaj napisy automatycznie dla źródeł angielskich", "Przy lektorze i dubbingu napisy nie są włączane",
            AppSettings.autoSubtitles, AppSettings::setAutoSubs, Modifier.focusRequester(s.panelEntry),
        )
        ChoiceRow("Język napisów", "Szukane automatycznie dla źródeł angielskich", SubLang.entries, AppSettings.subLang, { it.label }, AppSettings::setSubLanguage, stacked = s.compact)
        ChoiceRow("Rozmiar", null, SubSize.entries, AppSettings.subSize, { it.label }, AppSettings::setSubtitleSize, stacked = s.compact)
        ChoiceRow("Tło napisów", null, SubBackground.entries, AppSettings.subBackground, { it.label }, AppSettings::setSubtitleBackground, stacked = s.compact)
        Overline("Podgląd")
        SubtitlePreview(AppSettings.subSize, AppSettings.subBackground)
    }
}

/** A dark "frame" with a sample line in the chosen size and background (roughly as it looks over a film). */
@Composable
private fun SubtitlePreview(size: SubSize, background: SubBackground) {
    val shape = SCardShape
    Box(
        Modifier.fillMaxWidth().height(D.previewHeight)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF2A211B), Color(0xFF0B0908))), shape)
            .border(1.dp, Ink.Border, shape),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val fontSize = D.previewText[size.ordinal]
        val shadow = if (background == SubBackground.NONE) androidx.compose.ui.graphics.Shadow(Color.Black, blurRadius = 4f) else null
        Text(
            "Przykładowy napis do podglądu",
            style = Typo.Body.copy(fontSize = fontSize, lineHeight = fontSize * 1.3f, color = Color.White, shadow = shadow),
            modifier = Modifier.padding(bottom = D.gap)
                .background(Color.Black.copy(alpha = background.alpha), RoundedCornerShape(4.dp))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun PlayerPanel(s: SettingsState) {
    PanelBody(SettingsCategory.PLAYER, "Dźwięk i odtwarzanie kolejnych odcinków.", s) {
        ChoiceRow(
            "Język dźwięku w plikach MULTi",
            "Dotyczy plików z kilkoma ścieżkami dźwięku (np. z TorBox lub xt7). Źródła z lektorem lub dubbingiem zostają bez zmian",
            AudioPref.entries, AppSettings.audioPref, { it.label }, AppSettings::setAudio,
            stacked = s.compact, firstModifier = Modifier.focusRequester(s.panelEntry),
        )
        ToggleRow("Następny odcinek automatycznie", "Po odcinku serialu następny włącza się sam po odliczaniu", AppSettings.autoNextEpisode, AppSettings::setAutoNext)
        NoteBox(noteText(if (s.compact) "W trakcie filmu dźwięk i napisy zmienisz w panelu Dźwięk w odtwarzaczu" to false else "W trakcie filmu dźwięk i napisy zmienisz klawiszem ▼, w panelu Dźwięk" to false))
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Aplikacja
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun AppPanel(s: SettingsState) {
    PanelBody(SettingsCategory.APP, "Wersja, aktualizacje i pomoc.", s, pinLast = true) {
        PanelCard {
            val status = when {
                Updater.checking -> "Sprawdzam…"
                Updater.ui != null -> "Dostępna jest nowsza wersja"
                else -> s.appNote
            }
            val texts = @Composable {
                Text("Cineo ${BuildConfig.VERSION_NAME}", style = Typo.Headline.copy(fontSize = D.linkTitle, lineHeight = D.linkTitle * 1.3f))
                if (status != null) Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(if (status.startsWith("Masz najnowszą")) StatusOk else Ink.Accent)
                    Spacer(Modifier.width(8.dp))
                    Text(status, style = Typo.Caption.copy(fontSize = D.caption))
                }
            }
            val button = @Composable { SButton("Sprawdź aktualizacje", s.onCheckUpdate, Modifier.focusRequester(s.panelEntry), enabled = !Updater.checking) }
            // TV: the button sits at the bottom of the panel; phone: here, as before
            if (s.compact) { texts(); Spacer(Modifier.height(12.dp)); button() } else texts()
        }
        Overline("Dostawcy z uwagami")
        val notes = AppSettings.providerNotes
        if (notes.isEmpty()) PanelCard { Text("Brak uwag", style = Typo.Caption.copy(fontSize = D.rowText)) }
        else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            notes.entries.sortedBy { it.key }.forEach { (name, note) ->
                Row(
                    Modifier.fillMaxWidth().background(RowFill, SRowShape).border(1.dp, Ink.Border, SRowShape).padding(horizontal = D.rowPadH, vertical = D.rowPadV * 1.3f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusDot(Color(0xFFF0A63A))
                    Spacer(Modifier.width(12.dp))
                    Text(noteText(name to true, " $note" to false), style = Typo.Body.copy(fontSize = D.body, lineHeight = D.body * 1.3f, color = Ink.TextSecondary))
                }
            }
        }
        Text("Lista tworzy się sama na podstawie odpowiedzi dostawców. To nie są błędy aplikacji.", style = Typo.Caption.copy(fontSize = D.caption))
        val mode = rememberLinkMode()
        // TV: help and privacy side by side, so the panel fits the screen without scrolling
        Cells(s.compact) { m ->
            PanelCard(m) {
                LinkOrQr(
                    Links.DISCORD, "Napisz na Discordzie",
                    title = "Coś nie działa?",
                    caption = if (mode == LinkMode.QR) "Napisz na Discordzie" else "Napisz do nas na Discordzie.",
                    mode = mode,
                )
            }
            PanelCard(m) {
                LinkOrQr(
                    Links.PRIVACY, "Polityka prywatności",
                    title = "Polityka prywatności",
                    caption = if (mode == LinkMode.QR) null else "Polityka prywatności jest na stronie $SITE.", // TV: just the address
                    mode = mode,
                )
            }
        }
        if (!s.compact) SButton("Sprawdź aktualizacje", s.onCheckUpdate, Modifier.focusRequester(s.panelEntry), enabled = !Updater.checking)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Wesprzyj projekt
// ---------------------------------------------------------------------------------------------------------------

@Composable
private fun SupportPanel(s: SettingsState) {
    val mode = rememberLinkMode()
    PanelBody(SettingsCategory.SUPPORT, "Cineo jest aplikacją open-source.", s) {
        Text(
            "Wkładamy w Cineo dużo pracy i dokładamy do niej z własnego portfela. Jeśli chcesz pomóc w rozwoju, możesz nas wesprzeć.",
            style = Typo.Body.copy(fontSize = D.body, lineHeight = D.body * 1.3f),
        )
        NoteBox(noteText("Osoby, które nas wspierają, dostają " to false, "specjalną rangę na naszym Discordzie" to true, "." to false), icon = SIcon.Heart)
        Cells(s.compact) { m ->
            PanelCard(m) {
                LinkOrQr(
                    Links.SUPPORT, "Wesprzyj",
                    title = "Wesprzyj",
                    caption = if (mode == LinkMode.QR) "Zeskanuj kod telefonem i wybierz kwotę." else "Wybierz kwotę na stronie wsparcia.",
                    qrSize = D.qrSupport, mode = mode,
                )
            }
            PanelCard(m) {
                LinkOrQr(Links.DISCORD, "Dołącz na Discorda", title = "Dołącz na Discorda", qrSize = D.qrSupport, mode = mode)
            }
        }
        Text("Wsparcie jest w pełni dobrowolne. Aplikacja działa tak samo dla każdego.", style = Typo.Caption.copy(fontSize = D.caption))
    }
}
