package com.tvplayer.poc

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import com.tvplayer.poc.ui.liquidGlass
import com.tvplayer.poc.ui.Ink
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.getValue
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * Phone / tablet (touch screen, not a TV): the app shows its touch layout (bottom navigation, vertical pages,
 * poster grids that adapt to the width). A TV, a TV box or the TV emulator keeps the TV layout unchanged.
 */
fun isMobileDevice(context: Context): Boolean {
    val type = context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK
    if (type == Configuration.UI_MODE_TYPE_TELEVISION) return false
    val pm = context.packageManager
    if (pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return false
    return pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}

/** Poster width in the phone rows and the smallest column of the phone grids. */
/** Szerokość plakatu na dotyku: telefon 108dp, tablet (sw ≥ 600dp) większy. */
val MobilePosterWidth: androidx.compose.ui.unit.Dp
    @Composable get() = if (isTablet()) 156.dp else 108.dp

/** Szerokość karty „Kontynuuj” na dotyku. */
val MobileContinueWidth: androidx.compose.ui.unit.Dp
    @Composable get() = if (isTablet()) 320.dp else 220.dp

@Composable
fun isTablet(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp >= 600

/** True on a phone / tablet (see [isMobileDevice]); set once by MainActivity. */
val LocalMobile = staticCompositionLocalOf { false }

/**
 * A TV screen (designed for 960 x 540 dp) on a phone: everything is scaled down so the whole layout fits the
 * screen, like on a TV. Tablets (and the TV itself) get it unchanged.
 */
@Composable
fun TvScaled(content: @Composable () -> Unit) {
    if (LocalMobile.current) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val scale = minOf(maxWidth.value / 960f, maxHeight.value / 540f).coerceIn(0.5f, 1f)
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
                content()
            }
        }
    } else {
        content()
    }
}

/**
 * Phones only: while a screen that asks for it is shown, the screen turns to landscape (sources, player, providers)
 * and, for the player, the status and navigation bars hide (a swipe from the edge shows them for a moment).
 * Counted, so the next screen's request is not undone when the previous screen leaves during the transition.
 */
@Composable
fun MobileScreenMode(landscape: Boolean, immersive: Boolean = false) {
    if (!LocalMobile.current) return
    val activity = LocalContext.current.findActivity() ?: return
    DisposableEffect(activity, landscape, immersive) {
        if (landscape) ScreenMode.landscape++
        if (immersive) ScreenMode.immersive++
        ScreenMode.apply(activity)
        onDispose {
            if (landscape) ScreenMode.landscape--
            if (immersive) ScreenMode.immersive--
            ScreenMode.apply(activity)
        }
    }
}

private object ScreenMode {
    var landscape = 0
    var immersive = 0

    fun apply(activity: Activity) {
        val wanted = if (landscape > 0) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (activity.requestedOrientation != wanted) activity.requestedOrientation = wanted
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        if (immersive > 0) {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            bars.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c != null) {
        if (c is Activity) return c
        c = (c as? ContextWrapper)?.baseContext
    }
    return null
}

/**
 * "Back" on phones / tablets: a glass circle with a rounded chevron in the Cineo orange gradient (the logo's colours),
 * slightly dimmed while pressed. One look on every screen (details, sources, providers, player).
 */
@Composable
fun BackArrowButton(onClick: () -> Unit, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 44.dp) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    androidx.compose.foundation.layout.Box(
        modifier
            .size(size)
            .graphicsLayer { val s = if (pressed) 0.92f else 1f; scaleX = s; scaleY = s }
            .liquidGlass(CircleShape, baseAlpha = 0.72f, rimAlpha = 0.14f)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.42f)) {
            val w = this.size.width
            val h = this.size.height
            val path = Path().apply {
                moveTo(w * 0.66f, h * 0.12f)
                lineTo(w * 0.28f, h * 0.5f)
                lineTo(w * 0.66f, h * 0.88f)
            }
            drawPath(
                path,
                brush = Brush.verticalGradient(listOf(Ink.AccentSoft, Ink.Accent, Ink.AccentDeep)),
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

/** A tablet held sideways (at least 600 dp on the short side, landscape): wide enough for the TV pages. */
@Composable
fun wideLandscape(): Boolean {
    val c = androidx.compose.ui.platform.LocalConfiguration.current
    return c.smallestScreenWidthDp >= 600 && c.orientation == Configuration.ORIENTATION_LANDSCAPE
}
