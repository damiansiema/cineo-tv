package com.tvplayer.poc

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Every size of the Settings screen in one place. TV: laid out for a 960 x 540 dp screen (the mockups' 1280 x 720 scaled by 0.75)
 * and multiplied by [k] = available height / 540 dp, so 720p, 1080p and 4K TVs look the same. Touch: the larger sizes for fingers.
 */
class SettingsDimens(private val k: Float, val tv: Boolean) {
    private fun d(tvDp: Float, touchDp: Float): Dp = if (tv) (tvDp * k).dp else touchDp.dp
    private fun s(tvSp: Float, touchSp: Float): TextUnit = if (tv) (tvSp * k).sp else touchSp.sp

    // screen
    val screenTop = d(18f, 8f)
    val screenBottom = d(10f, 8f)
    val screenEnd = d(28f, 16f)
    val title = s(24f, 26f)
    val subtitle = s(12f, 13f)
    val hints = s(10.5f, 12f)
    val columnGap = d(14f, 16f)

    // category list
    val listWidth = d(252f, 320f)
    val tileHeight = d(48f, 56f)
    /** TV: the tiles share the list's height (= the panel's), within these limits. */
    val tileMin = d(46f, 56f)
    val tileMax = d(54f, 56f)
    val tileGap = d(5f, 8f)
    val tileIconBox = d(30f, 36f)
    val tileIcon = d(16f, 19f)
    val tileTitle = s(14f, 15.5f)
    val tileSubtitle = s(11f, 12f)

    // panel
    val panelPadH = d(20f, 20f)
    val panelPadV = d(14f, 20f)
    val gap = d(11f, 12f)
    /** TV: free height in a panel is shared between its sections, each gap at most this. */
    val gapMax = d(28f, 12f)
    val headerIconBox = d(40f, 44f)
    val headerIcon = d(20f, 22f)
    val headerTitle = s(23f, 22f)
    val headerText = s(12f, 14f)

    // rows, cards, controls
    val rowHeight = d(50f, 56f)
    val rowPadH = d(14f, 16f)
    val rowPadV = d(6f, 9f)
    val rowText = s(15f, 15f)
    val rowCaption = s(12.5f, 12.5f)
    val body = s(13.5f, 15f)
    val caption = s(12f, 13.5f)
    val cardPad = d(12f, 16f)
    val buttonHeight = d(42f, 38f)
    val buttonText = s(14f, 14f)
    val buttonPadH = d(16f, 18f)
    val switchW = d(34f, 40f)
    val switchH = d(20f, 23f)
    val thumb = d(15f, 18f)
    val segmentHeight = d(28f, 32f)
    val segmentText = s(12.5f, 13.5f)
    val segmentPadH = d(11f, 14f)
    val icon = d(16f, 18f)
    val statusDot = d(7f, 8f)

    // panel-specific
    val stepMinHeight = d(84f, 0f)
    val stepPad = d(16f, 16f)
    val stepNumber = s(18f, 22f)
    val statValue = s(22f, 26f)
    val previewHeight = d(84f, 120f)
    val previewText = listOf(s(13f, 15f), s(15.5f, 18f), s(19f, 22f))
    val qrApp = d(76f, 92f)
    val qrSmall = d(64f, 72f)
    val qrSupport = d(100f, 80f)
    val linkTitle = s(15f, 17f)
    val themeTile = d(29f, 30f)

    companion object {
        /** The TV layout's reference height. */
        const val TV_HEIGHT_DP = 540f
        val Touch = SettingsDimens(1f, tv = false)
        fun tv(screenHeightDp: Int) = SettingsDimens((screenHeightDp / TV_HEIGHT_DP).coerceIn(0.85f, 1.4f), tv = true)
    }
}

val LocalSettingsDimens = staticCompositionLocalOf { SettingsDimens.Touch }

/** TV: the inner height of the right panel, so its content can be spread over it (touch: 0 = as tall as the content). */
val LocalPanelHeight = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * The panel's sections: at least [minGap] apart; spare height is shared between the gaps (each at most [maxGap]). With [pinLast]
 * the last section (the main buttons) sits at the bottom and takes whatever is left above it.
 */
class PanelArrangement(private val minGap: Dp, private val maxGap: Dp, private val pinLast: Boolean) : androidx.compose.foundation.layout.Arrangement.Vertical {
    override val spacing: Dp = minGap
    override fun androidx.compose.ui.unit.Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        val n = sizes.size
        if (n == 0) return
        val min = minGap.roundToPx()
        val max = maxGap.roundToPx().coerceAtLeast(min)
        val pin = pinLast && n > 1
        val spread = if (pin) n - 2 else n - 1          // gaps that share the spare height
        val free = totalSize - sizes.sum() - (if (pin) min else 0)
        val gap = if (spread <= 0) min else (free / spread).coerceIn(min, max)
        var y = 0
        for (i in 0 until n) {
            outPositions[i] = if (pin && i == n - 1) maxOf(y, totalSize - sizes[i]) else y
            y = outPositions[i] + sizes[i] + (if (pin && i == n - 2) min else gap)
        }
    }
}
