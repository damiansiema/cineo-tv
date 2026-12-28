package com.tvplayer.poc.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.Brush
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/** [Active]: a switched-on toggle (rated, on my list) - stays orange also while focused, so the change is seen. */
enum class ButtonKind { Primary, Secondary, Danger, Active }

/**
 * Pill button in the same style as the details screen: a quiet translucent glass pill at rest, flat white when
 * focused (orange for [ButtonKind.Active], red for [ButtonKind.Danger]). [ButtonKind.Primary] is a touch brighter at rest.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.Secondary,
    enabled: Boolean = true,
    compact: Boolean = false,
    /** Optional line icon before the text (drawn in the button's current content colour). */
    icon: UiIcon? = null,
    iconFilled: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    val accentFocus = LocalAccentFocus.current
    val bg = when (kind) {
        ButtonKind.Primary -> Color.White.copy(alpha = 0.14f)
        ButtonKind.Secondary -> Color.White.copy(alpha = 0.07f)
        ButtonKind.Danger -> Ink.Danger.copy(alpha = 0.14f)
        ButtonKind.Active -> Ink.Accent
    }
    val fg = when (kind) {
        ButtonKind.Danger -> Ink.Danger
        ButtonKind.Active -> Ink.OnAccent
        else -> Color.White
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.reportFocus().touchClick(enabled, onClick),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = bg,
            contentColor = fg,
            focusedContainerColor = when (kind) {
                ButtonKind.Danger -> Ink.Danger
                ButtonKind.Active -> if (accentFocus) Ink.AccentSoft else Ink.FocusFill
                else -> focusFill()
            },
            focusedContentColor = when (kind) { ButtonKind.Danger -> Color.White; else -> onFocusFill() },
            pressedContainerColor = Ink.TextSecondary,
            pressedContentColor = Ink.OnAccent,
            disabledContainerColor = Color.White.copy(alpha = 0.04f),
            disabledContentColor = Ink.TextTertiary,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Color.White.copy(alpha = if (kind == ButtonKind.Active) 0f else 0.08f)), shape = shape),
            focusedBorder = Border(BorderStroke(3.dp, if (kind == ButtonKind.Danger) Ink.Danger else focusRim()), shape = shape),
        ),
    ) {
        Row(
            Modifier.padding(horizontal = if (compact) 20.dp else 26.dp, vertical = if (compact) 8.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                UiIconView(icon, androidx.tv.material3.LocalContentColor.current, size = if (compact) 17.dp else 19.dp, filled = iconFilled)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text,
                // colour comes from the Surface (inverts on focus)
                style = Typo.Label.copy(color = Color.Unspecified, fontSize = if (compact) 14.sp else 15.sp, fontWeight = FontWeight.SemiBold),
            )
        }
    }
}

