package com.tvplayer.poc

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import com.tvplayer.poc.ui.TvDialog
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.MetaLine
import com.tvplayer.poc.ui.LiquidButton
import com.tvplayer.poc.ui.HeroInk
import com.tvplayer.poc.ui.Pill
import com.tvplayer.poc.ui.RowBringIntoView
import com.tvplayer.poc.ui.RowsBringIntoView
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A home row: a TMDb list that grows page by page while the user scrolls right (at most [maxPages] pages). */
class HomeRow(
    val id: String,
    val title: String,
    endpoint: String,
    maxPages: Int = HOME_ROW_PAGES,
    source: (suspend (Int) -> Tmdb.Page)? = null,
) {
    val list = PagedList(endpoint, maxPages = maxPages, source = source)
}

private const val HOME_ROW_PAGES = 10 // a row starts with 20 titles; "Załaduj więcej" adds 20 at a time, up to 200

@Stable
class HomeTabState {
    var hero by mutableStateOf<Movie?>(null)
    /** The title under focus, for the preview strip on top (when the big banner is off). */
    var preview by mutableStateOf<Movie?>(null)
    var rows by mutableStateOf<List<HomeRow>?>(null)
    var error by mutableStateOf<String?>(null)
    val listState = LazyListState()
    private val rowStates = HashMap<String, LazyListState>()
    fun rowState(id: String): LazyListState = rowStates.getOrPut(id) { LazyListState().also { focus.track("row:$id", it) } }
    /** Every row back at its first card (the dock's entry element is the first card of the first row). */
    suspend fun rowsToStart() { rowStates.values.forEach { if (it.firstVisibleItemIndex != 0 || it.firstVisibleItemScrollOffset != 0) it.scrollToItem(0) } }
    val focus = FocusMemory().also { it.track("column", listState) }

    /** "Polecane dla Ciebie" and "Bo obejrzałeś…" (shown after the first row) and the genre rows (at the end). */
    var personalRows by mutableStateOf<List<HomeRow>>(emptyList())
    var genreRows by mutableStateOf<List<HomeRow>>(emptyList())
    private val extraCache = HashMap<String, HomeRow>()

    /**
     * Rebuilds the personal and genre rows from the current taste / settings; a row that did not change keeps its
     * loaded pages (and scroll position), a new one loads its first page.
     */
    suspend fun syncPersonal(liked: List<Movie>, disliked: List<Movie>, last: Movie?, genres: List<HomeGenre>, exclude: Set<String>) {
        val personal = buildList {
            if (liked.isNotEmpty()) {
                val seeds = liked.take(TasteLogic.SEED_LIKED) + disliked.take(TasteLogic.SEED_DISLIKED)
                val id = "foryou:" + seeds.joinToString(",") { TasteLogic.key(it) }
                add(extraCache.getOrPut(id) {
                    HomeRow(id, "Polecane dla Ciebie", "foryou", maxPages = 1) { _ -> Tmdb.Page(Tmdb.forYou(liked, disliked, exclude), 1) }
                })
            }
            if (last != null) {
                val id = "because:" + TasteLogic.key(last)
                add(extraCache.getOrPut(id) {
                    HomeRow(id, "Bo obejrzałeś: ${last.title}", "${last.mediaType}/${last.id}/recommendations?language=pl-PL", maxPages = 2)
                })
            }
        }
        val genre = genres.map { g -> extraCache.getOrPut("g:${g.key}") { HomeRow("g:${g.key}", g.label, HomeGenres.endpoint(g)) } }
        personalRows = personal
        genreRows = genre
        coroutineScope {
            (personal + genre).filter { it.list.items.isEmpty() && !it.list.endReached }.forEach { r -> launch { r.list.loadNext() } }
        }
    }

    private var loading = false

    /** Started by the shell already under the start screen, and by the tab / "Spróbuj ponownie": only one at a time. */
    suspend fun load() {
        if (loading) return
        loading = true
        try { loadRows() } finally { loading = false }
    }

