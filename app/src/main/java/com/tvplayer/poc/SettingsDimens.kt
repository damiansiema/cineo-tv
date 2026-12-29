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
    /** TV: the Android TV safe area top and bottom (about 27 dp; sides stay as they were). */
    val screenTop = d(27f, 8f)
    val screenBottom = d(27f, 8f)
    val screenEnd = d(28f, 16f)
    val title = s(21f, 26f)
    val subtitle = s(11.5f, 13f)
    /** Between the screen's header (title + subtitle) and the two columns. */
    val headerGap = d(8f, 12f)
    val columnGap = d(14f, 16f)

    // category list
    val listWidth = d(252f, 320f)
    val tileHeight = d(48f, 56f)
    /** TV: the tiles share the list's height (= the panel's), within these limits. */
    val tileMin = d(42f, 56f)
    val tileMax = d(54f, 56f)
    val tileGap = d(4.5f, 8f)
    val tileIconBox = d(30f, 36f)
    val tileIcon = d(16f, 19f)
    val tileTitle = s(14f, 15.5f)
    val tileSubtitle = s(11f, 12f)

    // panel
    val panelPadH = d(20f, 20f)
    val panelPadV = d(14f, 20f)
    /** The one vertical gap between rows / sections of a panel (the same in every category). */
    val gap = d(11f, 12f)
    /** Between the items of one list (the account's ticked points). */
    val listGap = d(9f, 12f)
    val headerIconBox = d(40f, 44f)
    val headerIcon = d(20f, 22f)
    val headerTitle = s(23f, 22f)
    val headerText = s(12f, 14f)

    // rows, cards, controls
    /** [SettingRow]: one height everywhere (taller only for a two-line caption). */
    val rowHeight = d(47f, 56f)
    val rowPadH = d(14f, 16f)
    val rowPadV = d(6f, 9f)
    val rowText = s(15f, 15f)
    val rowCaption = s(12.5f, 12.5f)
    val body = s(13.5f, 15f)
    val caption = s(12f, 13.5f)
    val cardPad = d(12f, 16f)
    /** [ActionBar] buttons. */
    val buttonHeight = d(42f, 44f)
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
    val stepPad = d(14f, 14f)
    val stepNumber = s(18f, 22f)
    val statValue = s(22f, 26f)
    val previewHeight = d(84f, 120f)
    val previewText = listOf(s(13f, 15f), s(15.5f, 18f), s(19f, 22f))
    val qrApp = d(68f, 92f)
    val qrSmall = d(64f, 72f)
    val qrSupport = d(82f, 80f)
    /** [QrTile] (Wesprzyj): the code grows with the free height, within these. */
    val qrTileMin = d(110f, 80f)
    val qrTileMax = d(140f, 140f)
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

/**
 * True when the panel has a fixed height (TV, wide tablet): its content then scrolls by itself above a fixed [ActionBar].
 * False on a phone, where the whole page scrolls and the bar simply follows the content.
 */
val LocalPanelFixed = androidx.compose.runtime.staticCompositionLocalOf { false }

/** TV two columns: the selected category tile on the left. ◀ from the first segment of a choice goes there
 *  (not to whatever lies up-left, e.g. a theme card in Wygląd). Null on the phone. */
val LocalCategoryEntry = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.ui.focus.FocusRequester?> { null }