/**
 * Clickable card (posters, episodes). Plain `clickable(indication = null)` + our own drawing, so no platform ripple /
 * focus rectangle. Unfocused: a quiet 0.75 dp edge. Focused: a clear white rim and a slight spring scale - no glow.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun TvCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    radius: Dp = 14.dp,
    focusedScale: Float = 1f, // no zoom on focus (it bounced): thin light rim + soft shadow only
    enabled: Boolean = true,
    /** Long press of OK (or the remote's Menu key): context actions. */
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    var focused by remember { mutableStateOf(false) }
    val rim by animateFloatAsState(if (focused) 1f else 0f, FocusTween, label = "cardRim")
    val edgeBrush = remember { glassEdgeBrush(0.7f) }
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val longPress = remember { LongPress() }
    val touch = com.tvplayer.poc.LocalMobile.current
    Box(
        modifier
            .reportFocus()
            .onFocusChanged { focused = it.hasFocus || it.isFocused }
            .shadow((14 * rim).dp, shape, clip = false)
            .clip(shape)
            .background(if (focused) Ink.SurfaceHigh else Ink.Surface)
            .let { m ->
                if (onLongClick == null) return@let m
                // OK held: our own detection on the raw key events (one action per press, see LongPress)
                m.onFocusChanged { if (!it.hasFocus) longPress.cancel() }
                    .onPreviewKeyEvent { e ->
                        val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                        when {
                            !enabled -> false
                            e.key == Key.Menu -> { if (e.type == KeyEventType.KeyUp) onLongClick(); true }
                            !ok -> false
                            e.type == KeyEventType.KeyDown -> {
                                if (longPress.down(e.nativeKeyEvent.repeatCount, e.nativeKeyEvent.eventTime) == LongPress.Action.LONG_CLICK) onLongClick()
                                true
                            }
                            e.type == KeyEventType.KeyUp -> {
                                if (longPress.up() == LongPress.Action.CLICK) onClick()
                                true
                            }
                            else -> false
                        }
                    }
            }
            .let { m ->
                // phone / tablet: a long touch opens the same menu as OK held on the remote
                if (onLongClick != null && touch) {
                    m.combinedClickable(
                        interactionSource = interaction, indication = null,
                        onLongClick = { if (enabled) onLongClick() },
                    ) { if (enabled) onClick() }
                } else {
                    m.clickable(interactionSource = interaction, indication = null) { if (enabled) onClick() }
                }
            },
    ) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.tv.material3.LocalContentColor provides Ink.TextPrimary) {
            content()
        }
        // quiet edge (fades out) + thin light focus rim (fades in): drawn only, constant geometry, no extra layout nodes
        Box(
            Modifier.matchParentSize().drawBehind {
                val r = rim
                val corner = radius.toPx()
                val q = 0.75.dp.toPx()
                drawRoundRect(edgeBrush, Offset(q / 2, q / 2), Size(size.width - q, size.height - q), CornerRadius(corner - q / 2), style = Stroke(q), alpha = 1f - r)
                if (r > 0.01f) {
                    val w = 2.dp.toPx()
                    drawRoundRect(Ink.TextPrimary, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(corner - w / 2), style = Stroke(w), alpha = r)
                }
            },
        )
    }
}

/** Non-interactive panel: subtle surface with a hairline border. */
@Composable
fun Panel(modifier: Modifier = Modifier, radius: Dp = 22.dp, padding: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .liquidGlass(RoundedCornerShape(radius), baseAlpha = 0.94f)
            .padding(padding),
        content = content,
    )
}

