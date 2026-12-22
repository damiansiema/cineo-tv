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
    val tileHeight = d(44f, 56f)
    val tileGap = d(5f, 8f)
    val tileIconBox = d(30f, 36f)
    val tileIcon = d(16f, 19f)
    val tileTitle = s(14f, 15.5f)
    val tileSubtitle = s(11f, 12f)

    // panel
    val panelPadH = d(20f, 20f)
    val panelPadV = d(16f, 20f)
    val gap = d(8f, 12f)
    val headerIconBox = d(40f, 44f)
    val headerIcon = d(20f, 22f)
    val headerTitle = s(21f, 22f)
    val headerText = s(12f, 14f)

    // rows, cards, controls
    val rowHeight = d(44f, 56f)
    val rowPadH = d(14f, 16f)
    val rowPadV = d(6f, 9f)
    val rowText = s(13.5f, 15f)
    val rowCaption = s(11.5f, 12.5f)
    val body = s(13.5f, 15f)
    val caption = s(12f, 13.5f)
    val cardPad = d(12f, 16f)
    val buttonHeight = d(38f, 38f)
    val buttonText = s(13f, 14f)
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
    val stepMinHeight = d(60f, 0f)
    val stepNumber = s(18f, 22f)
    val statValue = s(22f, 26f)
    val previewHeight = d(60f, 120f)
    val previewText = listOf(s(12f, 15f), s(14f, 18f), s(17f, 22f))
    val qrApp = d(76f, 92f)
    val qrSmall = d(64f, 72f)
    val qrSupport = d(88f, 80f)
    val linkTitle = s(15f, 17f)
    val themeTile = d(22f, 30f)

    companion object {
        /** The TV layout's reference height. */
        const val TV_HEIGHT_DP = 540f
        val Touch = SettingsDimens(1f, tv = false)
        fun tv(screenHeightDp: Int) = SettingsDimens((screenHeightDp / TV_HEIGHT_DP).coerceIn(0.85f, 1.4f), tv = true)
    }
}

val LocalSettingsDimens = staticCompositionLocalOf { SettingsDimens.Touch }
