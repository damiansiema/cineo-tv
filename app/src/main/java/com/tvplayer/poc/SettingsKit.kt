package com.tvplayer.poc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.launch

// The one set of building blocks every Settings panel is made of (sizes: SettingsDimens). Rows, tiles and buttons share
// the same radius (12 dp), fill and 1 dp border; focus is the thin light ring of [Focusable].

private val D: SettingsDimens @Composable get() = LocalSettingsDimens.current
internal val KitShape = RoundedCornerShape(12.dp)

/** Same look for every row / tile: the row fill and a 1 dp border. */
@Composable
internal fun Modifier.kitTile(): Modifier = background(RowFill, KitShape).border(1.dp, Ink.Border, KitShape)

// ---------------------------------------------------------------------------------------------------------------
// panel frame
// ---------------------------------------------------------------------------------------------------------------

/** Icon square, title, description and a 1 dp line under them. */
@Composable
internal fun PanelHeader(cat: SettingsCategory, text: String) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconSquare(cat.icon(), D.headerIconBox, D.headerIcon)
            Spacer(Modifier.width(D.gap * 1.3f))
            Column(Modifier.weight(1f)) {
                Text(cat.title, style = Typo.Title.copy(fontSize = D.headerTitle, lineHeight = D.headerTitle * 1.18f))
                Text(text, style = Typo.BodySecondary.copy(fontSize = D.headerText, lineHeight = D.headerText * 1.35f))
            }
        }
        Spacer(Modifier.height(D.gap))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Border))
    }
}

/**
 * A whole panel: [PanelHeader], then [content] from the top (all [SettingsDimens.gap] apart), free space, then [bottom]
 * (paragraph / QR tiles / [ActionBar]) at the bottom. With a fixed panel height the content scrolls by itself above the
 * bottom part (focus moves bring rows into view; ▼ / ▲ with nothing more to focus scroll the rest of the text).
 */
@Composable
internal fun PanelBody(
    cat: SettingsCategory,
    text: String,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val gap = D.gap
    if (!LocalPanelFixed.current) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
            PanelHeader(cat, text)
            content()
            if (bottom != null) { Spacer(Modifier.height(gap)); bottom() }
        }
        return
    }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxSize()) {
        PanelHeader(cat, text)
        // not scrollable: the content gets the panel's whole height (children may take a weight to fill it)
        if (!scrollable) Column(Modifier.weight(1f).fillMaxWidth().padding(top = gap), verticalArrangement = Arrangement.spacedBy(gap), content = content)
        else Column(
            Modifier.weight(1f).fillMaxWidth()
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val down = e.key == Key.DirectionDown
                    if (!down && e.key != Key.DirectionUp) return@onPreviewKeyEvent false
                    if (focusManager.moveFocus(if (down) FocusDirection.Down else FocusDirection.Up)) return@onPreviewKeyEvent true
                    if ((down && scroll.canScrollForward) || (!down && scroll.canScrollBackward)) scope.launch { scroll.animateScrollBy(if (down) 120f else -120f) }
                    true
                }
                .verticalScroll(scroll)
                .padding(top = gap, bottom = 3.dp),
            verticalArrangement = Arrangement.spacedBy(gap),
            content = content,
        )
        if (bottom != null) Column(Modifier.fillMaxWidth().padding(top = gap), verticalArrangement = Arrangement.spacedBy(gap), content = bottom)
    }
}

// ---------------------------------------------------------------------------------------------------------------
// rows
// ---------------------------------------------------------------------------------------------------------------

/**
 * The one row: title (+ caption) on the left, a control on the right ([trailing]). With [onClick] the whole row is focusable
 * (switches, arrows); without it only the controls inside [trailing] are.
 */
