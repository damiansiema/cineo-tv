package com.tvplayer.poc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay

@Stable
class SearchState {
    var query by mutableStateOf("")
    var filter by mutableIntStateOf(0)               // 0 = all, 1 = movies, 2 = series
    var results by mutableStateOf<List<Movie>?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val gridState = LazyGridState()
    val focus = FocusMemory().also { it.track("grid", gridState) }
    var lastSearched: Pair<String, Int>? = null
}

internal val FILTERS = listOf("Wszystkie", "Filmy", "Seriale")

/** The debounced TMDb search while typing (changing the filter re-runs it); used by the TV and the phone layout. */
@Composable
internal fun SearchRunner(state: SearchState) {
    LaunchedEffect(state.query, state.filter) {
        val q = state.query.trim()
        if (q.length < 2) { state.results = null; state.error = null; state.loading = false; state.lastSearched = null; return@LaunchedEffect }
        if (state.lastSearched == q to state.filter && state.results != null) return@LaunchedEffect
        delay(350)
        state.loading = true; state.error = null
        try {
            state.results = Tmdb.search(q, when (state.filter) { 1 -> "movie"; 2 -> "tv"; else -> null })
            state.lastSearched = q to state.filter
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // the user kept typing: a newer search replaces this one
        } catch (t: Throwable) {
            state.error = t.message ?: t.toString()
        } finally { state.loading = false }
    }
}

@Composable
fun SearchTab(shell: ShellState, state: SearchState, onItem: (Movie) -> Unit) {
    val filterRequesters = remember { FILTERS.map { FocusRequester() } }

    SearchRunner(state)

    Column(Modifier.fillMaxSize().padding(start = ContentStart, end = 40.dp, top = maxOf(28.dp, ContentTop))) {
        val top = navTop
        val T = TopNavDimens
        // top island: it already shows "Wyszukiwanie" (TopNavDimens.searchShowTitle), tighter gaps
        if (!top || T.searchShowTitle) {
            Text("Wyszukiwanie", style = Typo.Title)
            Spacer(Modifier.height(if (top) T.searchFieldGap else 14.dp))
        }
        AppTextField(
            value = state.query,
            onValueChange = { state.query = it },
            hint = "Szukaj filmów i seriali…",
            modifier = Modifier.fillMaxWidth().rememberFocus(shell, state.focus, "field", default = true, requester = shell.entry),
            imeAction = ImeAction.Done,
            onDone = { // IME "Done" -> remember the search, focus the active filter chip
                Prefs.addSearch(state.query)
                runCatching { filterRequesters[state.filter].requestFocus() }
            },
        )
        Spacer(Modifier.height(if (top) T.searchFieldGap else 12.dp))
        // filters, and to their right suggestions while typing (same row: the results never jump down)
        val suggestions = RecentSearches.suggestions(Prefs.recentSearches, state.results.orEmpty().map { it.title }, state.query)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = if (top) T.searchFiltersPadV else 6.dp),
        ) {
            FILTERS.forEachIndexed { i, label ->
                CategoryChip(
                    label, selected = state.filter == i, onClick = { state.filter = i },
                    modifier = Modifier.rememberFocus(shell, state.focus, "filter:$i", requester = filterRequesters[i]),
                    compact = true,
                )
            }
            if (suggestions.isNotEmpty()) {
                Text("PODPOWIEDZI", style = Typo.Overline, modifier = Modifier.padding(start = 26.dp, end = 4.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(suggestions, key = { "sug:${it.lowercase()}" }) { text ->
                        CategoryChip(
                            text, selected = false,
                            onClick = { state.query = text; Prefs.addSearch(text) },
                            modifier = Modifier.rememberFocus(shell, state.focus, "sug:${text.lowercase()}"),
                            compact = true,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(if (top) T.searchResultsGap else 10.dp))

        val results = state.results
        when {
            state.query.trim().length < 2 -> RecentSearchesRow(shell, state)
            state.error != null -> Text("Błąd wyszukiwania: ${state.error!!.take(140)}", style = Typo.Label, color = Ink.Danger)
            state.loading && results == null -> SkeletonGrid()
            results != null && results.isEmpty() -> Text("Brak wyników dla „${state.query.trim()}”.", style = Typo.BodySecondary)
            results != null -> Box(Modifier.fillMaxSize()) {
                PosterGrid(shell, state.focus, state.gridState, "r", results, { Prefs.addSearch(state.query); onItem(it) }, typeBadge = true)
                if (state.loading) Spinner(Modifier.align(Alignment.TopEnd).padding(8.dp), size = 22.dp, color = Ink.TextSecondary)
            }
        }
    }
}

/** Empty field: the hint and, when there are any, recent searches (OK runs one again). */
@Composable
internal fun RecentSearchesRow(shell: ShellState, state: SearchState) {
    val recent = Prefs.recentSearches
    Column {
        Text("Wpisz co najmniej 2 znaki, aby wyszukać.", style = Typo.BodySecondary)
        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(22.dp))
            Text("OSTATNIO WYSZUKIWANE", style = Typo.Overline, modifier = Modifier.padding(start = 4.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
            ) {
                items(recent, key = { "recent:$it" }) { text ->
                    CategoryChip(
                        text, selected = false, onClick = { state.query = text },
                        modifier = Modifier.rememberFocus(shell, state.focus, "recent:$text"),
                        compact = true,
                    )
                }
                item(key = "recent-clear") {
                    CategoryChip(
                        "✕  Wyczyść", selected = false, onClick = { Prefs.clearSearches() },
                        modifier = Modifier.rememberFocus(shell, state.focus, "recent-clear"),
                        compact = true,
                    )
                }
            }
        }
    }
}
