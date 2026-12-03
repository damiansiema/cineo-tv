package com.tvplayer.poc.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Clean Apple / tvOS inspired tokens: deep neutral base, hairline borders, one blue accent, high contrast text. */
/** Deepest backdrop tone the hero image melts into (cinematic scrim target). */
val HeroInk = Color(0xFF08090D)

object Ink {
    val Base = Color(0xFF0B0C10)
    val Surface = Color(0xFF12141A)
    val SurfaceHigh = Color(0xFF1A1D26)
    val Border = Color(0x1FFFFFFF)        // 1px, ~12% white
    val BorderStrong = Color(0x33FFFFFF)  // ~20% white
    val Scrim = Color(0xCC07080B)

    val TextPrimary = Color(0xFFF5F5F7)
    val TextSecondary = Color(0xFFA1A1AA)
    val TextTertiary = Color(0xFF6E7280)

    // Cineo brand: warm amber -> orange gradient (see res/drawable-nodpi/ic_cineo_logo.png)
    val AccentSoft = Color(0xFFFFB347)
    val Accent = Color(0xFFFF9500)
    val AccentDeep = Color(0xFFFF5E00)
    val Success = Color(0xFF30D158)
    val Warning = Color(0xFFFFD60A)
    val Danger = Color(0xFFFF453A)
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
