package com.tvplayer.poc

import android.util.Log
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import com.tvplayer.poc.ui.GlassButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.tvplayer.poc.ui.TileImage
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.glassEdgeBrush
import com.tvplayer.poc.ui.MetaLine
import com.tvplayer.poc.ui.LiquidButton
import com.tvplayer.poc.ui.GlassTag
import com.tvplayer.poc.ui.Pill
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvCard
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * [onPlay] gets season/episode for series (both null for movies). Below the main info (scroll down): cast
 * ([onPerson]) and similar titles ([onItem]).
 */
@Composable
fun DetailsScreen(
    movie: Movie,
    onPlay: (Movie, Int?, Int?) -> Unit,
    onBack: () -> Unit,
    onItem: (Movie) -> Unit = {},
    onPerson: (CastMember) -> Unit = {},
) {
    BackHandler(onBack = onBack)
    var full by remember { mutableStateOf(movie) }
    LaunchedEffect(movie.id) {
        runCatching { Tmdb.details(movie) }
            .onSuccess {
                full = it
                Log.d(PythonBridge.TAG, "DetailsScreen: tmdb_id=${it.id} type=${it.mediaType} imdb_id='${it.imdbId}' original_title='${it.originalTitle}' seasons=${it.seasons.size}")
                if (it.imdbId.isBlank()) Log.w(PythonBridge.TAG, "DetailsScreen: TMDb returned EMPTY imdb_id for tmdb_id=${it.id}")
            }
            .onFailure { Log.w(PythonBridge.TAG, "DetailsScreen: TMDb details failed for tmdb_id=${movie.id}", it) }
    }
    var extras by remember { mutableStateOf<Tmdb.Extras?>(null) }
    LaunchedEffect(movie.id) {
        runCatching { Tmdb.extras(movie) }
            .onSuccess { extras = it }
            .onFailure { if (it is CancellationException) throw it else Log.w(PythonBridge.TAG, "DetailsScreen: extras failed", it) }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val actions: @Composable () -> Unit = { DetailActions(movie, extras?.trailerKey) }

    Box(Modifier.fillMaxSize().background(Ink.Base)) {
        AsyncImage(
            model = movie.backdropUrl ?: movie.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // legibility scrims: left for text, bottom for depth
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.Base, 0.45f to Ink.Base.copy(alpha = 0.92f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Ink.Base.copy(alpha = 0.96f))))

        // one screen of main info; cast and similar titles below it (focus moving down scrolls them in)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screen = maxHeight
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(screen)) {
                    if (movie.isTv) SeriesDetails(movie, full, focus, onPlay, actions) else MovieDetails(movie, full, focus, onPlay, actions)
                }
                extras?.let { DetailExtras(it, onItem, onPerson) }
            }
        }
    }
}

/** "Zwiastun" (when TMDb has one) and "Moja lista" next to the play button. */
@Composable
private fun DetailActions(movie: Movie, trailerKey: String?) {
    val context = LocalContext.current
    if (trailerKey != null) {
        Spacer(Modifier.width(12.dp))
        GlassButton("Zwiastun", { openTrailer(context, trailerKey) })
    }
    Spacer(Modifier.width(12.dp))
    GlassButton(if (MyList.contains(movie)) "✓  Na mojej liście" else "+  Moja lista", { MyList.toggle(movie) })
}