@Composable
fun Pill(text: String, tint: Color, modifier: Modifier = Modifier, minWidth: Dp = 0.dp) {
    Box(
        modifier
            .widthIn(min = minWidth)
            .background(tint.copy(alpha = 0.16f), RoundedCornerShape(7.dp))
            .border(BorderStroke(1.dp, tint.copy(alpha = 0.35f)), RoundedCornerShape(7.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Typo.Caption, color = tint)
    }
}

/**
 * Phone / tablet: the TV library's clickable Surface reacts to the remote's OK only; a plain tap handler makes the
 * same buttons work with the finger. A tap the Surface handles itself is consumed first, so it never fires twice.
 */
@Composable
private fun Modifier.touchClick(enabled: Boolean, onClick: () -> Unit): Modifier =
    if (com.tvplayer.poc.LocalMobile.current) {
        this.clickable(
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null,
            enabled = enabled,
            onClick = onClick,
        )
    } else this

/** Focusable on/off switch with a clearly visible focus ring (the stock tv Switch has almost none). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    var focused by remember { mutableStateOf(false) }
    val track by animateColorAsState(if (checked) Ink.Success else Ink.BorderStrong, tween(180), label = "track")
    val thumbX by animateDpAsState(if (checked) 24.dp else 0.dp, tween(180), label = "thumb")
    Surface(
        onClick = { onCheckedChange(!checked) },
        modifier = modifier.reportFocus().onFocusChanged { focused = it.hasFocus || it.isFocused }.touchClick(true) { onCheckedChange(!checked) },
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.Transparent),
    ) {
        // own ring: the Surface border is not reliably drawn around custom content
        Box(
            Modifier
                .padding(2.dp)
                .border(BorderStroke(3.dp, if (focused) focusRim() else Color.Transparent), shape)
                .padding(5.dp),
        ) {
            Box(Modifier.size(width = 56.dp, height = 32.dp).background(track, shape).padding(3.dp)) {
                Box(Modifier.offset(x = thumbX).size(26.dp).background(Color.White, CircleShape))
            }
        }
    }
}

/**
 * Single-line text field with a visible focus state. D-pad: UP/DOWN always leave the field (so it never traps
 * focus); LEFT/RIGHT leave it only if [leaveHorizontally] (URL field next to a button), otherwise they move the cursor.
 * IME: [imeAction] Next/Done is handled via [onNext]/[onDone] (default: move focus down).
 */
@Composable
fun AppTextField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    leaveHorizontally: Boolean = false,
    onNext: (() -> Unit)? = null,
    onDone: (() -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = Typo.Body,
        cursorBrush = SolidColor(Color.White),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboardType,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(
            onNext = { onNext?.invoke() ?: focusManager.moveFocus(FocusDirection.Down) },
            onDone = { onDone?.invoke() ?: focusManager.moveFocus(FocusDirection.Down) },
        ),
        modifier = modifier
            .reportFocus()
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) {
                    val dir = when (e.key) {
                        Key.DirectionDown -> FocusDirection.Down
                        Key.DirectionUp -> FocusDirection.Up
                        Key.DirectionRight -> if (leaveHorizontally) FocusDirection.Right else null
                        else -> null
                    }
                    if (dir != null) { focusManager.moveFocus(dir); true } else false
                } else false
            }
            .onFocusChanged { focused = it.isFocused }
            .background(Ink.Surface, shape)
            .border(
                BorderStroke(if (focused) 3.dp else 1.dp, if (focused) focusRim() else Ink.BorderStrong),
                shape,
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) Text(hint, style = Typo.Body, color = Ink.TextTertiary, maxLines = 1)
                inner()
            }
        },
    )
}

/**
 * Cineo logo: the orange diamond-with-play symbol; when [showWordmark] the CINEO wordmark fades/slides in beside it.
 * [symbolHeight] is the height of both parts (the wordmark drawable shares the symbol's 100-unit height).
 */
@Composable
fun CineoLogo(modifier: Modifier = Modifier, showWordmark: Boolean = true, symbolHeight: Dp = 48.dp) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        // the "C" mark is 28 dp inside a symbolHeight-sized slot, so the icon column of the dock stays aligned
        Box(Modifier.size(symbolHeight), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.tvplayer.poc.R.drawable.ic_cineo_logo),
                contentDescription = "Cineo",
                modifier = Modifier.size(symbolHeight * 0.74f),
            )
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = showWordmark,
            enter = androidx.compose.animation.fadeIn(tween(220, delayMillis = 60)) + androidx.compose.animation.expandHorizontally(tween(260)),
            exit = androidx.compose.animation.fadeOut(tween(120)) + androidx.compose.animation.shrinkHorizontally(tween(160)),
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.tvplayer.poc.R.drawable.ic_cineo_wordmark),
                contentDescription = null,
                modifier = Modifier.height(symbolHeight),
            )
        }
    }
}

/** Rotating arc used as the loading indicator. */
@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Ink.Accent) {
    // the same ring everywhere: an orange arc that runs round and breathes in length, on a faint track
    val arc = if (color == Ink.TextSecondary || color == Color.White) Ink.Accent else color
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "angle")
    val sweep by t.animateFloat(40f, 250f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sweep")
    Canvas(modifier.size(size)) {
        val w = (this.size.minDimension * 0.1f).coerceAtLeast(2.dp.toPx())
        val box = Size(this.size.width - w, this.size.height - w)
        drawArc(
            color = Color.White.copy(alpha = 0.14f), startAngle = 0f, sweepAngle = 360f, useCenter = false,
            topLeft = Offset(w / 2, w / 2), size = box, style = Stroke(w),
        )
        drawArc(
            color = arc, startAngle = angle - 90f, sweepAngle = sweep, useCenter = false,
            topLeft = Offset(w / 2, w / 2), size = box, style = Stroke(w, cap = StrokeCap.Round),
        )
    }
}

