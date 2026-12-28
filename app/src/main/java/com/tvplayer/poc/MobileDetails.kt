package com.tvplayer.poc

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.GlassButton
import com.tvplayer.poc.ui.GlassTag
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.LiquidButton
import com.tvplayer.poc.ui.MetaLine
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.TileImage
import com.tvplayer.poc.ui.Typo
import com.tvplayer.poc.ui.UiIcon
import com.tvplayer.poc.ui.pop
import kotlinx.coroutines.CancellationException

private val Edge = 16.dp

/**
 * The details page on a phone / tablet: one vertical page (the still on top, the logo, scores, "Odtwórz", the
 * other actions, the overview; for series the seasons and a list of episodes; then the cast and similar titles).
 * Loads the same data as the TV page ([DetailsScreen]).
 */
@Composable
fun MobileDetailsScreen(
    movie: Movie,
    onPlay: (Movie, Int?, Int?) -> Unit,
    onBack: () -> Unit,
    onItem: (Movie) -> Unit,
    onPerson: (CastMember) -> Unit,
    memory: DetailsMemory = DetailsMemory(),
) {
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { PythonRuntime.prewarm() }
    var full by remember { mutableStateOf(movie) }
    var extras by remember { mutableStateOf<Tmdb.Extras?>(null) }
    LaunchedEffect(movie.id) {
        val both = try { Tmdb.detailsAndExtras(movie) } catch (e: CancellationException) { throw e } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "MobileDetails: combined TMDb request failed for tmdb_id=${movie.id}, trying separately", t); null
        }
        val details = both?.first ?: runCatching { Tmdb.details(movie) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (details != null) full = details
        extras = both?.second ?: runCatching { Tmdb.extras(movie) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
    }

    // series: the season and episode the user is at ("Kontynuuj oglądanie"), otherwise S1E1
    val resume = remember(movie.id) { WatchHistory.entries.firstOrNull { it.isTv && it.tmdbId == movie.id } }
    var season by remember { mutableIntStateOf(resume?.season ?: 1) }
    var episode by remember { mutableIntStateOf(resume?.episode ?: 1) }
    LaunchedEffect(full.seasons) {
        // back from the player: the season / episode that played (or the next one when it was watched to the end)
        if (memory.played != null && full.seasons.isNotEmpty()) {
            val latest = WatchHistory.entries.firstOrNull { it.isTv && it.tmdbId == movie.id }
            returnTarget(memory, latest, { s, e -> WatchHistory.episodes[WatchHistory.episodeKey(movie.id, s, e)] }, full.seasons)?.let { (s, e) -> season = s; episode = e }
        }
        if (full.seasons.isNotEmpty() && full.seasons.none { it.number == season }) { season = full.seasons.first().number; episode = 1 }
    }
    var episodes by remember { mutableStateOf<List<Episode>?>(null) }
    var epError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(movie.id, season) {
        if (!movie.isTv) return@LaunchedEffect
        episodes = null; epError = null
        try {
            episodes = Tmdb.episodes(movie.id, season)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            epError = t.message ?: t.toString()
        }
    }

    val context = LocalContext.current
    var rateOpen by remember { mutableStateOf(false) }
    if (rateOpen) RateDialog(movie, onDismiss = { rateOpen = false })

    LazyColumn(Modifier.fillMaxSize().background(Ink.Base), contentPadding = PaddingValues(bottom = 32.dp)) {
        item(key = "header", contentType = "header") {
            // 16:9 on a phone; on a tablet no taller than 360 dp (the info must not start halfway down the screen)
            val screenW = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
            Box(Modifier.fillMaxWidth().height(minOf(screenW * 9 / 16, 360).dp)) {
                AsyncImage(
                    model = movie.backdropUrl ?: movie.posterUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.3f to Color.Transparent, 0.7f to Color.Transparent, 1f to Ink.Base),
                    ),
                )
                BackArrowButton(onBack, Modifier.padding(12.dp))
            }
        }
        item(key = "info", contentType = "info") {
            Column(Modifier.fillMaxWidth().padding(horizontal = Edge)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (movie.isTv) "SERIAL" else "FILM", style = Typo.Overline)
                    UpcomingBadge(full, Modifier.padding(start = 10.dp))
                }
                Spacer(Modifier.height(8.dp))
                TitleLogo(movie, Typo.Title.copy(fontSize = 28.sp), maxWidth = 300.dp, maxHeight = 90.dp)
                if (full.originalTitle.isNotBlank() && full.originalTitle != movie.title) {
                    Spacer(Modifier.height(4.dp))
                    Text(full.originalTitle, style = Typo.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                MetaLine(
                    movie.year, movie.rating, if (movie.isTv) "Serial" else "Film",
                    extra = if (movie.isTv && full.seasons.isNotEmpty()) Release.seasonsLabel(full.seasons.size) else null,
                    genres = full.genres, date = Release.fullDate(full.premiere), maxLines = 2,
                )
                Spacer(Modifier.height(8.dp))
                ExternalRatingsText(full.imdbId)
                StreamingRow(full.streaming, Modifier.padding(top = 10.dp), attributionBelow = true)
                Spacer(Modifier.height(16.dp))
                LiquidButton(
                    if (movie.isTv) "Odtwórz  S%d · O%d".format(season, episode) else "Odtwórz",
                    { if (movie.isTv) onPlay(full, season, episode) else onPlay(full, null, null) },
                )
                Spacer(Modifier.height(12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    extras?.trailerKey?.let { key ->
                        GlassButton("Zwiastun", { openTrailer(context, key) })
                        Spacer(Modifier.width(10.dp))
                    }
                    var listPop by remember { mutableIntStateOf(0) }
                    val onList = MyList.contains(movie)
                    GlassButton(
                        if (onList) "Na mojej liście" else "Moja lista",
                        { if (!onList) listPop++; MyList.toggle(movie) },
                        Modifier.pop(listPop),
                        icon = if (onList) UiIcon.Check else UiIcon.Plus,
                        active = onList,
                    )
                    Spacer(Modifier.width(10.dp))
                    RateButton(movie) { rateOpen = true }
                }
                Spacer(Modifier.height(16.dp))
                Text(movie.overview.ifBlank { "Brak opisu w języku polskim." }, style = Typo.BodySecondary.copy(fontSize = 15.sp, lineHeight = 22.sp))
            }
        }
        if (movie.isTv) {
            item(key = "seasons", contentType = "seasons") {
                Column(Modifier.padding(top = 20.dp)) {
                    Text("SEZON", style = Typo.Overline, modifier = Modifier.padding(horizontal = Edge))
                    val numbers = full.seasons.map { it.number }.ifEmpty { listOf(1) }
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = Edge, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(numbers, key = { it }) { n ->
                            CategoryChip("Sezon $n", selected = n == season, onClick = { if (n != season) { season = n; episode = 1 } })
                        }
                    }
                    Text("ODCINKI", style = Typo.Overline, modifier = Modifier.padding(horizontal = Edge))
                }
            }
            val eps = episodes
            when {
                epError != null -> item(key = "ep-error") {
                    Text(
                        "Nie udało się pobrać odcinków: ${epError!!.take(100)}", style = Typo.Caption, color = Ink.Danger,
                        modifier = Modifier.padding(horizontal = Edge, vertical = 8.dp),
                    )
                }
                eps == null -> items(3, key = { "ep-skeleton-$it" }) {
                    SkeletonBox(Modifier.padding(horizontal = Edge, vertical = 6.dp).fillMaxWidth().height(80.dp))
                }
                eps.isEmpty() -> item(key = "ep-empty") {
                    Text("Brak odcinków w tym sezonie.", style = Typo.BodySecondary, modifier = Modifier.padding(horizontal = Edge, vertical = 8.dp))
                }
                else -> items(eps, key = { "ep:$season:${it.number}" }, contentType = { "episode" }) { e ->
                    EpisodeRow(
                        e, selected = e.number == episode, seriesOngoing = Release.seriesOngoing(full.status),
                        progress = WatchHistory.episodes[WatchHistory.episodeKey(movie.id, season, e.number)],
                        onClick = { episode = e.number; onPlay(full, season, e.number) },
                    )
                }
            }
        }
        extras?.let { x ->
            if (x.cast.isNotEmpty()) {
                item(key = "cast", contentType = "cast") {
                    Column(Modifier.padding(top = 22.dp)) {
                        Text("OBSADA", style = Typo.Overline, modifier = Modifier.padding(horizontal = Edge))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = Edge, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(x.cast, key = { it.id }) { p -> PersonCard(p, 84.dp, onClick = { onPerson(p) }) }
                        }
                    }
                }
            }
            if (x.similar.isNotEmpty()) {
                item(key = "similar", contentType = "similar") {
                    Column(Modifier.padding(top = 14.dp)) {
                        Text("PODOBNE", style = Typo.Overline, modifier = Modifier.padding(horizontal = Edge))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = Edge, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(x.similar, key = { "${it.mediaType}:${it.id}" }) { m ->
                                PosterCard(m, onClick = { onItem(m) }, width = MobilePosterWidth, typeBadge = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One episode in the phone list: the still (number, watched / progress / "Wkrótce"), name, length, overview. */
@Composable
private fun EpisodeRow(e: Episode, selected: Boolean, seriesOngoing: Boolean, progress: Float?, onClick: () -> Unit) {
    val upcoming = Release.episodeUpcoming(e.airDate, seriesOngoing)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Edge, vertical = 8.dp).alpha(if (upcoming) 0.55f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(Ink.SurfaceHigh)) {
            if (e.stillUrl != null) TileImage(e.stillUrl, e.name, 140.dp, 79.dp, Modifier.fillMaxSize())
            GlassTag("O${e.number}", Modifier.align(Alignment.TopStart).padding(5.dp), accent = if (selected) Ink.AccentSoft else null)
            if (!upcoming && progress != null && progress > 0.01f && progress < WatchHistory.FINISHED_FRACTION) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.22f))) {
                    Box(Modifier.fillMaxWidth(progress).height(3.dp).background(Ink.Accent))
                }
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                e.name.ifBlank { "Odcinek ${e.number}" },
                style = Typo.Label.copy(fontSize = 14.sp, color = if (selected) Ink.AccentSoft else Ink.TextPrimary),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            val meta = when {
                upcoming -> if (e.airDate.isBlank()) "Data premiery nieznana" else "Premiera: ${Release.format(e.airDate)}"
                progress != null && progress >= WatchHistory.FINISHED_FRACTION -> "✓ obejrzany"
                else -> listOfNotNull(e.runtime?.takeIf { it > 0 }?.let { "$it min" }, e.airDate.takeIf { it.isNotBlank() }?.let { Release.format(it) })
                    .joinToString(" · ")
            }
            if (meta.isNotBlank()) {
                Text(
                    meta, maxLines = 1,
                    style = Typo.Caption.copy(
                        fontSize = 12.sp,
                        color = when {
                            upcoming -> UpcomingBlue
                            progress != null && progress >= WatchHistory.FINISHED_FRACTION -> Ink.Success
                            else -> Ink.TextSecondary
                        },
                    ),
                )
            }
            if (e.overview.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(e.overview, style = Typo.Caption.copy(fontSize = 12.sp, lineHeight = 16.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
