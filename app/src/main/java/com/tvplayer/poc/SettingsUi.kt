package com.tvplayer.poc

import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Typo

// Building blocks of the Settings screen (mockups: design/ustawienia). Focus = a thin light ring (2 dp), never a zoom.

internal val SCardShape = RoundedCornerShape(14.dp)
internal val SRowShape = RoundedCornerShape(12.dp)
internal val SBtnShape = RoundedCornerShape(10.dp)
/** Rows inside the panel: a touch lighter than the panel's surface. */
internal val RowFill: Color get() = Ink.Row
internal val FocusRing = Color(0xFFF3EEE8)
internal val NoteFill = Color(0x14F2762E)    // orange 8 %
internal val NoteBorder = Color(0x40F2762E)  // orange 25 %
internal val StatusOk = Color(0xFF5DBE8A)

/** The focus look shared by every control here: a 2 dp light ring drawn just outside the shape. */
internal fun Modifier.focusRing(focused: Boolean, radius: Dp): Modifier = drawBehind {
    if (!focused) return@drawBehind
    val w = 2.dp.toPx()
    drawRoundRect(FocusRing, Offset(-w / 2, -w / 2), Size(size.width + w, size.height + w), CornerRadius(radius.toPx() + w / 2), style = Stroke(w))
}

/** Focusable + clickable without the tv-material Surface (which draws its own grey focus). */
@Composable
internal fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    radius: Dp = 10.dp,
    enabled: Boolean = true,
    onFocus: (Boolean) -> Unit = {},
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .focusRing(focused, radius)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, enabled = enabled, onClick = onClick),
    ) { content(focused) }
}

// ---------------------------------------------------------------------------------------------------------------
// icons (24 x 24 stroke paths)
// ---------------------------------------------------------------------------------------------------------------

enum class SIcon(val d: String) {
    User("M8 8a4 4 0 1 0 8 0a4 4 0 1 0 -8 0 M4.5 20c0.6-3.6 3.6-5.5 7.5-5.5s6.9 1.9 7.5 5.5"),
    Layers("M12 3.5 L21.5 8.5 L12 13.5 L2.5 8.5 Z M2.5 13 L12 18 L21.5 13"),
    Download("M12 4v11 M7 10.5l5 4.5 5-4.5 M5 20h14"),
    Palette("M12 3a9 9 0 1 0 0 18c1.1 0 1.9-0.8 1.9-1.9 0-0.5-0.2-0.9-0.5-1.3-0.3-0.3-0.5-0.8-0.5-1.3 0-1.1 0.9-1.9 1.9-1.9h2.3c2.6 0 4.9-2.2 4.9-4.9C22 6.9 17.5 3 12 3Z M7 11.5h0.01 M9.5 7.5h0.01 M14.5 7.5h0.01"),
    Subtitles("M5 5h14a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2V7a2 2 0 0 1 2 -2Z M7 11h3 M13 11h4 M7 15h5 M15 15h2"),
    PlayCircle("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0 M10.2 8.6v6.8l5.4-3.4Z"),
    Info("M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0 M12 11v5.5 M12 7.8h0.01"),
    Heart("M12 20s-7.5-4.6-7.5-10.2A4.2 4.2 0 0 1 12 7.3a4.2 4.2 0 0 1 7.5 2.5C19.5 15.4 12 20 12 20Z"),
    Chevron("M9.5 6l6 6-6 6"),
    Check("M5 12.5l4.5 4.5L19 7.5"),
}

private val iconPaths = HashMap<SIcon, Path>()

