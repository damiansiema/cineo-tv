package com.tvplayer.poc

import androidx.compose.ui.unit.dp

/**
 * Settings → Wygląd → "Górna": every size of the top-island layout in one place (TV, 960 x 540 dp with the safe areas),
 * so it can be tuned here. The side dock does not use any of them.
 *
 * Budget (540 dp): Home = strip + row title + a whole row of posters with both caption lines + the next row's title;
 * Movies / Series = strip + chips + a whole row of posters + the top of the next row; Search = field + filters + a whole
 * row of results.
 */
object TopNavDimens {
    // ---- island: one fixed height, collapsed and expanded (only the width changes) ----
    val islandTop = 27.dp            // TV safe area
    val islandPadding = 4.dp
    val itemHeight = 34.dp
    val islandHeight = itemHeight + islandPadding * 2
    val iconSize = 20.dp
    val logoSize = 24.dp
    val itemPadCollapsed = 8.dp      // horizontal only
    val itemPadExpanded = 12.dp

    // ---- content below the island ----
    val contentStart = 48.dp         // full width, TV safe margin only
    val contentTop = islandTop + islandHeight + 10.dp
    /** Background band behind the island (Home scrolled with the banner): solid down to the island's bottom, then fades. */
    val bandFade = 36.dp
    val bandSolidFraction = 0.75f    // solid to 10 dp below the island: (27 + 42 + 10) / (27 + 42 + 36)
    /** Where the texts of the preview strip / banner start (the picture runs under the island). */
    val textTop = islandTop + islandHeight + 8.dp

    // ---- preview strip (Home without the banner, Movies, Series) and the Home banner: the same pattern ----
    val stripLogoHeight = 48.dp
    val stripGap = 4.dp
    val stripOverviewLines = 2
    /** Strip height without / with the small caption ("FILMY") above the logo. */
    val stripHeight = textTop + 120.dp
    val stripHeightLabelled = textTop + 140.dp
    val heroLogoHeight = 64.dp
    val heroHeight = textTop + 226.dp

    // ---- Home rows ----
    val homeRowsTop = 0.dp
    val homeRowSpacing = 10.dp
    val homeRowPadV = 8.dp           // above and below the cards of a row
    val homeRowCardTop = 46.dp       // the focused card's distance from the top of the rows (its title above it)
    val homePosterWidth = 112.dp     // 128 with the side dock (-12.5 %); skeleton only, the rows compute it:
    /** Home rows: whole tiles between the 48 dp margins (864 dp): 7 posters ≈ 111 dp, 3 "Kontynuuj" cards = 276 dp. */
    val homeRowVisible = 7
    val homeRowGap = 14.dp
    val homeContinueVisible = 3
    val homeContinueGap = 18.dp

    // ---- Movies / Series ----
    val chipsPadV = 4.dp
    val chipsToGrid = 0.dp
    val gridTop = 6.dp
    val gridColumns = 7              // full width: 7 columns ≈ 112 dp posters (6 would be ≈ 133 dp)
    val gridColumnGap = 12.dp
    val gridRowSpacing = 30.dp       // 44 with the side dock: the next row peeks in below

    // ---- Search ----
    val searchShowTitle = false      // the island already shows "Wyszukiwanie"
    val searchFieldGap = 6.dp
    val searchFiltersPadV = 4.dp
    val searchResultsGap = 4.dp
}