@Composable
internal fun SettingRow(
    title: String,
    caption: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    onFocus: (Boolean) -> Unit = {},
    /** A quiet accent note after " · " ("wymaga zalogowania"): on the title line on TV, on the caption line on a phone. */
    note: String? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val d = D
    val alpha = if (enabled) 1f else 0.45f
    val row: @Composable (Modifier) -> Unit = { m ->
        Row(
            m.fillMaxWidth().heightIn(min = d.rowHeight).kitTile().padding(horizontal = d.rowPadH, vertical = d.rowPadV),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoxWithConstraints(Modifier.weight(1f)) {
                val titleStyle = Typo.Label.copy(fontSize = d.rowText, lineHeight = d.rowText * 1.25f, fontWeight = FontWeight.SemiBold)
                val captionStyle = Typo.Caption.copy(fontSize = d.rowCaption, lineHeight = d.rowCaption * 1.3f)
                val noteSpan = SpanStyle(color = Ink.Accent.copy(alpha = alpha), fontWeight = FontWeight.Normal)
                val noteTitle = noteSpan.copy(fontSize = d.rowText * 0.94f)
                fun withNote(base: String, span: SpanStyle) = buildAnnotatedString { append(base); withStyle(span) { append(" · $note") } }
                // where the note goes: on the title line if it fits in one line, else on the caption line, else the caption
                // shows the note alone (the row never grows and nothing is cut in the middle of a word)
                val measurer = rememberTextMeasurer()
                val widthPx = constraints.maxWidth
                fun fits(t: androidx.compose.ui.text.AnnotatedString, st: androidx.compose.ui.text.TextStyle) =
                    !measurer.measure(t, st, maxLines = 1, constraints = androidx.compose.ui.unit.Constraints(maxWidth = widthPx)).hasVisualOverflow
                val place = when {
                    note == null -> 0
                    !com.tvplayer.poc.LocalMobile.current || caption == null -> 1
                    fits(withNote(title, noteTitle), titleStyle) -> 1
                    fits(withNote(caption, noteSpan), captionStyle) -> 2
                    else -> 3
                }
                Column {
                    Text(if (place == 1) withNote(title, noteTitle) else androidx.compose.ui.text.AnnotatedString(title), style = titleStyle, color = Ink.TextPrimary.copy(alpha = alpha), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val cap = when (place) {
                        2 -> withNote(caption!!, noteSpan)
                        3 -> buildAnnotatedString { withStyle(noteSpan) { append(note!!) } }
                        else -> caption?.let { androidx.compose.ui.text.AnnotatedString(it) }
                    }
                    if (cap != null) Text(cap, style = captionStyle, color = Ink.TextSecondary.copy(alpha = alpha))
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(d.gap))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(d.gap * 0.8f), content = trailing)
            }
        }
    }
    if (onClick != null && enabled) Focusable(onClick, modifier.fillMaxWidth(), radius = 12.dp, onFocus = onFocus) { row(Modifier) }
    else row(modifier)
}

/** A switch row; OK / tap anywhere on it toggles. */
@Composable
internal fun ToggleRow(title: String, caption: String?, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    SettingRow(title, caption, modifier, enabled, onClick = { onChange(!on) }) { SwitchVisual(on, enabled) }
}

/** Plain value on the right ("8 włączonych", "3"): normal weight, the same look as [StatusValue]'s text. */
@Composable
internal fun ValueText(text: String) {
    Text(text, style = valueStyle(), maxLines = 1)
}

/** The one style of every value / status on the right of a [SettingRow]: never bold. */
@Composable
private fun valueStyle() = Typo.Caption.copy(fontSize = D.rowCaption * 1.05f, color = Ink.TextPrimary, fontWeight = FontWeight.Normal)

/** Dot + text on the right ("● Połączony", "● Synchronizacja: 2 min temu"). */
@Composable
internal fun StatusValue(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(color)
        Spacer(Modifier.width(D.gap * 0.7f))
        Text(text, style = valueStyle(), maxLines = 1)
    }
}

