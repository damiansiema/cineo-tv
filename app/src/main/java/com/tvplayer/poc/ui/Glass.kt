package com.tvplayer.poc.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text

/*
 * Matte dark "glass": a flat, nearly opaque surface (#15171E, 85-92%) with a calm 1 dp hairline. No glossy gradient,
 * no white glow - on a dark background those read as cheap plastic. Elevation is expressed by contrast (fill + rim), not light.
 */

val GlassBase: Color get() = Ink.Surface

/** Short, stiff focus animation: no overshoot, so nothing "bounces" when focus moves. */
val FocusTween = tween<Float>(durationMillis = 100)
private val FocusColorTween = tween<Color>(durationMillis = 100)

/** Ultra-thin rim for artwork cards: lit from above, fading downwards (kept deliberately quiet). */
fun glassEdgeBrush(strength: Float = 1f): Brush = Brush.verticalGradient(
    listOf(
        Color.White.copy(alpha = 0.26f * strength),
        Color.White.copy(alpha = 0.06f * strength),
        Color.White.copy(alpha = 0.12f * strength),
    ),
)

/** Flat matte surface: [fill] + a flat hairline of [rimAlpha] white. Clips to [shape]. No gradients, no blur, no shadow. */
fun Modifier.glassSurface(
    shape: Shape,
    fill: Color,
    rimAlpha: Float = 0.08f,
    rimWidth: Dp = 1.dp,
    rimColor: Color = Color.White,
): Modifier = this
    .clip(shape)
    .background(fill)
    .then(if (rimAlpha > 0.005f) Modifier.border(BorderStroke(rimWidth, rimColor.copy(alpha = rimAlpha)), shape) else Modifier)

/** The reusable matte surface: #15171E at [baseAlpha] (0.85-0.92) with a calm hairline. */
fun Modifier.liquidGlass(shape: Shape, baseAlpha: Float = 0.88f, rimAlpha: Float = 0.08f): Modifier =
    glassSurface(shape, GlassBase.copy(alpha = baseAlpha), rimAlpha)

/**
 * Focusable pill / tile used by the dock, category chips, buttons and source rows.
 *
 * Built on a plain `clickable(indication = null)` (no platform ripple / focus-highlight rectangle) and drawn entirely by us:
 * rest = matte surface, [selected] = softly lit, focused = [focusedFill] + [focusedRim] hairline. No glow, no shadow.
 * The click handler is never disabled (so focus is not lost mid-action); [enabled] = false just ignores the click.
 */
@Composable
fun LiquidPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(50),
    selected: Boolean = false,
    restFill: Color = GlassBase.copy(alpha = 0.88f),
    selectedFill: Color = Color.White.copy(alpha = 0.08f),
    focusedFill: Color = focusFill(),
    restContent: Color = Ink.TextSecondary,
    selectedContent: Color = Color.White,
    focusedContent: Color = onFocusFill(),
    restRim: Float = 0.08f,
    selectedRim: Float = 0f,
    focusedRim: Float = 1f,
    focusedRimWidth: Dp = 3.dp,
    focusedScale: Float = 1.03f,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
    fillContent: Boolean = false,
    onFocusChange: (Boolean) -> Unit = {},
    content: @Composable RowScope.(Color) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val rimFocused = focusRim()
    val colorSpec = FocusColorTween
    val fill by animateColorAsState(
        when { focused -> focusedFill; selected -> selectedFill; else -> restFill }, colorSpec, label = "pillFill",
    )
    val contentColor by animateColorAsState(
        when { focused -> focusedContent; selected -> selectedContent; else -> restContent }, colorSpec, label = "pillContent",
    )
    val scale by animateFloatAsState(
        if (focused) focusedScale else 1f, FocusTween, label = "pillScale",
    )
    val rim by animateFloatAsState(
        if (focused) focusedRim else if (selected) selectedRim else restRim, FocusTween, label = "pillRim",
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier
            .reportFocus()
            .onFocusChanged {
                val f = it.isFocused || it.hasFocus
                if (f != focused) { focused = f; onFocusChange(f) }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .glassSurface(shape, fill, rimAlpha = rim, rimWidth = if (focused) focusedRimWidth else 1.dp, rimColor = if (focused) rimFocused else Color.White) // constant width: focus never changes geometry
            .clickable(interactionSource = interaction, indication = null) { if (enabled) onClick() },
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                Modifier.then(if (fillContent) Modifier.fillMaxSize() else Modifier).padding(contentPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) { content(contentColor) }
        }
    }
}

/** Slim hero button: soft translucent pill at rest, flat white when focused. */
@Composable
fun LiquidButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, playIcon: Boolean = true) {
    LiquidPill(
        onClick = onClick,
        modifier = modifier,
        restFill = Color.White.copy(alpha = 0.14f),
        restContent = Color.White,
        restRim = 0.10f,
        focusedScale = 1.04f,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 9.dp),
    ) { c ->
        if (playIcon) {
            PlayPauseGlyph(playing = false, size = 11.dp, color = c)
            Spacer(Modifier.width(9.dp))
        }
        Text(text, color = c, style = Typo.Label.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

/** Slim secondary button ("Szukaj ponownie"). */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: UiIcon? = null,
    iconFilled: Boolean = false,
    /** A second small icon after the text (e.g. "has a note"). */
    trailingIcon: UiIcon? = null,
    /** Switched on (on my list, rated): orange, also while focused. */
    active: Boolean = false,
) {
    LiquidPill(
        onClick = onClick,
        modifier = modifier,
        restFill = if (active) Ink.Accent else Color.White.copy(alpha = 0.07f),
        restContent = if (active) Ink.OnAccent else Color.White,
        focusedFill = if (active) Ink.TextPrimary else focusFill(),
        focusedContent = if (active) Ink.OnFocus else onFocusFill(),
        focusedScale = 1.04f,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
    ) { c ->
        androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                UiIconView(icon, c, size = 17.dp, filled = iconFilled)
                androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            }
            Text(text, color = c, style = Typo.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
            if (trailingIcon != null) {
                androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                UiIconView(trailingIcon, c.copy(alpha = 0.8f), size = 15.dp)
            }
        }
    }
}

/**
 * Minimal tag (quality / language / stream type): a faint flat capsule with a hairline and quiet typography.
 * [accent] adds a soft tint (used sparingly: 1080p/4K, Polish audio).
 */
@Composable
fun GlassTag(text: String, modifier: Modifier = Modifier, accent: Color? = null, minWidth: Dp = 0.dp) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .widthIn(min = minWidth)
            .glassSurface(shape, (accent ?: Color.White).copy(alpha = if (accent != null) 0.12f else 0.07f), rimAlpha = 0.10f, rimWidth = 0.75.dp)
            .padding(horizontal = 11.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = accent ?: Ink.TextSecondary,
            style = Typo.Caption.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
    }
}
