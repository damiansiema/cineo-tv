package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.NavIconView
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Side margin of the phone / tablet pages. */
private val Edge = 16.dp

/**
 * The phone / tablet shell: the tab on top, a bottom bar with Główna / Filmy / Seriale / Szukaj / Dostawcy.
 * Uses the same state as the TV shell ([ShellState]): rows, pages and searches survive opening a title.
 * "Dostawcy" opens the providers screen (in landscape, like on the TV).
 */
@Composable
fun MobileShell(
    shell: ShellState,
    onItem: (Movie) -> Unit,
    onContinue: (WatchEntry) -> Unit,
    onProviders: () -> Unit,
) {
    // the catalogue starts loading at once (the TV start animation is not shown on phones)
    LaunchedEffect(Unit) {
        shell.splash = false
        if (shell.home.rows == null && shell.home.error == null) shell.home.load()
    }
    // no start animation on phones: the start sound just rings briefly under the logo
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }
        StartupSound.play() // with the first drawn frame (the logo on top), not before it
        kotlinx.coroutines.delay(1800)
        StartupSound.fadeOut()
        PythonRuntime.startNow()
    }
    // Back on another tab goes to Główna first; on Główna it asks before leaving the app
    BackHandler(enabled = shell.tab != Tab.HOME) { shell.tab = Tab.HOME }
    var askExit by remember { mutableStateOf(false) }
    BackHandler(enabled = shell.tab == Tab.HOME && !askExit) { askExit = true }
    if (askExit) ExitConfirmDialog(onStay = { askExit = false })
    Column(Modifier.fillMaxSize().background(Ink.Base)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (shell.tab) {
                Tab.MOVIES -> MobileBrowse(shell, shell.movies, "Filmy", onItem)
                Tab.SERIES -> MobileBrowse(shell, shell.series, "Seriale", onItem)
                Tab.SEARCH -> MobileSearch(shell, shell.search, onItem)
                else -> MobileHome(shell.home, onItem, onContinue)
            }
        }
        MobileNavBar(shell.tab) { t -> if (t == Tab.SETTINGS) onProviders() else shell.tab = t }
    }
}