/** Segmented choice on the right; every option is focusable. */
@Composable
internal fun <T> Segments(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, firstModifier: Modifier = Modifier) {
    val d = D
    val shape = RoundedCornerShape(9.dp)
    Row(
        Modifier.background(Ink.Base.copy(alpha = 0.6f), RoundedCornerShape(11.dp)).border(1.dp, Ink.Border, RoundedCornerShape(11.dp)).padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val toList = LocalCategoryEntry.current
        options.forEachIndexed { i, o ->
            val on = o == selected
            val leftToList = if (i == 0 && toList != null) Modifier.onPreviewKeyEvent { e ->
                e.key == Key.DirectionLeft && (e.type != KeyEventType.KeyDown || toList.tryFocus())
            } else Modifier
            Focusable({ onSelect(o) }, (if (i == 0) firstModifier else Modifier).then(leftToList), radius = 9.dp) {
                Box(
                    Modifier.height(d.segmentHeight).let { m -> if (on) m.background(Ink.Accent, shape) else m }.padding(horizontal = d.segmentPadH),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label(o), maxLines = 1, style = Typo.Label.copy(fontSize = d.segmentText, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), color = if (on) Ink.OnAccent else Ink.TextSecondary)
                }
            }
        }
    }
}

/** A row with a segmented choice (phone: the choice goes under the texts, there is no room beside them). */
@Composable
internal fun <T> ChoiceRow(
    title: String,
    caption: String?,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    firstModifier: Modifier = Modifier,
) {
    if (LocalMobile.current) {
        Column(Modifier.fillMaxWidth().kitTile().padding(horizontal = D.rowPadH, vertical = D.rowPadV * 1.4f)) {
            Text(title, style = Typo.Label.copy(fontSize = D.rowText, fontWeight = FontWeight.SemiBold))
            if (caption != null) Text(caption, style = Typo.Caption.copy(fontSize = D.rowCaption, lineHeight = D.rowCaption * 1.3f))
            Spacer(Modifier.height(D.gap * 0.7f))
            Segments(options, selected, label, onSelect, firstModifier)
        }
    } else SettingRow(title, caption) { Segments(options, selected, label, onSelect, firstModifier) }
}

/** Plain helper text: no frame, no fill. [strong] = the brighter body colour. */
@Composable
internal fun ParagraphText(text: String, modifier: Modifier = Modifier, strong: Boolean = false, color: Color? = null) {
    val size = if (strong) D.body else D.caption
    Text(text, style = Typo.Body.copy(fontSize = size, lineHeight = size * 1.4f, color = color ?: if (strong) Ink.TextPrimary else Ink.TextSecondary), modifier = modifier)
}

/** A small capitalised label above a group of rows. */
@Composable
internal fun SectionLabel(text: String) {
    Text(text.uppercase(), style = Typo.Overline.copy(fontSize = D.rowCaption, color = Ink.TextSecondary), modifier = Modifier.padding(top = D.gap * 0.3f))
}

// ---------------------------------------------------------------------------------------------------------------
// action bar
// ---------------------------------------------------------------------------------------------------------------

/** One button of an [ActionBar]. [entry]: ▶ on the category list lands here. */
internal class Action(
    val label: String,
    val onClick: () -> Unit,
    val primary: Boolean = true,
    val enabled: Boolean = true,
    val entry: Boolean = false,
    val badge: Boolean = false,
)

