package com.tvplayer.poc

import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.tvplayer.poc.ui.TvDialog
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.RowsBringIntoView
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** State of the Movies / Series tab: selected category chip, per-category paged list, grid scroll, last focus. */
@Stable
class BrowseState(val kind: MediaKind) {
    val categories = Catalog.categories(kind)
    var selected by mutableIntStateOf(0)
    var filters by mutableStateOf(Filters())
    private val lists = HashMap<String, PagedList>()
    val gridState = LazyGridState()
    val chipsState = androidx.compose.foundation.lazy.LazyListState()
    val focus = FocusMemory().also { it.track("grid", gridState); it.track("chips", chipsState) }

    fun list(index: Int = selected): PagedList {
        val endpoint = Catalog.endpoint(kind, categories[index], filters, java.time.LocalDate.now())
        return lists.getOrPut(endpoint) { PagedList(endpoint) }
    }
    val current get() = list()
    /** Focus-memory prefix of the grid: a different category or filter set is a different grid. */
    val gridKey get() = "g:${categories[selected].id}:${filters.hashCode()}"

    /** First page of a category (the rest comes while scrolling the grid). */
    suspend fun ensureLoaded(index: Int = selected) {
        val l = list(index)
        if (l.items.isEmpty() && !l.endReached) l.loadNext()
    }
}

@Composable
fun BrowseTab(shell: ShellState, state: BrowseState, title: String, onItem: (Movie) -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.selected, state.filters) { state.ensureLoaded(state.selected) }
    var filtersOpen by remember { mutableStateOf(false) }
    if (filtersOpen) FiltersDialog(state, onDismiss = { filtersOpen = false })
    // Dock -> content: the selected chip may be scrolled out of the chip bar (not composed) - bring it back, then focus it.
    DisposableEffect(state) {
        val fallback: suspend () -> Unit = {
            state.chipsState.scrollToItem(state.selected + 1) // + the "Filtry" chip in front
            withFrameNanos { }; withFrameNanos { }
            shell.entry.tryFocus()
        }
        shell.enterFallback = fallback
        onDispose { if (shell.enterFallback === fallback) shell.enterFallback = null }
    }

    // Moving along the chip bar selects the focused category after a short pause; OK selects at once.
    var focusedChip by remember { mutableIntStateOf(-1) }
    LaunchedEffect(focusedChip) {
        if (focusedChip >= 0 && focusedChip != state.selected) {
            delay(320)
            state.selected = focusedChip
        }
    }

    // the poster under focus is shown on top (logo, year, score, overview), like on the home screen
    var preview by remember(state) { mutableStateOf<Movie?>(null) }
    LaunchedEffect(state.selected, state.filters) { preview = null } // another category: start from its first title
    Column(Modifier.fillMaxSize()) {
    HomePreview(preview ?: state.current.items.firstOrNull(), height = 210.dp, label = title.uppercase())
    Column(Modifier.fillMaxSize().padding(start = ContentStart, end = 40.dp)) {
        LazyRow(
            state = state.chipsState,
            overscrollEffect = null,
            contentPadding = PaddingValues(vertical = if (navTop) TopNavDimens.chipsPadV else 8.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "filters", contentType = "chip") {
                CategoryChip(
                    compact = true,
                    label = if (state.filters.active) "Filtry · ${state.filters.count}" else "Filtry",
                    selected = state.filters.active,
                    onClick = { filtersOpen = true },
                    modifier = Modifier.rememberFocus(shell, state.focus, "chip:filters"),
                )
            }
            itemsIndexed(state.categories, key = { _, c -> c.id }, contentType = { _, _ -> "chip" }) { i, c ->
                CategoryChip(
                    compact = true,
                    label = c.label,
                    selected = i == state.selected,
                    onClick = { state.selected = i },
                    onFocusChange = { f -> if (f) focusedChip = i else if (focusedChip == i) focusedChip = -1 },
                    modifier = Modifier.rememberFocus(
                        shell, state.focus, "chip:${c.id}",
                        default = i == state.selected,
                        requester = if (i == state.selected) shell.entry else null,
                    ),
                )
            }
        }
        Spacer(Modifier.height(if (navTop) TopNavDimens.chipsToGrid else 4.dp))

        val list = state.current
        val items = list.items
        when {
            items.isEmpty() && list.endReached -> Box(Modifier.fillMaxSize(), Alignment.TopStart) {
                Text(if (state.filters.active) "Brak tytułów dla wybranych filtrów." else "Brak tytułów w tej kategorii.", style = Typo.BodySecondary)
            }
            items.isNotEmpty() -> PosterGrid(
                shell, state.focus, state.gridState, state.gridKey, items, onItem, paged = list,
                onFocused = { preview = it },
                snapRows = true,
            )
            list.error != null -> Column {
                Text("Nie udało się pobrać kategorii", style = Typo.Headline)
                Spacer(Modifier.height(6.dp))
                Text(list.error!!.take(160), style = Typo.Caption)
                Spacer(Modifier.height(14.dp))
                TvButton("Spróbuj ponownie", { scope.launch { state.ensureLoaded() } }, kind = ButtonKind.Primary)
            }
            else -> SkeletonGrid(snapRows = true)
        }
    }
    }
}