/** Soft pulsing text for "Szukanie..." states. */
@Composable
fun PulseText(text: String, modifier: Modifier = Modifier, color: Color = Ink.TextSecondary) {
    val t = rememberInfiniteTransition(label = "pulse")
    val a by t.animateFloat(0.45f, 1f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha")
    Text(text, style = Typo.BodySecondary, color = color, modifier = modifier.alpha(a))
}

/** Play triangle / pause bars drawn on a canvas (no emoji glyph surprises across TV fonts). */
@Composable
fun PlayPauseGlyph(playing: Boolean, modifier: Modifier = Modifier, size: Dp = 40.dp, color: Color = Color.White) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        if (playing) {
            val barW = w * 0.28f
            drawRoundRect(color, Offset(w * 0.12f, h * 0.08f), Size(barW, h * 0.84f), androidx.compose.ui.geometry.CornerRadius(barW / 4))
            drawRoundRect(color, Offset(w * 0.60f, h * 0.08f), Size(barW, h * 0.84f), androidx.compose.ui.geometry.CornerRadius(barW / 4))
        } else {
            val p = Path().apply {
                moveTo(w * 0.22f, h * 0.06f); lineTo(w * 0.94f, h * 0.5f); lineTo(w * 0.22f, h * 0.94f); close()
            }
            drawPath(p, color)
        }
    }
}

@Composable
fun FullScreenBase(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().background(Ink.Base)) { content() }
}