/** Opens the trailer in the YouTube app (or any app / browser that handles the link). */
private fun openTrailer(context: Context, key: String) {
    val app = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$key")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$key")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(app)
    } catch (e: ActivityNotFoundException) {
        try {
            context.startActivity(web)
        } catch (e2: ActivityNotFoundException) {
            Toast.makeText(context, "Zainstaluj YouTube, aby obejrzeć zwiastun", Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun DetailExtras(extras: Tmdb.Extras, onItem: (Movie) -> Unit, onPerson: (CastMember) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Ink.Base).padding(bottom = 48.dp)) {
        if (extras.cast.isNotEmpty()) {
            Text("OBSADA", style = Typo.Overline, modifier = Modifier.padding(start = 56.dp, top = 8.dp))
            LazyRow(
                overscrollEffect = null,
                contentPadding = PaddingValues(start = 52.dp, end = 48.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(extras.cast, key = { it.id }, contentType = { "person" }) { p -> PersonCard(p, onClick = { onPerson(p) }) }
            }
        }
        if (extras.similar.isNotEmpty()) {
            Text("PODOBNE", style = Typo.Overline, modifier = Modifier.padding(start = 56.dp, top = 12.dp))
            LazyRow(
                overscrollEffect = null,
                contentPadding = PaddingValues(start = 52.dp, end = 48.dp, top = 12.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                items(extras.similar, key = { "${it.mediaType}:${it.id}" }, contentType = { "poster" }) { m ->
                    PosterCard(m, onClick = { onItem(m) }, width = 140.dp, typeBadge = true)
                }
            }
        }
    }
}

@Composable
private fun PersonCard(p: CastMember, onClick: () -> Unit) {
    Column(Modifier.width(120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        TvCard(onClick, Modifier.size(110.dp), radius = 55.dp) {
            if (p.profileUrl != null) {
                TileImage(p.profileUrl, p.name, 110.dp, 110.dp, Modifier.fillMaxSize().clip(CircleShape))
            } else {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text(p.name.take(1), style = Typo.Headline) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(p.name, style = Typo.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (p.character.isNotBlank()) Text(p.character, style = Typo.Caption.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MovieDetails(movie: Movie, full: Movie, focus: FocusRequester, onPlay: (Movie, Int?, Int?) -> Unit, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize().padding(horizontal = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 48.dp)) {
            Text("FILM", style = Typo.Overline)
            Spacer(Modifier.height(10.dp))
            Text(movie.title, style = Typo.LargeTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (full.originalTitle.isNotBlank() && full.originalTitle != movie.title) {
                Spacer(Modifier.height(4.dp))
                Text(full.originalTitle, style = Typo.BodySecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            MetaLine(movie.year, movie.rating, "Film")
            Spacer(Modifier.height(20.dp))
            Text(movie.overview.ifBlank { "Brak opisu w języku polskim." }, style = Typo.BodySecondary, maxLines = 6, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(32.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiquidButton("Odtwórz", { onPlay(full, null, null) }, Modifier.focusRequester(focus))
                actions()
            }
        }
        if (movie.posterUrl != null) {
            AsyncImage(
                model = movie.posterUrl,
                contentDescription = movie.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(260.dp).height(390.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(BorderStroke(0.75.dp, glassEdgeBrush()), RoundedCornerShape(16.dp)), // ultra-thin glass edge
            )
        }
    }
}

/** Series: Season chips -> episode cards (Apple TV style) -> sources for the chosen episode. */
@Composable
private fun SeriesDetails(movie: Movie, full: Movie, focus: FocusRequester, onPlay: (Movie, Int?, Int?) -> Unit, actions: @Composable () -> Unit) {
    // start where the user is in this series ("Kontynuuj oglądanie"), otherwise at S1E1
    val resume = remember(movie.id) { WatchHistory.entries.firstOrNull { it.isTv && it.tmdbId == movie.id } }
    var season by remember { mutableIntStateOf(resume?.season ?: 1) }
    var episode by remember { mutableIntStateOf(resume?.episode ?: 1) }
    // pick the first real season once TMDb told us which exist
    LaunchedEffect(full.seasons) {
        if (full.seasons.isNotEmpty() && full.seasons.none { it.number == season }) { season = full.seasons.first().number; episode = 1 }
    }
    var episodes by remember { mutableStateOf<List<Episode>?>(null) }
    var epError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(movie.id, season) {
        episodes = null; epError = null
        try {
            val list = Tmdb.episodes(movie.id, season)
            episodes = list
            Log.d(PythonBridge.TAG, "DetailsScreen: season $season -> ${list.size} episodes")
        } catch (e: CancellationException) {
            throw e // a newer season was selected / the screen was left: never show this as an error
        } catch (t: Throwable) {
            epError = t.message ?: t.toString()
            Log.w(PythonBridge.TAG, "DetailsScreen: episodes failed for season $season", t)
        }
    }
    // moving along the season chips selects after a short pause; OK selects at once
    var focusedSeason by remember { mutableIntStateOf(-1) }
    LaunchedEffect(focusedSeason) {
        if (focusedSeason >= 0 && focusedSeason != season) { delay(320); season = focusedSeason; episode = 1 }
    }

    Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, top = 22.dp, bottom = 8.dp)) {
        Text("SERIAL", style = Typo.Overline)
        Spacer(Modifier.height(4.dp))
        Text(movie.title, style = Typo.LargeTitle.copy(fontSize = 34.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(6.dp))
        MetaLine(
            movie.year, movie.rating, "Serial",
            extra = if (full.seasons.isNotEmpty()) "${full.seasons.size} ${if (full.seasons.size == 1) "sezon" else "sezonów"}" else null,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            movie.overview.ifBlank { "Brak opisu w języku polskim." },
            style = Typo.BodySecondary.copy(fontSize = 14.sp, lineHeight = 20.sp),
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(620.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            LiquidButton("Odtwórz  S%d · O%d".format(season, episode), { onPlay(full, season, episode) }, Modifier.focusRequester(focus))
            actions()
        }

        Spacer(Modifier.height(12.dp))
        Text("SEZON", style = Typo.Overline)
        val seasonNumbers = full.seasons.map { it.number }.ifEmpty { listOf(1) }
        LazyRow(overscrollEffect = null, contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(seasonNumbers, key = { _, n -> n }, contentType = { _, _ -> "chip" }) { _, n ->
                CategoryChip(
                    "Sezon $n", selected = n == season,
                    onClick = { season = n; episode = 1 },
                    onFocusChange = { f -> if (f) focusedSeason = n else if (focusedSeason == n) focusedSeason = -1 },
                )
            }
        }

        Text("ODCINKI", style = Typo.Overline, modifier = Modifier.padding(top = 4.dp))
        val eps = episodes
        when {
            epError != null -> Text("Nie udało się pobrać odcinków: ${epError!!.take(100)}", style = Typo.Caption, color = Ink.Danger)
            eps == null -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 8.dp)) {
                repeat(4) { SkeletonBox(Modifier.width(196.dp).height(160.dp)) }
            }
            eps.isEmpty() -> Text("Brak odcinków w tym sezonie.", style = Typo.BodySecondary)
            else -> LazyRow(overscrollEffect = null, contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                itemsIndexed(eps, key = { _, e -> "$season:${e.number}" }, contentType = { _, _ -> "episode" }) { _, e ->
                    EpisodeCard(
                        e, selected = e.number == episode,
                        progress = WatchHistory.episodes[WatchHistory.episodeKey(movie.id, season, e.number)],
                        onClick = { episode = e.number; onPlay(full, season, e.number) },
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(e: Episode, selected: Boolean, progress: Float?, onClick: () -> Unit) {
    TvCard(onClick, Modifier.width(196.dp), radius = 12.dp) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Ink.SurfaceHigh)) {
                if (e.stillUrl != null) {
                    TileImage(e.stillUrl, e.name, 196.dp, 110.dp, Modifier.fillMaxSize())
                }
                GlassTag("O${e.number}", Modifier.align(Alignment.TopStart).padding(7.dp), accent = if (selected) Ink.AccentSoft else null)
                if (progress != null && progress >= WatchHistory.FINISHED_FRACTION) {
                    GlassTag("✓ obejrzany", Modifier.align(Alignment.TopEnd).padding(7.dp), accent = Ink.Success)
                } else if (progress != null && progress > 0.01f) {
                    // started: thin progress bar along the bottom of the still
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.22f))) {
                        Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Ink.Accent))
                    }
                }
            }
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(e.name.ifBlank { "Odcinek ${e.number}" }, style = Typo.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(e.runtime?.takeIf { it > 0 }?.let { "$it min" }, e.airDate.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { " " },
                    style = Typo.Caption.copy(fontSize = 12.sp), maxLines = 1,
                )
            }
        }
    }
}
