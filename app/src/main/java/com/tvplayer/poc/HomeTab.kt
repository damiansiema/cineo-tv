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
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

data class HomeRow(val id: String, val title: String, val items: List<Movie>)

@Stable
class HomeTabState {
    var hero by mutableStateOf<Movie?>(null)
    var rows by mutableStateOf<List<HomeRow>?>(null)
    var error by mutableStateOf<String?>(null)
    val listState = LazyListState()
    private val rowStates = HashMap<String, LazyListState>()
    fun rowState(id: String): LazyListState = rowStates.getOrPut(id) { LazyListState() }
    val focus = FocusMemory()

    suspend fun load() {
        error = null
        try {
            coroutineScope {
                val trending = async { Tmdb.list("trending/all/week?language=pl-PL", pages = 1) }
                val movies = async { Tmdb.list("movie/popular?language=pl-PL", pages = 1) }
                val tv = async { Tmdb.list("tv/popular?language=pl-PL", pages = 1) }
                val top = async { Tmdb.list("movie/top_rated?language=pl-PL", pages = 1) }
                val t = trending.await()
                hero = t.firstOrNull { it.backdropPath != null && it.overview.isNotBlank() } ?: t.firstOrNull()
                rows = listOf(
                    HomeRow("trending", "Na czasie", t),
                    HomeRow("movies", "Popularne filmy", movies.await()),
                    HomeRow("tv", "Popularne seriale", tv.await()),
                    HomeRow("top", "Najlepiej oceniane", top.await()),
                )
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e // left the tab while loading: stay silent, the next visit loads again
        } catch (t: Throwable) {
            error = t.stackTraceToString()
        }
    }
}

@Composable
fun HomeTab(shell: ShellState, state: HomeTabState, onItem: (Movie) -> Unit, onContinue: (WatchEntry) -> Unit) {
    val scope = rememberCoroutineScope()
    val history = WatchHistory.entries   // observable: the row appears / updates / disappears by itself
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
                                    modifier = Modifier.rememberFocus(shell, state.focus, "c:${e.mediaType}:${e.tmdbId}"),
                                )
                            }
                        } }
                    }
                }
            }
            items(rows, key = { it.id }, contentType = { "row" }) { row ->
                Column {
                    Text(row.title, style = Typo.Headline, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
                    RowBringIntoView(ContentStart) { LazyRow(
                        state = state.rowState(row.id),
                        overscrollEffect = null,
                        contentPadding = PaddingValues(start = ContentStart, end = 48.dp, top = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(row.items, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { item ->
                            PosterCard(
                                item,
                                onClick = { onItem(item) },
                                modifier = Modifier.rememberFocus(
                                    shell, state.focus, "p:${row.id}:${item.mediaType}:${item.id}",
                                    // no hero (e.g. no backdrops): the very first poster is the default element
                                    default = state.hero == null && row.id == "trending" && item == row.items.first(),
                                    requester = if (state.hero == null && row.id == "trending" && item == row.items.first()) shell.entry else null,
                                ),
                                width = 140.dp,
                                typeBadge = row.id == "trending",
                            )
                        }
                    } }
                }
            }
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
            Text("POLECANE", style = Typo.Overline)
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
