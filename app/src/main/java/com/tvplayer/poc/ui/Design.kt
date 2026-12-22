package com.tvplayer.poc.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Clean Apple / tvOS inspired tokens: deep neutral base, hairline borders, one blue accent, high contrast text. */
/** Deepest backdrop tone the hero image melts into (cinematic scrim target). */
val HeroInk = Color(0xFF0E0C0A)

object Ink {
    val Base = Color(0xFF14110F)
    val Surface = Color(0xFF1C1815)
    val SurfaceHigh = Color(0xFF26211D)
    val Row = Color(0xFF221C17)          // rows / cards inside a panel
    val Border = Color(0xFF2E2823)        // 1px, ~12% white
    val BorderStrong = Color(0xFF3A332C)  // ~20% white
    val Scrim = Color(0xCC0C0A08)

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
}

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