/** Sort / decade / minimum rating for the Movies or Series tab; changes apply at once. */
@Composable
internal fun FiltersDialog(state: BrowseState, onDismiss: () -> Unit) {
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { done.requestFocus() } }
    val f = state.filters
    TvDialog(onDismiss = onDismiss, width = 760.dp) {
        Text("Filtry", style = Typo.Headline)
        Spacer(Modifier.height(16.dp))
        FilterRow("SORTOWANIE", SortBy.entries.map { it.label to (f.sort == it) }) { i -> state.filters = f.copy(sort = SortBy.entries[i]) }
        FilterRow(
            "LATA",
            listOf("Wszystkie" to (f.decade == null)) + Filters.DECADES.map { Filters.decadeLabel(it) to (f.decade == it) },
        ) { i -> state.filters = f.copy(decade = if (i == 0) null else Filters.DECADES[i - 1]) }
        FilterRow(
            "OCENA",
            listOf("Dowolna" to (f.minRating == null)) + Filters.RATINGS.map { "$it+" to (f.minRating == it) },
        ) { i -> state.filters = f.copy(minRating = if (i == 0) null else Filters.RATINGS[i - 1]) }
        Spacer(Modifier.height(20.dp))
        Row {
            TvButton("Gotowe", onDismiss, Modifier.focusRequester(done), kind = ButtonKind.Primary)
            Spacer(Modifier.width(12.dp))
            TvButton("Wyczyść", { state.filters = Filters() })
        }
    }
}

@Composable
private fun FilterRow(title: String, options: List<Pair<String, Boolean>>, onPick: (Int) -> Unit) {
    Text(title, style = Typo.Overline)
    LazyRow(
        overscrollEffect = null,
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        itemsIndexed(options, contentType = { _, _ -> "chip" }) { i, (label, selected) ->
            CategoryChip(label, selected = selected, onClick = { onPick(i) })
        }
    }
    Spacer(Modifier.height(6.dp))
}

// Movies / Series: 6 columns, so one whole row with its captions fits under the chips; the row spacing keeps both
// the row above and the row below off screen. Search keeps the 5-column grid.
private val SnapTop: androidx.compose.ui.unit.Dp get() = if (navTop) TopNavDimens.gridTop else 6.dp
private val SnapRowSpacingSide = 44.dp
/** Rows of the snapping grid (Movies / Series): the top island has its own, tighter sizes (see [TopNavDimens]). */
private val SnapRowSpacing: androidx.compose.ui.unit.Dp get() = if (navTop) TopNavDimens.gridRowSpacing else SnapRowSpacingSide
private val snapColumns: Int get() = if (navTop) TopNavDimens.gridColumns else 6
private val snapColumnGap: androidx.compose.ui.unit.Dp get() = if (navTop) TopNavDimens.gridColumnGap else 14.dp

/** Poster grid: 5 columns, or with [snapRows] 6 smaller ones where the focused row always sits at the top. */
@Composable
fun PosterGrid(
    shell: ShellState,
    mem: FocusMemory,
    gridState: LazyGridState,
    keyPrefix: String,
    items: List<Movie>,
    onItem: (Movie) -> Unit,
    typeBadge: Boolean = false,
    /** When set, the next page is loaded as the grid nears its end, with a spinner / retry row at the bottom. */
    paged: PagedList? = null,
    /** Told which poster has the focus (the preview strip on top of the Movies / Series tabs). */
    onFocused: ((Movie) -> Unit)? = null,
    snapRows: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    if (paged != null) LoadMoreEffect(gridState, paged, extraItems = 1)
    // phone / tablet: as many columns as fit the width, normal touch scrolling (no row snapping)
    val mobile = LocalMobile.current
    val snap = snapRows && !mobile
    RowsBringIntoView(SnapTop, enabled = snap) { LazyVerticalGrid(
        columns = if (mobile) GridCells.Adaptive(MobilePosterWidth) else GridCells.Fixed(if (snapRows) snapColumns else 5),
        state = gridState,
        overscrollEffect = null,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = if (snap) SnapTop else 10.dp, bottom = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(if (mobile) 10.dp else if (snapRows) snapColumnGap else 16.dp),
        verticalArrangement = Arrangement.spacedBy(if (snap) SnapRowSpacing else 14.dp),
    ) {
        items(items, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { item ->
            PosterCard(
                item,
                onClick = { onItem(item) },
                // a grid is only a restore target (the chip bar / search field is the entry element)
                modifier = Modifier
                    .let { m -> if (onFocused == null) m else m.onFocusChanged { if (it.hasFocus) onFocused(item) } }
                    .rememberFocus(shell, mem, "$keyPrefix:${item.mediaType}:${item.id}"),
                width = null,
                typeBadge = typeBadge,
            )
        }
        if (paged != null && !paged.endReached) {
            item(key = "more", span = { GridItemSpan(maxLineSpan) }, contentType = "more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                    if (paged.error != null) {
                        TvButton("Nie udało się wczytać kolejnych – spróbuj ponownie", { scope.launch { paged.loadNext() } }, compact = true)
                    } else {
                        Spinner(size = 22.dp, color = Ink.TextSecondary)
                    }
                }
            }
        }
    } }
}

@Composable
fun SkeletonGrid(snapRows: Boolean = false) {
    val mobile = LocalMobile.current
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = if (mobile) GridCells.Adaptive(MobilePosterWidth) else GridCells.Fixed(if (snapRows) snapColumns else 5),
            userScrollEnabled = false,
            overscrollEffect = null,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = if (snapRows) SnapTop else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(if (snapRows) snapColumnGap else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (snapRows) SnapRowSpacing else 14.dp),
        ) {
            items((1..if (snapRows) 12 else 10).toList(), key = { it }, contentType = { "skeleton" }) { SkeletonPoster() }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spinner(size = 22.dp, color = Ink.TextSecondary)
        }
    }
}
