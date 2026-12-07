package com.tvplayer.poc

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import com.tvplayer.poc.ui.TvDialog
import androidx.compose.ui.focus.focusRequester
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
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.Spinner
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

private const val HOME_ROW_PAGES = 10 // 200 titles per row

@Stable
class HomeTabState {
    var hero by mutableStateOf<Movie?>(null)
    var rows by mutableStateOf<List<HomeRow>?>(null)
    var error by mutableStateOf<String?>(null)
    val listState = LazyListState()
    private val rowStates = HashMap<String, LazyListState>()
    fun rowState(id: String): LazyListState = rowStates.getOrPut(id) { LazyListState() }
    val focus = FocusMemory()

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

    /** First page of every row (small JSON requests); the posters load only for tiles that are on screen. */
    suspend fun load() {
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
            withFrameNanos { }; withFrameNanos { }
            shell.entry.tryFocus()
        }
        shell.enterFallback = fallback
        onDispose { if (shell.enterFallback === fallback) shell.enterFallback = null }
    }
    // the remembered focus pointed at a "continue" card that is gone (movie finished): fall back to the hero
    LaunchedEffect(history) {
        val k = state.focus.key
        if (k != null && k.startsWith("c:") && history.none { "c:${it.mediaType}:${it.tmdbId}" == k }) state.focus.key = "hero"
    }
    LaunchedEffect(MyList.items) {
        val k = state.focus.key
        if (k != null && k.startsWith("l:") && MyList.items.none { "l:${it.mediaType}:${it.id}" == k }) state.focus.key = "hero"
    }
    LaunchedEffect(Unit) { if (state.rows == null && state.error == null) state.load() }

    val rows = state.rows
    when {
        state.error != null -> Column(Modifier.fillMaxSize().padding(start = ContentStart, top = 48.dp, end = 48.dp)) {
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
        rows == null -> Column(Modifier.fillMaxSize()) {
            SkeletonBox(Modifier.fillMaxWidth().height(300.dp), radius = 0.dp)
            Box(Modifier.padding(start = ContentStart, top = 24.dp)) { PulseText("Ładowanie katalogu…") }
        }
        else -> LazyColumn(
            state = state.listState,
            overscrollEffect = null,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            state.hero?.let { hero ->
                item(key = "hero", contentType = "hero") {
                    HeroBanner(hero, shell, state.focus, onItem, onFocused = { scope.launch { state.listState.animateScrollToItem(0) } })
                }
            }
            if (history.isNotEmpty()) {
                item(key = "continue", contentType = "row") {
                    Column {
                        Text("Kontynuuj oglądanie", style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                        RowBringIntoView(ContentStart) { LazyRow(
                            state = state.rowState("continue"),
                            overscrollEffect = null,
                            contentPadding = PaddingValues(start = ContentStart, end = 48.dp, top = 12.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(history, key = { "${it.mediaType}:${it.tmdbId}" }, contentType = { "continue" }) { e ->
                                ContinueCard(
                                    e,
                                    onClick = { onContinue(e) },
                                    onLongClick = { menuFor = e },
                                    modifier = Modifier.rememberFocus(shell, state.focus, "c:${e.mediaType}:${e.tmdbId}"),
                                )
                            }
                        } }
                    }
                }
            }
            val myList = MyList.items
            if (myList.isNotEmpty()) {
                item(key = "mylist", contentType = "row") {
                    Column {
                        Text("Moja lista", style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                        RowBringIntoView(ContentStart) { LazyRow(
                            state = state.rowState("mylist"),
                            overscrollEffect = null,
                            contentPadding = PaddingValues(start = ContentStart, end = 48.dp, top = 12.dp, bottom = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            items(myList, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { item ->
                                PosterCard(
                                    item,
                                    onClick = { onItem(item) },
                                    onLongClick = { posterMenuFor = item },
                                    modifier = Modifier.rememberFocus(shell, state.focus, "l:${item.mediaType}:${item.id}"),
                                    width = 140.dp,
                                    typeBadge = true,
                                )
                            }
                        } }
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
                LoadMoreEffect(state.rowState(row.id), row.list)
                Column {
                    Text(row.title, style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                    RowBringIntoView(ContentStart) { LazyRow(
                        state = state.rowState(row.id),
                        overscrollEffect = null,
                        contentPadding = PaddingValues(start = ContentStart, end = 48.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(rowItems, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { item ->
                            PosterCard(
                                item,
                                onClick = { onItem(item) },
                                onLongClick = { posterMenuFor = item },
                                modifier = Modifier.rememberFocus(
                                    shell, state.focus, "p:${row.id}:${item.mediaType}:${item.id}",
                                    // no hero (e.g. no backdrops): the very first poster is the default element
                                    default = state.hero == null && row.id == "trending" && item == rowItems.first(),
                                    requester = if (state.hero == null && row.id == "trending" && item == rowItems.first()) shell.entry else null,
                                ),
                                width = 140.dp,
                                typeBadge = row.id == "trending" || row.id.startsWith("foryou") || row.id.startsWith("because"),
                            )
                        }
                        if (row.list.loading) {
                            item(key = "more", contentType = "more") {
                                Box(Modifier.width(140.dp).height(210.dp), Alignment.Center) { Spinner(size = 22.dp, color = Ink.TextSecondary) }
                            }
                        }
                    } }
                }
            }
            item(key = "genres", contentType = "button") {
                Row(Modifier.padding(start = ContentStart, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TvButton(
                        "Wybierz gatunki na ekranie głównym", { genresOpen = true },
                        Modifier.rememberFocus(shell, state.focus, "genres"), compact = true,
                    )
                    Spacer(Modifier.width(16.dp))
                    Text("Przytrzymaj OK na plakacie, aby go ocenić", style = Typo.Caption.copy(color = Ink.TextTertiary))
                }
            }
        }
    }
}

/** Long OK / Menu on a "Kontynuuj oglądanie" card. */
@Composable
private fun ContinueMenu(e: WatchEntry, onDismiss: () -> Unit) {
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
    Box(Modifier.fillMaxWidth().height(300.dp)) {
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
            Modifier.align(Alignment.CenterStart).padding(start = ContentStart).width(430.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("POLECANE", style = Typo.Overline)
                UpcomingBadge(item, Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(item.title, style = Typo.Title.copy(fontSize = 34.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))
            MetaLine(item.year, item.rating, if (item.isTv) "Serial" else "Film")
            Spacer(Modifier.height(10.dp))
            Text(item.overview, style = Typo.BodySecondary.copy(fontSize = 14.sp, lineHeight = 20.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            LiquidButton(
                "Oglądaj", { onItem(item) },
                Modifier
                    .rememberFocus(shell, mem, "hero", default = true, requester = shell.entry)
                    .onFocusChanged { if (it.isFocused || it.hasFocus) onFocused() }, // keep the whole banner visible
            )
        }
    }
}

/** Work that can wait until the first Home content is on screen (update check, launcher "Play Next" sync). */
object StartupGate {
    val homeReady = kotlinx.coroutines.CompletableDeferred<Unit>()
}