@Composable
fun SIconView(icon: SIcon, color: Color, size: Dp = 20.dp, modifier: Modifier = Modifier) {
    val path = remember(icon) { iconPaths.getOrPut(icon) { PathParser().parsePathString(icon.d).toPath() } }
    Canvas(modifier.size(size)) {
        val s = this.size.minDimension / 24f
        scale(s, s, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

fun SettingsCategory.icon(): SIcon = when (this) {
    SettingsCategory.ACCOUNT -> SIcon.User
    SettingsCategory.PROVIDERS -> SIcon.Layers
    SettingsCategory.TORBOX -> SIcon.Download
    SettingsCategory.THEMES -> SIcon.Palette
    SettingsCategory.SUBTITLES -> SIcon.Subtitles
    SettingsCategory.PLAYER -> SIcon.PlayCircle
    SettingsCategory.APP -> SIcon.Info
    SettingsCategory.SUPPORT -> SIcon.Heart
}

/** The square with the orange icon (tiles: 36 dp, panel header: 52 dp). */
@Composable
internal fun IconSquare(icon: SIcon, box: Dp, iconSize: Dp) {
    val shape = RoundedCornerShape(box * 0.26f)
    Box(Modifier.size(box).background(Ink.SurfaceHigh, shape), contentAlignment = Alignment.Center) { SIconView(icon, Ink.Accent, iconSize) }
}

// ---------------------------------------------------------------------------------------------------------------
// left list tile
// ---------------------------------------------------------------------------------------------------------------

/** Category tile (56 dp): icon square, title, subtitle, arrow. Focused = light ring; selected while the panel has focus = lighter fill. */
@Composable
internal fun CategoryTile(
    cat: SettingsCategory,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocus: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Focusable(onClick, modifier.fillMaxWidth().height(56.dp), radius = 12.dp, onFocus = onFocus) { focused ->
        val fill = if (focused || selected) Ink.SurfaceHigh else Ink.Surface
        val border = if (selected && !focused) Ink.BorderStrong else Ink.Border
        Row(
            Modifier.fillMaxWidth().height(56.dp).background(fill, SRowShape).border(1.dp, border, SRowShape).padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconSquare(cat.icon(), 36.dp, 19.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(cat.title, style = Typo.Headline.copy(fontSize = 15.5.sp, lineHeight = 19.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = Typo.Caption.copy(fontSize = 12.sp, lineHeight = 15.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            SIconView(SIcon.Chevron, if (focused) Ink.TextPrimary else Ink.TextSecondary, 16.dp)
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// panel pieces
// ---------------------------------------------------------------------------------------------------------------

@Composable
internal fun PanelHeader(cat: SettingsCategory, text: String, compact: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconSquare(cat.icon(), if (compact) 44.dp else 52.dp, if (compact) 22.dp else 26.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(cat.title, style = Typo.Title.copy(fontSize = if (compact) 22.sp else 26.sp, lineHeight = if (compact) 26.sp else 30.sp))
            Text(text, style = Typo.BodySecondary.copy(fontSize = 14.sp, lineHeight = 19.sp))
        }
    }
}

/** A row / card on the panel: rounded, one step lighter than the panel. */
@Composable
internal fun PanelCard(modifier: Modifier = Modifier, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(RowFill, SCardShape).border(1.dp, Ink.Border, SCardShape).padding(padding), content = content)
}

@Composable
internal fun Overline(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = Typo.Overline.copy(fontSize = 11.5.sp, color = Ink.TextSecondary), modifier = modifier)
}

/** The orange-tinted note with the (i) icon. */
@Composable
internal fun NoteBox(text: AnnotatedString, icon: SIcon = SIcon.Info, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(NoteFill, SCardShape).border(1.dp, NoteBorder, SCardShape).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SIconView(icon, Ink.Accent, 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = Typo.Body.copy(fontSize = 13.5.sp, lineHeight = 19.sp))
    }
}

internal fun noteText(vararg parts: Pair<String, Boolean>): AnnotatedString = buildAnnotatedString {
    parts.forEach { (t, bold) ->
        if (bold) { pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold)); append(t); pop() } else append(t)
    }
}

@Composable
internal fun StatusDot(color: Color = StatusOk) { Box(Modifier.size(8.dp).background(color, CircleShape)) }

enum class BtnKind { Primary, Secondary }

@Composable
internal fun SButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Secondary,
    enabled: Boolean = true,
) {
    Focusable(onClick, modifier.height(38.dp), radius = 10.dp, enabled = enabled) {
        val base = if (kind == BtnKind.Primary) Modifier.background(Ink.Accent, SBtnShape)
        else Modifier.background(Ink.SurfaceHigh, SBtnShape).border(1.dp, Ink.BorderStrong, SBtnShape)
        Box(base.height(38.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(
                text, maxLines = 1,
                style = Typo.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
                color = (if (kind == BtnKind.Primary) Ink.OnAccent else Ink.TextPrimary).copy(alpha = if (enabled) 1f else 0.5f),
            )
        }
    }
}

/** The switch (40 x 23 dp): orange track + white thumb when on. */
@Composable
internal fun SwitchVisual(on: Boolean, enabled: Boolean = true) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.size(width = 40.dp, height = 23.dp)
            .let { if (on) it.background(Ink.Accent.copy(alpha = if (enabled) 1f else 0.35f), shape) else it.background(Ink.SurfaceHigh, shape).border(1.dp, Ink.BorderStrong, shape) },
    ) {
        Box(
            Modifier.align(if (on) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 2.5.dp).size(18.dp)
                .background(if (on) Color.White.copy(alpha = if (enabled) 1f else 0.6f) else Ink.TextTertiary, CircleShape),
        )
    }
}

/** A whole-row switch: OK / tap anywhere on the row toggles it. Disabled = greyed out and not focusable. */
@Composable
internal fun ToggleRow(title: String, caption: String?, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, showSwitch: Boolean = true) {
    val content: @Composable (Boolean) -> Unit = { _ ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).background(RowFill, SRowShape).border(1.dp, Ink.Border, SRowShape).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = Typo.Label.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = Ink.TextPrimary.copy(alpha = if (enabled) 1f else 0.45f))
                if (caption != null) Text(caption, style = Typo.Caption.copy(fontSize = 12.5.sp, lineHeight = 16.sp), color = Ink.TextSecondary.copy(alpha = if (enabled) 1f else 0.5f))
            }
            Spacer(Modifier.width(12.dp))
            if (showSwitch) SwitchVisual(on, enabled) else SIconView(SIcon.Chevron, Ink.TextTertiary, 16.dp)
        }
    }
    if (enabled) Focusable({ onChange(!on) }, modifier.fillMaxWidth(), radius = 12.dp) { content(it) }
    else Box(modifier.fillMaxWidth()) { content(false) }
}

