package com.tvplayer.poc.ui.theme

import androidx.compose.runtime.Composable
import com.tvplayer.poc.ui.Ink
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import androidx.tv.material3.lightColorScheme

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvPlayerPocTheme(content: @Composable () -> Unit) {
    // The app is dark-only (Clean Apple / tvOS style); see ui/Design.kt for the tokens.
    val colorScheme = darkColorScheme(
        primary = Ink.Accent,
        onPrimary = Color.White,
        secondary = Ink.SurfaceHigh,
        onSecondary = Ink.TextPrimary,
        background = Ink.Base,
        onBackground = Ink.TextPrimary,
        surface = Ink.Surface,
        onSurface = Ink.TextPrimary,
        surfaceVariant = Ink.SurfaceHigh,
        onSurfaceVariant = Ink.TextSecondary,
        error = Ink.Danger,
    )
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