    /** First page of every row (small JSON requests); the posters load only for tiles that are on screen. */
    private suspend fun loadRows() {
        error = null
        val all = listOf(
            HomeRow("trending", "Na czasie", "trending/all/week?language=pl-PL"),
            HomeRow("movies", "Popularne filmy", "movie/popular?language=pl-PL"),
            HomeRow("tv", "Popularne seriale", "tv/popular?language=pl-PL"),
            HomeRow("now", "Teraz w kinach", "movie/now_playing?language=pl-PL&region=PL"),
            HomeRow("onair", "Nowe odcinki", "tv/on_the_air?language=pl-PL"),
            HomeRow("top", "Najlepiej oceniane filmy", "movie/top_rated?language=pl-PL"),
            HomeRow("toptv", "Najlepiej oceniane seriale", "tv/top_rated?language=pl-PL"),
        )
        // Incremental: "Na czasie" first (hero + first row appear as soon as it arrives; it also warms up the HTTP/2
        // connection so the rest does not open six TLS handshakes at once), then the other rows in parallel, each
        // appearing when its own first page lands.
        val t = all.first().list
        t.loadNext()
        if (t.items.isEmpty()) {
            error = t.error ?: "TMDb nie zwróciło żadnych pozycji"
            StartupGate.homeReady.complete(Unit)
            return
        }
        hero = t.items.firstOrNull { it.backdropPath != null && it.overview.isNotBlank() } ?: t.items.first()
        rows = listOf(all.first())
        StartupGate.homeReady.complete(Unit)
        coroutineScope {
            all.drop(1).forEach { r ->
                launch {
                    r.list.loadNext()
                    // a row whose first page failed is simply left out; the order stays the declared one
                    rows = all.filter { it.list.items.isNotEmpty() }
                }
            }
        }
    }
}