/** Title (+ caption) on the left, a segmented choice on the right (phone, narrow: below). Each option is focusable. */
@Composable
internal fun <T> ChoiceRow(
    title: String,
    caption: String?,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    stacked: Boolean = false,
    firstModifier: Modifier = Modifier,
) {
    val texts: @Composable ColumnScope.() -> Unit = {
        Text(title, style = Typo.Label.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
        if (caption != null) Text(caption, style = Typo.Caption.copy(fontSize = 12.5.sp, lineHeight = 16.sp))
    }
    val segments: @Composable RowScope.() -> Unit = {
        options.forEachIndexed { i, o ->
            val on = o == selected
            Focusable({ onSelect(o) }, if (i == 0) firstModifier else Modifier, radius = 8.dp) {
                Box(
                    Modifier.height(32.dp).let { m -> if (on) m.background(Ink.Accent, RoundedCornerShape(8.dp)) else m }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label(o), maxLines = 1, style = Typo.Label.copy(fontSize = 13.5.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium), color = if (on) Ink.OnAccent else Ink.TextSecondary)
                }
            }
        }
    }
    val seg = @Composable {
        Row(
            Modifier.background(Ink.Base.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).border(1.dp, Ink.Border, RoundedCornerShape(10.dp)).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = segments,
        )
    }
    val box = modifier.fillMaxWidth().background(RowFill, SRowShape).border(1.dp, Ink.Border, SRowShape).padding(horizontal = 16.dp, vertical = 10.dp)
    if (stacked) Column(box) { texts(); Spacer(Modifier.height(8.dp)); seg() }
    else Row(box, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), content = texts)
        Spacer(Modifier.width(12.dp))
        seg()
    }
}

// ---------------------------------------------------------------------------------------------------------------
// LinkOrQr
// ---------------------------------------------------------------------------------------------------------------

/** QR codes on a TV (no touch, leanback), buttons on phones / tablets. */
@Composable
fun rememberLinkMode(): LinkMode {
    val context = LocalContext.current
    return remember {
        val pm = context.packageManager
        linkMode(
            isTelevision = (context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION,
            hasLeanback = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK),
            hasTouch = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN),
        )
    }
}

fun openLink(context: android.content.Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * An external link: on a TV a QR code with the short address printed next to it (nothing to click), on a phone / tablet a
 * button that opens the browser. [title] / [caption] go next to the code or above the button.
 */
@Composable
fun LinkOrQr(
    url: String,
    buttonLabel: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    caption: String? = null,
    qrSize: Dp = 92.dp,
    mode: LinkMode = rememberLinkMode(),
) {
    val context = LocalContext.current
    if (mode == LinkMode.QR) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            QrImage(url, Modifier.size(qrSize).background(Color.White, RoundedCornerShape(6.dp)).padding(2.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (title != null) Text(title, style = Typo.Headline.copy(fontSize = 17.sp, lineHeight = 21.sp))
                if (caption != null) Text(caption, style = Typo.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp), modifier = Modifier.padding(top = 2.dp))
                Text(shortUrl(url), style = Typo.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp, color = Ink.TextPrimary), modifier = Modifier.padding(top = 2.dp))
            }
        }
    } else {
        Column(modifier) {
            if (title != null) Text(title, style = Typo.Headline.copy(fontSize = 17.sp, lineHeight = 21.sp))
            if (caption != null) Text(caption, style = Typo.Caption.copy(fontSize = 13.sp, lineHeight = 18.sp), modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(10.dp))
            SButton(buttonLabel, { openLink(context, url) }, kind = BtnKind.Primary)
        }
    }
}