/** The panel's buttons in one row, all the same height: one = full width, two = half each. */
@Composable
internal fun ActionBar(s: SettingsState, vararg actions: Action) {
    val d = D
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(d.gap)) {
        actions.forEach { a ->
            val m = Modifier.weight(1f).let { if (a.entry) it.focusRequester(s.panelEntry) else it }
            // a disabled action (busy) stays focusable and only ignores OK: disabling the focused button would drop the focus
            Focusable({ if (a.enabled) a.onClick() }, m.height(d.buttonHeight), radius = 12.dp) {
                val base = if (a.primary) Modifier.background(Ink.Accent, KitShape) else Modifier.background(Ink.SurfaceHigh, KitShape).border(1.dp, Ink.BorderStrong, KitShape)
                val fg = (if (a.primary) Ink.OnAccent else Ink.TextPrimary).copy(alpha = if (a.enabled) 1f else 0.5f)
                Row(base.fillMaxSize().padding(horizontal = d.buttonPadH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = Typo.Label.copy(fontSize = d.buttonText, fontWeight = FontWeight.SemiBold), color = fg)
                    if (a.badge) {
                        Spacer(Modifier.width(d.gap * 0.8f))
                        Box(Modifier.size(d.buttonHeight * 0.45f).background(if (a.primary) Ink.OnAccent else Ink.Accent, CircleShape), contentAlignment = Alignment.Center) {
                            Text("!", style = Typo.Label.copy(fontSize = d.buttonText * 0.85f, fontWeight = FontWeight.Bold), color = if (a.primary) Ink.Accent else Ink.OnAccent)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// tiles
// ---------------------------------------------------------------------------------------------------------------

/** Equal tiles side by side (phone: one under another), all as tall as the tallest. */
@Composable
internal fun TileRow(content: @Composable (Modifier) -> Unit) {
    if (LocalMobile.current) Column(verticalArrangement = Arrangement.spacedBy(D.gap)) { content(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(D.gap)) { content(Modifier.weight(1f).fillMaxHeight()) }
}

/**
 * An external link as a tile (same fill, radius and border as a row): on a TV a QR code on the left with the title, caption and
 * short address on the right; on a phone / tablet the texts and a button that opens the browser.
 */
@Composable
fun LinkOrQr(
    url: String,
    buttonLabel: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    caption: String? = null,
    qrSize: androidx.compose.ui.unit.Dp = LocalSettingsDimens.current.qrApp,
    mode: LinkMode = rememberLinkMode(),
    /** The address printed next to the QR code; null = the short form of [url]. */
    shownUrl: String? = null,
) {
    val d = D
    val context = LocalContext.current
    val texts: @Composable ColumnScope.() -> Unit = {
        if (title != null) Text(title, style = Typo.Headline.copy(fontSize = d.rowText, lineHeight = d.rowText * 1.25f))
        if (caption != null) Text(caption, style = Typo.Caption.copy(fontSize = d.rowCaption, lineHeight = d.rowCaption * 1.3f))
        if (mode == LinkMode.QR) Text(shownUrl ?: shortUrl(url), style = Typo.Caption.copy(fontSize = d.rowCaption, lineHeight = d.rowCaption * 1.3f, color = Ink.TextPrimary))
    }
    if (mode == LinkMode.QR) {
        Row(modifier.kitTile().padding(d.rowPadH * 0.8f), verticalAlignment = Alignment.CenterVertically) {
            QrImage(url, Modifier.size(qrSize).background(Color.White, RoundedCornerShape(6.dp)).padding(2.dp))
            Spacer(Modifier.width(d.gap * 1.3f))
            Column(Modifier.weight(1f), content = texts)
        }
    } else {
        Column(modifier.kitTile().padding(d.rowPadH)) {
            texts()
            Spacer(Modifier.height(d.gap))
            Focusable({ openLink(context, url) }, Modifier.fillMaxWidth().height(d.buttonHeight), radius = 12.dp) {
                // secondary look: the panel's main action stays the only orange button
                Box(Modifier.fillMaxSize().background(Ink.SurfaceHigh, KitShape).border(1.dp, Ink.BorderStrong, KitShape), contentAlignment = Alignment.Center) {
                    Text(buttonLabel, style = Typo.Label.copy(fontSize = d.buttonText, fontWeight = FontWeight.SemiBold), color = Ink.TextPrimary, maxLines = 1)
                }
            }
        }
    }
}

/**
 * A QR tile that fills the height it is given: title at the top, the code centred (as big as the space allows, within
 * [SettingsDimens.qrTileMin]..[SettingsDimens.qrTileMax]) and the short address at the bottom.
 */
@Composable
internal fun QrTile(url: String, title: String, modifier: Modifier = Modifier) {
    val d = D
    Column(modifier.kitTile().padding(d.rowPadH), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = Typo.Headline.copy(fontSize = d.linkTitle, lineHeight = d.linkTitle * 1.25f))
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(vertical = d.gap), contentAlignment = Alignment.Center) {
            val qr = minOf(maxWidth, maxHeight).coerceIn(d.qrTileMin, d.qrTileMax)
            QrImage(url, Modifier.size(qr).background(Color.White, RoundedCornerShape(8.dp)).padding(4.dp))
        }
        Text(shortUrl(url), style = Typo.Caption.copy(fontSize = d.rowCaption, lineHeight = d.rowCaption * 1.3f, color = Ink.TextSecondary), maxLines = 1)
    }
}