@Composable
private fun MobileNavBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Ink.Surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
        Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically) {
            for (t in Tab.entries) {
                val active = t == current
                val color = if (active) Ink.Accent else Ink.TextSecondary
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    NavIconView(t.icon, color, size = 22.dp)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        when (t) {
                            Tab.HOME -> "Główna"
                            Tab.SEARCH -> "Szukaj"
                            else -> t.label
                        },
                        style = Typo.Caption.copy(fontSize = 11.sp, color = color),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** A row title on the phone pages. */
@Composable
private fun RowTitle(text: String) {
    Text(
        text, style = Typo.Headline.copy(fontSize = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = Edge, end = Edge, bottom = 8.dp),
    )
}

/** Główna on a phone: the "Polecane" banner, then the same rows as on the TV, scrolled with the finger. */
@Composable
private fun MobileHome(state: HomeTabState, onItem: (Movie) -> Unit, onContinue: (WatchEntry) -> Unit) {
    val scope = rememberCoroutineScope()
    val history = WatchHistory.entries
    var menuFor by remember { mutableStateOf<WatchEntry?>(null) }
    menuFor?.let { e -> ContinueMenu(e, onDismiss = { menuFor = null }) }
    var posterMenuFor by remember { mutableStateOf<Movie?>(null) }
    posterMenuFor?.let { m -> PosterMenu(m, onDismiss = { posterMenuFor = null }) }
    var genresOpen by remember { mutableStateOf(false) }
    if (genresOpen) GenresDialog(onDismiss = { genresOpen = false })
    // personal and genre rows: the same rules as on the TV (see HomeTab)
    val catalogReady = state.rows != null
    LaunchedEffect(catalogReady, Taste.ratings, Taste.lastFinished, Prefs.homeGenres) {
        if (!catalogReady) return@LaunchedEffect
        delay(400)
        val exclude = Taste.ratings.map { it.key }.toSet() +
            WatchHistory.entries.map { "${it.mediaType}:${it.tmdbId}" } +
            listOfNotNull(Taste.lastFinished?.let { TasteLogic.key(it) })
        state.syncPersonal(Taste.liked, Taste.disliked, Taste.lastFinished, HomeGenres.selected(Prefs.homeGenres), exclude)
    }
    val hidden = remember(Taste.ratings) { Taste.disliked.map { TasteLogic.key(it) }.toSet() }
    LaunchedEffect(Unit) { if (state.rows == null && state.error == null) state.load() }

    val rows = state.rows
    when {
        state.error != null -> Column(Modifier.fillMaxSize().padding(Edge)) {
            Text("Nie udało się pobrać katalogu z TMDb", style = Typo.Headline)
            Spacer(Modifier.height(8.dp))
            Text(state.error!!.lines().take(4).joinToString("\n"), style = Typo.Caption, maxLines = 6)
            Spacer(Modifier.height(16.dp))
            TvButton("Spróbuj ponownie", { scope.launch { state.load() } }, kind = ButtonKind.Primary)
        }
        rows == null -> MobileHomeSkeleton()
        else -> LazyColumn(
            state = state.listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // on top just the Cineo mark on the black page (no "Polecane" banner on phones)
            item(key = "brand", contentType = "brand") { Brand() }
            if (history.isNotEmpty()) {
                item(key = "continue", contentType = "row") {
                    Column {
                        RowTitle("Kontynuuj oglądanie")
                        LazyRow(
                            state = state.rowState("continue"),
                            contentPadding = PaddingValues(horizontal = Edge),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(history, key = { "${it.mediaType}:${it.tmdbId}" }, contentType = { "continue" }) { e ->
                                ContinueCard(e, onClick = { onContinue(e) }, width = MobileContinueWidth, onLongClick = { menuFor = e })
                            }
                        }
                    }
                }
            }
            val myList = MyList.items
            if (myList.isNotEmpty()) {
                item(key = "mylist", contentType = "row") {
                    Column {
                        RowTitle("Moja lista")
                        LazyRow(
                            state = state.rowState("mylist"),
                            contentPadding = PaddingValues(horizontal = Edge),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(myList, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { m ->
                                PosterCard(m, onClick = { onItem(m) }, width = MobilePosterWidth, typeBadge = true, onLongClick = { posterMenuFor = m })
                            }
                        }
                    }
                }
            }
            val allRows = buildList {
                rows.firstOrNull()?.let { add(it) }
                addAll(state.personalRows)
                addAll(rows.drop(1))
                addAll(state.genreRows)
            }.filter { r -> r.list.items.any { TasteLogic.key(it) !in hidden } }
            items(allRows, key = { it.id }, contentType = { "row" }) { row ->
                val rowItems = row.list.items.filter { TasteLogic.key(it) !in hidden }
                Column {
                    RowTitle(row.title)
                    LazyRow(
                        state = state.rowState(row.id),
                        contentPadding = PaddingValues(horizontal = Edge),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(rowItems, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { m ->
                            PosterCard(
                                m, onClick = { onItem(m) }, width = MobilePosterWidth,
                                typeBadge = row.id == "trending" || row.id.startsWith("foryou") || row.id.startsWith("because"),
                                onLongClick = { posterMenuFor = m },
                            )
                        }
                        if (!row.list.endReached) {
                            item(key = "more", contentType = "more") {
                                LoadMoreTile(
                                    loading = row.list.loading,
                                    failed = row.list.error != null,
                                    onClick = { scope.launch { row.list.loadNext() } },
                                    width = MobilePosterWidth,
                                )
                            }
                        }
                    }
                }
            }
            item(key = "settings", contentType = "settings") {
                Column(Modifier.padding(horizontal = Edge), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton("Wybierz gatunki na ekranie głównym", { genresOpen = true }, Modifier.fillMaxWidth(), compact = true)
                    TvButton(
                        if (Prefs.motion) "Ruch tła: włączony" else "Ruch tła: wyłączony",
                        { Prefs.toggleMotion() }, Modifier.fillMaxWidth(), compact = true,
                    )
                    TvButton(
                        if (Prefs.startupSound) "Dźwięk na starcie: włączony" else "Dźwięk na starcie: wyłączony",
                        { Prefs.toggleStartupSound() }, Modifier.fillMaxWidth(), compact = true,
                    )
                    Text("Przytrzymaj plakat, aby go ocenić lub dodać do listy", style = Typo.Caption.copy(color = Ink.TextTertiary))
                }
            }
        }
    }
}

/** The Cineo mark on top of Główna, on the black page. */
@Composable
private fun Brand() {
    Row(
        Modifier.fillMaxWidth().background(Ink.Base).padding(start = Edge, end = Edge, top = 20.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(R.drawable.ic_cineo_logo),
            contentDescription = "Cineo",
            modifier = Modifier.size(40.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text("Cineo", style = Typo.Title.copy(fontSize = 32.sp))
    }
}

@Composable
private fun MobileHomeSkeleton() {
    Column(Modifier.fillMaxSize()) {
        Brand()
        repeat(2) {
            Spacer(Modifier.height(20.dp))
            SkeletonBox(Modifier.padding(horizontal = Edge).width(160.dp).height(18.dp), radius = 6.dp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.padding(horizontal = Edge), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(4) { SkeletonBox(Modifier.width(MobilePosterWidth).aspectRatio(2f / 3f)) }
            }
        }
    }
}

/** Filmy / Seriale on a phone: categories as chips, filters, and a poster grid that fits the width. */
@Composable
private fun MobileBrowse(shell: ShellState, state: BrowseState, title: String, onItem: (Movie) -> Unit) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.selected, state.filters) { state.ensureLoaded(state.selected) }
    var filtersOpen by remember { mutableStateOf(false) }
    if (filtersOpen) FiltersDialog(state, onDismiss = { filtersOpen = false })
    Column(Modifier.fillMaxSize()) {
        Text(title, style = Typo.Title.copy(fontSize = 26.sp), modifier = Modifier.padding(start = Edge, end = Edge, top = 14.dp))
        LazyRow(
            state = state.chipsState,
            contentPadding = PaddingValues(horizontal = Edge, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "filters", contentType = "chip") {
                CategoryChip(
                    if (state.filters.active) "Filtry · ${state.filters.count}" else "Filtry",
                    selected = state.filters.active,
                    onClick = { filtersOpen = true },
                    compact = true,
                )
            }
            itemsIndexed(state.categories, key = { _, c -> c.id }, contentType = { _, _ -> "chip" }) { i, c ->
                CategoryChip(c.label, selected = i == state.selected, onClick = { state.selected = i }, compact = true)
            }
        }
        val list = state.current
        val items = list.items
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp)) {
            when {
                items.isEmpty() && list.endReached -> Text(
                    if (state.filters.active) "Brak tytułów dla wybranych filtrów." else "Brak tytułów w tej kategorii.",
                    style = Typo.BodySecondary, modifier = Modifier.padding(6.dp),
                )
                items.isNotEmpty() -> PosterGrid(shell, state.focus, state.gridState, state.gridKey, items, onItem, paged = list)
                list.error != null -> Column(Modifier.padding(6.dp)) {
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
}

/** Szukaj on a phone: the field (system keyboard), Wszystkie / Filmy / Seriale, suggestions and the results grid. */
@Composable
private fun MobileSearch(shell: ShellState, state: SearchState, onItem: (Movie) -> Unit) {
    SearchRunner(state)
    val focusManager = LocalFocusManager.current
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Text("Szukaj", style = Typo.Title.copy(fontSize = 26.sp), modifier = Modifier.padding(start = 4.dp, top = 14.dp))
        Spacer(Modifier.height(10.dp))
        AppTextField(
            value = state.query,
            onValueChange = { state.query = it },
            hint = "Szukaj filmów i seriali…",
            modifier = Modifier.fillMaxWidth(),
            imeAction = ImeAction.Done,
            // the keyboard's search key: remember the search and hide the keyboard
            onDone = { Prefs.addSearch(state.query); focusManager.clearFocus() },
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(vertical = 10.dp),
        ) {
            FILTERS.forEachIndexed { i, label ->
                CategoryChip(label, selected = state.filter == i, onClick = { state.filter = i }, compact = true)
            }
        }
        val suggestions = RecentSearches.suggestions(Prefs.recentSearches, state.results.orEmpty().map { it.title }, state.query)
        if (suggestions.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                items(suggestions, key = { "sug:${it.lowercase()}" }) { text ->
                    CategoryChip(text, selected = false, onClick = { state.query = text; Prefs.addSearch(text) }, compact = true)
                }
            }
        }
        val results = state.results
        when {
            state.query.trim().length < 2 -> RecentSearchesRow(shell, state)
            state.error != null -> Text("Błąd wyszukiwania: ${state.error!!.take(140)}", style = Typo.Label, color = Ink.Danger)
            state.loading && results == null -> SkeletonGrid()
            results != null && results.isEmpty() -> Text("Brak wyników dla „${state.query.trim()}”.", style = Typo.BodySecondary)
            results != null -> Box(Modifier.fillMaxSize()) {
                PosterGrid(shell, state.focus, state.gridState, "r", results, { Prefs.addSearch(state.query); focusManager.clearFocus(); onItem(it) }, typeBadge = true)
                if (state.loading) Spinner(Modifier.align(Alignment.TopEnd).padding(8.dp), size = 22.dp, color = Ink.TextSecondary)
            }
        }
    }
}
