package com.tvplayer.poc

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
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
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
    private val lists = HashMap<String, PagedList>()
    val gridState = LazyGridState()
    val chipsState = androidx.compose.foundation.lazy.LazyListState()
    val focus = FocusMemory()

    fun list(index: Int = selected): PagedList = categories[index].let { c -> lists.getOrPut(c.id) { PagedList(c.endpoint) } }
    val current get() = list()

    /** First page of a category (the rest comes while scrolling the grid). */
    suspend fun ensureLoaded(index: Int = selected) {
        val l = list(index)
        if (l.items.isEmpty() && !l.endReached) l.loadNext()
    }
}

@Composable
fun BrowseTab(shell: ShellState, state: BrowseState, title: String, onItem: (Movie) -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.selected) { state.ensureLoaded(state.selected) }
    // Dock -> content: the selected chip may be scrolled out of the chip bar (not composed) - bring it back, then focus it.
    DisposableEffect(state) {
        val fallback: suspend () -> Unit = {
            state.chipsState.scrollToItem(state.selected)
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

    Column(Modifier.fillMaxSize().padding(start = ContentStart, end = 40.dp, top = 28.dp)) {
        Text(title, style = Typo.Title)
        Spacer(Modifier.height(14.dp))
        LazyRow(
            state = state.chipsState,
            overscrollEffect = null,
            contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(state.categories, key = { _, c -> c.id }, contentType = { _, _ -> "chip" }) { i, c ->
                CategoryChip(
                    c.label,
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
        Spacer(Modifier.height(14.dp))

        val list = state.current
        val items = list.items
        when {
            items.isEmpty() && list.endReached -> Box(Modifier.fillMaxSize(), Alignment.TopStart) {
                Text("Brak tytułów w tej kategorii.", style = Typo.BodySecondary)
            }
            items.isNotEmpty() -> PosterGrid(
                shell, state.focus, state.gridState, "g:${state.categories[state.selected].id}", items, onItem, paged = list,
            )
            list.error != null -> Column {
                Text("Nie udało się pobrać kategorii", style = Typo.Headline)
                Spacer(Modifier.height(6.dp))
                Text(list.error!!.take(160), style = Typo.Caption)
                Spacer(Modifier.height(14.dp))
                TvButton("Spróbuj ponownie", { scope.launch { state.ensureLoaded() } }, kind = ButtonKind.Primary)
            }
            else -> SkeletonGrid()
        }
    }
}

/** 5-column poster grid (4–5 columns fit a TV nicely at this density). */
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
) {
    val scope = rememberCoroutineScope()
    if (paged != null) LoadMoreEffect(gridState, paged, extraItems = 1)
    LazyVerticalGrid(
        columns = GridCells.Fixed(5),
        state = gridState,
        overscrollEffect = null,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 56.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(items, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { item ->
            PosterCard(
                item,
                onClick = { onItem(item) },
                // a grid is only a restore target (the chip bar / search field is the entry element)
                modifier = Modifier.rememberFocus(shell, mem, "$keyPrefix:${item.mediaType}:${item.id}"),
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
    }
}

@Composable
fun SkeletonGrid() {
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            userScrollEnabled = false,
            overscrollEffect = null,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items((1..10).toList(), key = { it }, contentType = { "skeleton" }) { SkeletonPoster() }
        }
        Row(Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spinner(size = 22.dp, color = Ink.TextSecondary)
        }
    }
}