/** Horizontal category pill: matte at rest, softly lit when selected, flat white / light when focused. */
@Composable
fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusChange: (Boolean) -> Unit = {},
    /** The label fills the (externally fixed) pill width and is centred. */
    fillWidth: Boolean = false,
    /** The smaller category pill of Movies / Series / Search (sizes in [ChipDimens]). */
    compact: Boolean = false,
) {
    val touch = com.tvplayer.poc.LocalMobile.current
    val h = if (touch) ChipDimens.touchHeight else ChipDimens.tvHeight
    val accentFocus = LocalAccentFocus.current
    val base = if (compact) Typo.Label.copy(fontSize = ChipDimens.fontSize, lineHeight = ChipDimens.lineHeight) else Typo.Label
    // the chosen pill is bold outside Settings (there the orange fill marks it)
    val textStyle = if (selected && !accentFocus) base.copy(fontWeight = FontWeight.SemiBold) else base
    LiquidPill(
        onClick = onClick,
        modifier = if (compact) modifier.height(h) else modifier,
        selected = selected,
        restFill = GlassBase.copy(alpha = 0.88f),
        // selected: orange in Settings; elsewhere a lighter matte fill, bold light text and a thin light rim
        selectedFill = if (accentFocus) Ink.Accent else Ink.SelectedFill,
        selectedContent = if (accentFocus) Ink.OnAccent else Ink.SelectedContent,
        selectedRim = if (accentFocus) 0f else Ink.SelectedRimAlpha,
        // focused: Settings keep the orange active chip / grey inactive one; elsewhere every focused chip is light
        focusedFill = if (accentFocus) (if (selected) Ink.Accent else Ink.SurfaceHigh) else Ink.FocusFill,
        focusedContent = if (accentFocus) (if (selected) Ink.OnAccent else Ink.TextPrimary) else Ink.OnFocus,
        focusedRim = if (accentFocus && selected) 0f else 1f,
        focusedScale = 1.02f,
        // compact: the fixed height minus one text line, split above and below (the pill stays fully round)
        contentPadding = if (compact) PaddingValues(horizontal = ChipDimens.padH, vertical = (h - ChipDimens.lineHeightDp) / 2)
        else PaddingValues(horizontal = 22.dp, vertical = 10.dp),
        onFocusChange = onFocusChange,
    ) { c ->
        if (fillWidth) Text(label, color = c, style = textStyle, maxLines = 1, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
        else Text(label, color = c, style = textStyle, maxLines = 1)
    }
}

/** Pulsing placeholder (skeleton) block. */
@Composable
fun SkeletonBox(modifier: Modifier = Modifier, radius: Dp = 14.dp) {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(0.35f, 0.85f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
    // the pulse is read only while drawing (no recomposition per frame)
    Box(modifier.graphicsLayer { alpha = a }.background(Ink.SurfaceHigh, RoundedCornerShape(radius)))
}

/** Apple-style metadata line: `2026  ·  ★ 6.4  ·  Film` - calm light-grey text, only the star is warm gold (no boxed badge). */
@Composable
fun MetaLine(
    year: String,
    rating: Double,
    kind: String,
    modifier: Modifier = Modifier,
    extra: String? = null,
    /** Details: genres (up to two, "Dramat/Fantasy"; one when the line does not fit) and the premiere ("19 grudnia 2026"). */
    genres: List<String> = emptyList(),
    date: String? = null,
    /** The line never wraps on TV; a phone may allow 2. */
    maxLines: Int = 1,
) {
    val grey = Ink.TextSecondary
    val gold = Color(0xFFFFC857)
    val sep = "  ·  "
    var genreCount by remember(genres) { mutableIntStateOf(2) }
    val genreText = com.tvplayer.poc.Release.genreLabel(genres, genreCount)
    val text = androidx.compose.ui.text.buildAnnotatedString {
        var first = true
        fun gap() { if (!first) append(sep); first = false }
        if (year.isNotBlank()) { gap(); append(year) }
        if (rating > 0) {
            gap()
            pushStyle(androidx.compose.ui.text.SpanStyle(color = gold)); append("★"); pop()
            append(" %.1f".format(rating))
        }
        if (kind.isNotBlank()) { gap(); append(kind) }
        if (genreText != null) { gap(); append(genreText) }
        if (!date.isNullOrBlank()) { gap(); append(date) }
        if (!extra.isNullOrBlank()) { gap(); append(extra) }
    }
    Text(
        text, style = Typo.Label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = grey,
        maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = modifier,
        // too long for the line(s): one genre instead of two (never a wrap on TV)
        onTextLayout = { if (it.hasVisualOverflow && genreCount > 1 && genres.size > 1) genreCount = 1 },
    )
}

/**
 * Set by the top navigation island only: every focusable element reports itself when it gets the focus, so ▼ on the
 * island can go back to it. Null (side dock, other screens): [reportFocus] adds nothing.
 */
val LocalFocusReport = androidx.compose.runtime.staticCompositionLocalOf<((androidx.compose.ui.focus.FocusRequester) -> Unit)?> { null }

/** Put before the element's own focus target (clickable / Surface / text field). */
@Composable
fun Modifier.reportFocus(): Modifier {
    val report = LocalFocusReport.current ?: return this
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    return this.then(Modifier.focusRequester(fr).onFocusChanged { if (it.isFocused) report(fr) })
}

/** The category pills of Movies / Series / Search ([CategoryChip] with compact = true): one place for their size. */
object ChipDimens {
    val tvHeight = 34.dp          // was ~40 dp
    val touchHeight = 40.dp       // phone / tablet: a comfortable touch target
    val fontSize = 14.sp          // was 15 sp
    val lineHeight = 18.sp
    val lineHeightDp = 18.dp      // the same line in dp (font scale 1 on TV), for the vertical padding
    val padH = 16.dp              // was 22 dp
}
