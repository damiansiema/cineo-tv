package com.tvplayer.poc.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Clean Apple / tvOS inspired tokens: deep neutral base, hairline borders, one blue accent, high contrast text. */
/** Deepest backdrop tone the hero image melts into (cinematic scrim target); follows the theme. */
val HeroInk: Color get() = ThemeState.palette.hero

/** The background tones of one theme (text and accent are the same in every theme). */
class Palette(
    val base: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val row: Color,
    val border: Color,
    val borderStrong: Color,
    val hero: Color,
    val scrim: Color,
)

/** Settings → Wygląd (themes). CINEMA is the original warm palette (default). */
enum class AppTheme(val label: String, val caption: String, val palette: Palette) {
    CINEMA("Kinowy", "Ciepły ciemny, domyślny", Palette(
        Color(0xFF14110F), Color(0xFF1C1815), Color(0xFF26211D), Color(0xFF221C17), Color(0xFF2E2823), Color(0xFF3A332C), Color(0xFF0E0C0A), Color(0xCC0C0A08),
    )),
    CLASSIC("Klasyczny", "Chłodny ciemny", Palette(
        Color(0xFF10131A), Color(0xFF1A1F29), Color(0xFF242B38), Color(0xFF1E2430), Color(0xFF2A3241), Color(0xFF364052), Color(0xFF0B0D12), Color(0xCC080A0E),
    )),
    OLED("Czarny OLED", "Najgłębszy czarny", Palette(
        Color(0xFF000000), Color(0xFF121212), Color(0xFF1B1B1B), Color(0xFF161616), Color(0xFF262626), Color(0xFF333333), Color(0xFF000000), Color(0xCC000000),
    )),
}

/** The active theme: observable, so every screen redraws at once when it changes. */
object ThemeState {
    var theme by mutableStateOf(AppTheme.CINEMA)
    val palette: Palette get() = theme.palette
}

object Ink {
    val Base: Color get() = ThemeState.palette.base
    val Surface: Color get() = ThemeState.palette.surface
    val SurfaceHigh: Color get() = ThemeState.palette.surfaceHigh
    val Row: Color get() = ThemeState.palette.row          // rows / cards inside a panel
    val Border: Color get() = ThemeState.palette.border        // 1px, ~12% white
    val BorderStrong: Color get() = ThemeState.palette.borderStrong  // ~20% white
    val Scrim: Color get() = ThemeState.palette.scrim

    val TextPrimary = Color(0xFFF3EEE8)
    val TextSecondary = Color(0xFFA89F94)
    val TextTertiary = Color(0xFF8C8379)

    // Warm cinema palette (matches the site): flat accent, all three stops equal so legacy gradients render flat. Was amber->orange gradient (see res/drawable-nodpi/ic_cineo_logo.png)
    val AccentSoft = Color(0xFFF2762E)
    val Accent = Color(0xFFF2762E)
    val AccentDeep = Color(0xFFF2762E)
    val Success = Color(0xFF30D158)
    val Warning = Color(0xFFFFD60A)
    val OnAccent = Color(0xFF1A0F08)
    val Danger = Color(0xFFE5383B)

    // Focus of buttons and pills (outside Settings / the player, see [LocalAccentFocus]): light fill, dark content -
    // the same as the active item of the top island. The same in every theme (they all sit on a dark background).
    val FocusFill = Color(0xFFF3EEE8)
    val OnFocus = Color(0xFF14110F)
    // A selected pill without focus (e.g. the chosen category): a lighter matte fill, bold light text, thin light rim
    val SelectedFill = Color(0xFF2E2823)
    val SelectedContent = Color(0xFFF3EEE8)
    const val SelectedRimAlpha = 0.55f
}

/**
 * true = the older orange focus (Settings, TorBox management, the player). Everywhere else buttons and pills get the
 * light [Ink.FocusFill] with dark [Ink.OnFocus] content.
 */
val LocalAccentFocus = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Fill of a focused button / pill here. */
@Composable @ReadOnlyComposable
fun focusFill(): Color = if (LocalAccentFocus.current) Ink.Accent else Ink.FocusFill

/** Content (text, icon) on [focusFill]. */
@Composable @ReadOnlyComposable
fun onFocusFill(): Color = if (LocalAccentFocus.current) Ink.OnAccent else Ink.OnFocus

/** Rim of a focused field / box. */
@Composable @ReadOnlyComposable
fun focusRim(): Color = if (LocalAccentFocus.current) Ink.Accent else Ink.FocusFill

/** The brand gradient as a brush (top-down, e.g. for thin indicators). */
val BrandBrushVertical = Brush.verticalGradient(listOf(Ink.AccentSoft, Ink.Accent, Ink.AccentDeep))
val BrandBrush = Brush.linearGradient(listOf(Ink.AccentSoft, Ink.Accent, Ink.AccentDeep))

object Typo {
    val LargeTitle = TextStyle(fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, color = Ink.TextPrimary)
    val Title = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, color = Ink.TextPrimary)
    val Headline = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Ink.TextPrimary)
    val Body = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Normal, lineHeight = 25.sp, color = Ink.TextPrimary)
    val BodySecondary = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 24.sp, color = Ink.TextSecondary)
    val Label = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Ink.TextPrimary)
    val Caption = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = Ink.TextSecondary)
    val Overline = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, color = Ink.TextTertiary)
}