@Composable
fun HomeTab(shell: ShellState, state: HomeTabState, onItem: (Movie) -> Unit, onContinue: (WatchEntry) -> Unit) {
    val scope = rememberCoroutineScope()
    val history = WatchHistory.entries   // observable: the row appears / updates / disappears by itself
    var menuFor by remember { mutableStateOf<WatchEntry?>(null) }
    menuFor?.let { e -> ContinueMenu(e, onDismiss = { menuFor = null }) }
    var posterMenuFor by remember { mutableStateOf<Movie?>(null) }
    posterMenuFor?.let { m -> PosterMenu(m, onDismiss = { posterMenuFor = null }) }
    var genresOpen by remember { mutableStateOf(false) }
    if (genresOpen) GenresDialog(onDismiss = { genresOpen = false })
    // personal and genre rows follow ratings / the last finished title / the chosen genres (after the catalog is up)
    val catalogReady = state.rows != null
    LaunchedEffect(catalogReady, Taste.ratings, Taste.lastFinished, Prefs.homeGenres) {
        if (!catalogReady) return@LaunchedEffect
        delay(400) // several quick changes (rating in a dialog, toggling genres): rebuild once
        val exclude = Taste.ratings.map { it.key }.toSet() +
            WatchHistory.entries.map { "${it.mediaType}:${it.tmdbId}" } +
            listOfNotNull(Taste.lastFinished?.let { TasteLogic.key(it) })
        state.syncPersonal(Taste.liked, Taste.disliked, Taste.lastFinished, HomeGenres.selected(Prefs.homeGenres), exclude)
    }
    // titles marked "Nie dla mnie" disappear from every row
    val hidden = remember(Taste.ratings) { Taste.disliked.map { TasteLogic.key(it) }.toSet() }
    // Dock -> content: when the hero is scrolled out of the lazy list its CTA is not composed (FocusRequester unattached).
    // Scroll back to the top so the entry element exists again, then focus it.
    DisposableEffect(state) {
        val fallback: suspend () -> Unit = {
            state.listState.scrollToItem(0)
            // the entry card is the first one of its row: a row scrolled sideways has it out of composition
            state.rowsToStart()
            withFrameNanos { }; withFrameNanos { }
            shell.entry.tryFocus()
        }
        shell.enterFallback = fallback
        onDispose { if (shell.enterFallback === fallback) shell.enterFallback = null }
    }
    // the remembered focus pointed at a "continue" card that is gone (movie finished): fall back to the hero
    LaunchedEffect(history) {
        val k = state.focus.key
        if (k != null && k.startsWith("c:") && history.none { "c:${it.mediaType}:${it.tmdbId}" == k }) state.focus.key = null
    }
    LaunchedEffect(MyList.items) {
        val k = state.focus.key
        if (k != null && k.startsWith("l:") && MyList.items.none { "l:${it.mediaType}:${it.id}" == k }) state.focus.key = null
    }
    LaunchedEffect(Unit) { if (state.rows == null && state.error == null) state.load() }

    val rows = state.rows
    // the "Polecane" banner is optional (Prefs.showHero); without it the first element on screen is the default focus
    val heroShown = state.hero?.takeIf { Prefs.showHero }
    val firstKey = when {
        heroShown != null -> "hero"
        history.isNotEmpty() -> history.first().let { "c:${it.mediaType}:${it.tmdbId}" }
        MyList.items.isNotEmpty() -> MyList.items.first().let { "l:${it.mediaType}:${it.id}" }
        else -> null // the first poster of the first row
    }
    when {
        state.error != null -> Column(Modifier.fillMaxSize().padding(start = ContentStart, top = 48.dp + ContentTop, end = 48.dp)) {
            Text("Nie udało się pobrać katalogu z TMDb", style = Typo.Headline)
            Spacer(Modifier.height(8.dp))
            Text(state.error!!.lines().take(4).joinToString("\n"), style = Typo.Caption, maxLines = 6)
            Spacer(Modifier.height(16.dp))
            TvButton(
                "Spróbuj ponownie", { scope.launch { state.load() } },
                Modifier.rememberFocus(shell, state.focus, "retry", default = true, requester = shell.entry),
                kind = ButtonKind.Primary,
            )
        }
        rows == null -> HomeSkeleton()
        else -> Column(Modifier.fillMaxSize()) {
        // no banner: a small strip on top shows the title under focus
        if (heroShown == null) HomePreview(state.preview ?: rows.firstOrNull()?.list?.items?.firstOrNull())
        // without the banner: the focused row always sits at the top under the strip (title + cards, nothing of the
        // row above). With the banner the old behaviour stays (it needs the top of the list for itself).
        RowsBringIntoView(if (navTop) TopNavDimens.homeRowCardTop else RowCardTop, enabled = heroShown == null) {
        LazyColumn(
            state = state.listState,
            overscrollEffect = null,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = if (heroShown != null) 0.dp else if (navTop) TopNavDimens.homeRowsTop else 6.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(if (navTop) TopNavDimens.homeRowSpacing else 14.dp),
        ) {
            heroShown?.let { hero ->
                item(key = "hero", contentType = "hero") {
                    HeroBanner(hero, shell, state.focus, onItem, onFocused = { scope.launch { state.listState.animateScrollToItem(0) } })
                }
            }
            if (history.isNotEmpty()) {
                item(key = "continue", contentType = "row") {
                    val firstCard = remember { FocusRequester() }
                    Column {
                        Text("Kontynuuj oglądanie", style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                        HomeRow(state.rowState("continue"), firstCard, TopNavDimens.homeContinueVisible, TopNavDimens.homeContinueGap) { w, tile ->
                            itemsIndexed(history, key = { _, it -> "${it.mediaType}:${it.tmdbId}" }, contentType = { _, _ -> "continue" }) { i, e ->
                                ContinueCard(
                                    e,
                                    onClick = { onContinue(e) },
                                    onLongClick = { menuFor = e },
                                    width = w ?: 280.dp,
                                    modifier = Modifier.then(tile(i)).atStart(e == history.first(), firstCard)
                                        .onFocusChanged { if (it.hasFocus) state.preview = e.toMovie() }.rememberFocus(
                                        shell, state.focus, "c:${e.mediaType}:${e.tmdbId}",
                                        default = firstKey == "c:${e.mediaType}:${e.tmdbId}",
                                        requester = if (firstKey == "c:${e.mediaType}:${e.tmdbId}") shell.entry else null,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            val myList = MyList.items
            if (myList.isNotEmpty()) {
                item(key = "mylist", contentType = "row") {
                    val firstCard = remember { FocusRequester() }
                    Column {
                        Text("Moja lista", style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                        HomeRow(state.rowState("mylist"), firstCard, TopNavDimens.homeRowVisible, TopNavDimens.homeRowGap) { w, tile ->
                            itemsIndexed(myList, key = { _, it -> "${it.mediaType}:${it.id}" }, contentType = { _, _ -> "poster" }) { i, item ->
                                PosterCard(
                                    item,
                                    onClick = { onItem(item) },
                                    onLongClick = { posterMenuFor = item },
                                    modifier = Modifier.then(tile(i)).atStart(item == myList.first(), firstCard)
                                        .onFocusChanged { if (it.hasFocus) state.preview = item }.rememberFocus(
                                        shell, state.focus, "l:${item.mediaType}:${item.id}",
                                        default = firstKey == "l:${item.mediaType}:${item.id}",
                                        requester = if (firstKey == "l:${item.mediaType}:${item.id}") shell.entry else null,
                                    ),
                                    width = w ?: homePosterWidth,
                                    typeBadge = true,
                                )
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
                // after "Załaduj więcej": the first newly loaded title takes the focus
                var jumpTo by remember(row.id) { mutableStateOf<String?>(null) }
                val firstCard = remember(row.id) { FocusRequester() }
                Column {
                    Text(row.title, style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                    HomeRow(state.rowState(row.id), firstCard, TopNavDimens.homeRowVisible, TopNavDimens.homeRowGap) { w, tile ->
                        itemsIndexed(rowItems, key = { _, it -> "${it.mediaType}:${it.id}" }, contentType = { _, _ -> "poster" }) { i, item ->
                            val itemKey = "${item.mediaType}:${item.id}"
                            val jump = remember { FocusRequester() }
                            if (jumpTo == itemKey) LaunchedEffect(itemKey) {
                                withFrameNanos { }
                                runCatching { jump.requestFocus() }
                                jumpTo = null
                            }
                            PosterCard(
                                item,
                                onClick = { onItem(item) },
                                onLongClick = { posterMenuFor = item },
                                modifier = Modifier.then(tile(i)).focusRequester(jump).atStart(item == rowItems.first(), firstCard)
                                    .onFocusChanged { if (it.hasFocus) state.preview = item }.rememberFocus(
                                    shell, state.focus, "p:${row.id}:${item.mediaType}:${item.id}",
                                    // no banner, nothing to continue and an empty list: the very first poster is the default element
                                    default = firstKey == null && row == allRows.first() && item == rowItems.first(),
                                    requester = if (firstKey == null && row == allRows.first() && item == rowItems.first()) shell.entry else null,
                                ),
                                width = w ?: homePosterWidth,
                                typeBadge = row.id == "trending" || row.id.startsWith("foryou") || row.id.startsWith("because"),
                            )
                        }
                        if (!row.list.endReached) {
                            item(key = "more", contentType = "more") {
                                LoadMoreTile(
                                    width = w ?: homePosterWidth,
                                    loading = row.list.loading,
                                    failed = row.list.error != null,
                                    onClick = {
                                        scope.launch {
                                            val before = row.list.items.mapTo(HashSet()) { "${it.mediaType}:${it.id}" }
                                            if (row.list.loadNext()) {
                                                jumpTo = row.list.items
                                                    .firstOrNull { "${it.mediaType}:${it.id}" !in before && TasteLogic.key(it) !in hidden }
                                                    ?.let { "${it.mediaType}:${it.id}" }
                                            }
                                        }
                                    },
                                    modifier = Modifier.then(tile(rowItems.size)).rememberFocus(shell, state.focus, "more:${row.id}"),
                                )
                            }
                        }
                    }
                }
            }
            item(key = "genres", contentType = "button") {
                Row(Modifier.padding(start = ContentStart, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvButton(
                        "Wybierz gatunki na ekranie głównym", { genresOpen = true },
                        Modifier.rememberFocus(shell, state.focus, "genres"), compact = true,
                    )
                    Spacer(Modifier.width(12.dp))
                    TvButton(
                        if (Prefs.showHero) "Baner „Polecane”: włączony" else "Baner „Polecane”: wyłączony",
                        { Prefs.toggleHero() },
                        Modifier.rememberFocus(shell, state.focus, "hero-toggle"), compact = true,
                    )
                    Spacer(Modifier.width(12.dp))
                    TvButton(
                        if (Prefs.motion) "Ruch tła: włączony" else "Ruch tła: wyłączony",
                        { Prefs.toggleMotion() },
                        Modifier.rememberFocus(shell, state.focus, "motion-toggle"), compact = true,
                    )
                    Spacer(Modifier.width(12.dp))
                    TvButton(
                        if (Prefs.startupSound) "Dźwięk na starcie: włączony" else "Dźwięk na starcie: wyłączony",
                        { Prefs.toggleStartupSound() },
                        Modifier.rememberFocus(shell, state.focus, "sound-toggle"), compact = true,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text("Przytrzymaj OK na plakacie, aby go ocenić", style = Typo.Caption.copy(color = Ink.TextTertiary))
                }
            }
        }
        }
        }
    }
}

/**
 * Moving up / down into a row lands on its first title and the row is back at its start (not on the title below /
 * above the one that had focus). Sideways moves, "Załaduj więcej" and coming back from a title are not affected
 * (they focus a card directly).
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.enterAtStart(row: LazyListState, first: FocusRequester): Modifier {
    val scope = rememberCoroutineScope()
    return this.focusProperties {
        enter = { direction ->
            if (direction == FocusDirection.Enter) {
                // a card asked for the focus itself (coming back from a title, "Załaduj więcej"): this enter rule runs
                // for it too, and must not send it to the first card or scroll the row away from it
                FocusRequester.Default
            } else if (row.firstVisibleItemIndex == 0) {
                first
            } else {
                // the first card is scrolled away (not composed): bring the row back, then focus it
                scope.launch {
                    row.animateScrollToItem(0) // glides back to the start (no jump)
                    first.tryFocus()
                }
                FocusRequester.Cancel
            }
        }
    }.focusGroup()
}

/** Marks the first card of a row (see [enterAtStart]). */
private fun Modifier.atStart(isFirst: Boolean, first: FocusRequester): Modifier =
    if (isFirst) this.focusRequester(first) else this

/**
 * One horizontal Home row. Side dock: the framework brings the focused tile in (its left edge lies under the dock).
 * Top island: exactly [topVisible] whole tiles between the safe margins, moved a whole tile at a time
 * ([WindowedTileRow], "first out, new in"); [content] then gets the tile width (null = the tile's own width).
 */
@Composable
private fun HomeRow(
    listState: LazyListState,
    firstCard: FocusRequester,
    topVisible: Int,
    topGap: androidx.compose.ui.unit.Dp,
    content: androidx.compose.foundation.lazy.LazyListScope.(width: androidx.compose.ui.unit.Dp?, tile: @Composable (Int) -> Modifier) -> Unit,
) {
    if (navTop) {
        com.tvplayer.poc.ui.WindowedTileRow(
            listState, topVisible, topGap, start = ContentStart, end = ContentStart, padV = rowPadV,
            modifier = Modifier.enterAtStart(listState, firstCard),
        ) { w, tile -> content(w, tile) }
    } else {
        RowBringIntoView(ContentStart) {
            LazyRow(
                modifier = Modifier.enterAtStart(listState, firstCard),
                state = listState,
                overscrollEffect = null,
                contentPadding = PaddingValues(start = ContentStart, end = 48.dp, top = rowPadV, bottom = rowPadV),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) { content(null) { Modifier } }
        }
    }
}

/** Long OK / Menu on a "Kontynuuj oglądanie" card. */
@Composable
internal fun ContinueMenu(e: WatchEntry, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    TvDialog(onDismiss = onDismiss, width = 520.dp) {
        Text(e.title, style = Typo.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (e.isTv && e.season != null && e.episode != null) {
            Text("Sezon ${e.season}, odcinek ${e.episode}", style = Typo.BodySecondary)
        }
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ThumbButtons(e.toMovie(), Modifier.fillMaxWidth(), onChanged = onDismiss)
            if (!e.upNext && !e.finished) {
                TvButton(
                    if (e.isTv) "Oznacz odcinek jako obejrzany" else "Oznacz jako obejrzany",
                    { WatchHistory.markWatched(e); onDismiss() },
                    Modifier.fillMaxWidth().focusRequester(focus),
                    kind = ButtonKind.Primary,
                )
            }
            TvButton(
                "Usuń z listy",
                { WatchHistory.remove(e.tmdbId, e.mediaType); onDismiss() },
                Modifier.fillMaxWidth().let { if (e.upNext || e.finished) it.focusRequester(focus) else it },
                kind = if (e.upNext || e.finished) ButtonKind.Primary else ButtonKind.Secondary,
            )
            TvButton("Anuluj", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun HeroBanner(item: Movie, shell: ShellState, mem: FocusMemory, onItem: (Movie) -> Unit, onFocused: () -> Unit) {
    // top island: the texts start below the island (the picture runs under it), smaller logo, 2 lines (TopNavDimens)
    val top = navTop
    val T = TopNavDimens
    Box(Modifier.fillMaxWidth().height(if (top) T.heroHeight else 300.dp)) {
        AsyncImage(
            model = item.backdropUrl ?: item.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // Cinematic multi-stage scrim, all melting into #08090D (no muddy grey):
        // 1) from the left - light over the island (the image shows through the glass), dense behind the text
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to HeroInk.copy(alpha = 0.40f),
                    0.20f to HeroInk.copy(alpha = 0.78f),
                    0.42f to HeroInk.copy(alpha = 0.62f),
                    0.70f to HeroInk.copy(alpha = 0.18f),
                    1f to Color.Transparent,
                ),
            ),
        )
        // 2) from the bottom - the picture dissolves into the page background
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0.30f to Color.Transparent,
                    0.62f to HeroInk.copy(alpha = 0.55f),
                    0.86f to HeroInk.copy(alpha = 0.92f),
                    1f to HeroInk,
                ),
            ),
        )
        // 3) a whisper from the top so the first text row and the island sit on a calm area
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to HeroInk.copy(alpha = 0.40f), 0.22f to Color.Transparent)))
        Column(
            (if (top) Modifier.align(Alignment.TopStart).padding(start = ContentStart, top = T.textTop)
            else Modifier.align(Alignment.CenterStart).padding(start = ContentStart)).width(430.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("POLECANE", style = Typo.Overline)
                UpcomingBadge(item, Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(if (top) T.stripGap else 8.dp))
            TitleLogo(item, Typo.Title.copy(fontSize = 34.sp), maxWidth = 400.dp, maxHeight = if (top) T.heroLogoHeight else 96.dp)
            Spacer(Modifier.height(if (top) T.stripGap else 8.dp))
            MetaLine(item.year, item.rating, if (item.isTv) "Serial" else "Film")
            Spacer(Modifier.height(if (top) T.stripGap else 10.dp))
            Text(item.overview, style = Typo.BodySecondary.copy(fontSize = 14.sp, lineHeight = 20.sp), maxLines = if (top) T.stripOverviewLines else 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(if (top) 12.dp else 16.dp))
            LiquidButton(
                "Oglądaj", { onItem(item) },
                Modifier
                    .rememberFocus(shell, mem, "hero", default = true, requester = shell.entry)
                    .onFocusChanged { if (it.isFocused || it.hasFocus) onFocused() }, // keep the whole banner visible
            )
        }
    }
}

/**
 * The strip on top of Home when the big banner is off: logo (or title), year, rating and two lines of the overview of
 * the title under focus, over a faint still of it. Follows focus with a short delay and a crossfade, so running along
 * a row does not flicker.
 */
@Composable
internal fun HomePreview(
    target: Movie?,
    height: androidx.compose.ui.unit.Dp = PreviewHeight,
    /** Small caption above the logo (e.g. "FILMY" on the Movies tab). */
    label: String? = null,
) {
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        if (shown == null) shown = target else { delay(PREVIEW_DELAY_MS); shown = target }
    }
    // top island: the texts start below the island (the still runs under it), smaller logo, 2 lines (TopNavDimens)
    val top = navTop
    val T = TopNavDimens
    Box(Modifier.fillMaxWidth().height(if (!top) height else if (label != null) T.stripHeightLabelled else T.stripHeight)) {
        androidx.compose.animation.Crossfade(shown, animationSpec = androidx.compose.animation.core.tween(260), label = "preview") { m ->
            if (m == null) return@Crossfade
            Box(Modifier.fillMaxSize()) {
                // the whole 16:9 still at the full height of the strip (nothing cut off), on the right
                Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().aspectRatio(16f / 9f)) {
                    AsyncImage(
                        model = m.backdropUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // its left and bottom edges melt into the page
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.Base, 0.35f to Ink.Base.copy(alpha = 0.35f), 0.6f to Color.Transparent)))
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Ink.Base)))
                }
                // centred in the strip, pushed down a little: the label stays clear of the TV's safe area (27 dp)
                Column(
                    (if (top) Modifier.align(Alignment.TopStart).padding(start = ContentStart, top = T.textTop)
                    else Modifier.align(Alignment.CenterStart).padding(start = ContentStart, top = 12.dp)).width(560.dp),
                ) {
                    val gap = if (top) T.stripGap else 6.dp
                    if (label != null) {
                        Text(label, style = Typo.Overline.copy(color = Ink.Accent))
                        Spacer(Modifier.height(if (top) T.stripGap else 8.dp))
                    }
                    TitleLogo(m, Typo.Title.copy(fontSize = 32.sp), maxLines = 1, maxWidth = 400.dp, maxHeight = if (top) T.stripLogoHeight else 80.dp)
                    Spacer(Modifier.height(gap))
                    MetaLine(m.year, m.rating, if (m.isTv) "Serial" else "Film")
                    if (m.overview.isNotBlank()) {
                        Spacer(Modifier.height(gap))
                        Text(
                            m.overview, style = Typo.BodySecondary.copy(fontSize = 14.sp, lineHeight = 20.sp),
                            maxLines = if (top) T.stripOverviewLines else if (height < 220.dp) 2 else 3, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

// 540 dp of TV height has to hold the strip, the row title and a whole poster with both caption lines
private val PreviewHeight = 224.dp
private val HomePosterWidth = 128.dp
private val homePosterWidth: androidx.compose.ui.unit.Dp get() = if (navTop) TopNavDimens.homePosterWidth else HomePosterWidth
/** Above and below the cards of a Home row. */
private val rowPadV: androidx.compose.ui.unit.Dp get() = if (navTop) TopNavDimens.homeRowPadV else 12.dp
/** Where the focused card sits below the top of the rows: its row title and a gap above it. */
private val RowCardTop = 52.dp
/** Running along a row: the strip follows only where you stop (no work for every poster passed). */
private const val PREVIEW_DELAY_MS = 260L

/** Work that can wait until the first Home content is on screen (update check, launcher "Play Next" sync). */
object StartupGate {
    val homeReady = kotlinx.coroutines.CompletableDeferred<Unit>()
}

/** While the catalog loads: the shape of the home screen (preview strip, two rows of posters) gently pulsing. */
@Composable
private fun HomeSkeleton() {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(if (navTop) TopNavDimens.stripHeight else PreviewHeight)) {
            Column(Modifier.align(Alignment.CenterStart).padding(start = ContentStart, top = ContentTop / 2)) {
                SkeletonBox(Modifier.width(320.dp).height(56.dp), radius = 12.dp)
                Spacer(Modifier.height(14.dp))
                SkeletonBox(Modifier.width(180.dp).height(14.dp), radius = 6.dp)
                Spacer(Modifier.height(12.dp))
                SkeletonBox(Modifier.width(520.dp).height(12.dp), radius = 6.dp)
                Spacer(Modifier.height(8.dp))
                SkeletonBox(Modifier.width(460.dp).height(12.dp), radius = 6.dp)
            }
        }
        repeat(2) {
            Column(Modifier.padding(start = ContentStart, top = 6.dp, bottom = 18.dp)) {
                SkeletonBox(Modifier.width(200.dp).height(20.dp), radius = 6.dp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    repeat(9) { SkeletonBox(Modifier.width(homePosterWidth).height(homePosterWidth * 1.5f)) }
                }
            }
        }
    }
}
