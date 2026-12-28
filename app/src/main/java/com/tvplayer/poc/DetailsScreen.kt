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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement.Horizontal
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.tvplayer.poc.ui.UiIcon
import com.tvplayer.poc.ui.pop
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.composed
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
import androidx.compose.runtime.withFrameNanos

/**
 * [onPlay] gets season/episode for series (both null for movies). Below the main info (scroll down): cast
 * ([onPerson]) and similar titles ([onItem]).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DetailsScreen(
    movie: Movie,
    onPlay: (Movie, Int?, Int?) -> Unit,
    onBack: () -> Unit,
    onItem: (Movie) -> Unit = {},
    onPerson: (CastMember) -> Unit = {},
    memory: DetailsMemory = DetailsMemory(),
) {
    BackHandler(onBack = onBack)
    LaunchedEffect(Unit) { PythonRuntime.prewarm() } // the user is likely heading for the sources: start Python quietly now
    var full by remember { mutableStateOf(movie) }
    var extras by remember { mutableStateOf<Tmdb.Extras?>(null) }
    LaunchedEffect(movie.id) {
        // one TMDb request for everything on this screen; if it fails, the two separate ones as before
        val both = try { Tmdb.detailsAndExtras(movie) } catch (e: CancellationException) { throw e } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "DetailsScreen: combined TMDb request failed for tmdb_id=${movie.id}, trying separately", t); null
        }
        val details = both?.first ?: runCatching { Tmdb.details(movie) }
            .onFailure { if (it is CancellationException) throw it else Log.w(PythonBridge.TAG, "DetailsScreen: TMDb details failed for tmdb_id=${movie.id}", it) }
            .getOrNull()
        if (details != null) {
            full = details
            Log.d(PythonBridge.TAG, "DetailsScreen: tmdb_id=${details.id} type=${details.mediaType} imdb_id='${details.imdbId}' original_title='${details.originalTitle}' seasons=${details.seasons.size}")
            if (details.imdbId.isBlank()) Log.w(PythonBridge.TAG, "DetailsScreen: TMDb returned EMPTY imdb_id for tmdb_id=${details.id}")
        }
        extras = both?.second ?: runCatching { Tmdb.extras(movie) }
            .onFailure { if (it is CancellationException) throw it else Log.w(PythonBridge.TAG, "DetailsScreen: extras failed", it) }
            .getOrNull()
    }
    val focus = remember { FocusRequester() }
    // back from the player on a series: the episode card takes the focus (SeriesDetails), not the Play button
    // back from a person's page: the focus goes to that cast member once the cast is there (Play until then)
    val backToPerson = remember { memory.person }
    LaunchedEffect(Unit) { if (!(movie.isTv && memory.played != null)) runCatching { focus.requestFocus() } }
    val actions: @Composable () -> Unit = { DetailActions(movie, extras?.trailerKey) }

    // entry: the background fades in and the content glides in from the left (about 0.4 s)
    val enter = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        withFrameNanos { }; withFrameNanos { } // let the first frames (layout, image decode) pass, then animate
        enter.animateTo(1f, androidx.compose.animation.core.tween(380, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    Box(Modifier.fillMaxSize().background(Ink.Base)) {
        MovingBackdrop(movie.backdropUrl ?: movie.posterUrl, Modifier.fillMaxSize().graphicsLayer { alpha = enter.value })
        // legibility scrims: left for text, bottom for depth
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.Base, 0.45f to Ink.Base.copy(alpha = 0.92f), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Ink.Base.copy(alpha = 0.96f))))

        // one screen of main info; cast and similar titles below it (focus moving down scrolls them in)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screen = maxHeight
            val scroll = rememberScrollState()
            var topFocused by remember { mutableStateOf(false) }
            var extrasFocused by remember { mutableStateOf(false) }
            LaunchedEffect(extrasFocused) { if (extrasFocused) scroll.animateScrollTo(scroll.maxValue) }
            // the main info is exactly one screen: when focus comes back into it (from cast / similar titles) the page
            // must return to 0, otherwise the header is cut. Only when it is actually scrolled; sideways moves inside
            // the section never scroll (see TopAwareBringIntoViewSpec), so there is nothing to undo and no bounce.
            LaunchedEffect(topFocused) {
                if (topFocused && scroll.value != 0) scroll.animateScrollTo(0)
            }
            // while focus is inside the main info the page never needs to scroll for it (it fits the screen), so
            // bring-into-view must not nudge it when focus moves sideways (buttons, episode cards)
            // the page scroll is driven explicitly (top section -> 0, cast / similar -> bottom), never by bring-into-view
            val spec = RowNoBringIntoViewSpec
            CompositionLocalProvider(LocalBringIntoViewSpec provides spec) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(
                    Modifier.fillMaxWidth().height(screen).onFocusChanged { topFocused = it.hasFocus }
                        .graphicsLayer { alpha = enter.value; translationX = (1f - enter.value) * -40.dp.toPx() },
                ) {
                    if (movie.isTv) SeriesDetails(movie, full, focus, onPlay, actions, memory) else MovieDetails(movie, full, focus, onPlay, actions)
                }
                extras?.let { Box(Modifier.onFocusChanged { f -> extrasFocused = f.hasFocus }) { DetailExtras(it, onItem, onPerson, backToPerson, memory) { memory.person = null } } }
            }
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
    var listPop by remember { mutableIntStateOf(0) }
    val onList = MyList.contains(movie)
    GlassButton(
        if (onList) "Na mojej liście" else "Moja lista",
        { if (!onList) listPop++; MyList.toggle(movie) },
        Modifier.pop(listPop),
        icon = if (onList) UiIcon.Check else UiIcon.Plus,
        active = onList,
    )
    var rateOpen by remember { mutableStateOf(false) }
    if (rateOpen) RateDialog(movie, onDismiss = { rateOpen = false })
    Spacer(Modifier.width(12.dp))
    RateButton(movie) { rateOpen = true }
}

/** "IMDb 7.8 · 🍅 93% · Metacritic 74" next to TMDb's score (only with an OMDb key and a known imdb_id). */
/** Sizes of the "Dostępne w:" row (streaming services in Poland). */
internal object StreamingDimens {
    val logo = 28.dp
    val corner = 7.dp
    val gap = 8.dp
}

/**
 * "Dostępne w:" + the logos of the services that have the title in their subscription in Poland (not focusable, they
 * open nothing) and the source TMDb requires to be named: "Dane o dostępności: JustWatch". Nothing when the list is empty.
 * [attributionBelow]: the source on its own line (a phone's narrow screen).
 */
@Composable
internal fun StreamingRow(providers: List<WatchProvider>, modifier: Modifier = Modifier, attributionBelow: Boolean = false) {
    if (providers.isEmpty()) return
    val attribution: @Composable () -> Unit = {
        Text("Dane o dostępności: JustWatch", style = Typo.Caption.copy(fontSize = 11.sp, color = Ink.TextTertiary), maxLines = 1)
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Dostępne w:", style = Typo.Caption.copy(fontSize = 13.sp, color = Ink.TextSecondary))
            Spacer(Modifier.width(10.dp))
            providers.forEach { p ->
                com.tvplayer.poc.ui.TileImage(
                    p.logoUrl, p.name, StreamingDimens.logo, StreamingDimens.logo,
                    Modifier.size(StreamingDimens.logo).clip(RoundedCornerShape(StreamingDimens.corner)),
                )
                Spacer(Modifier.width(StreamingDimens.gap))
            }
            if (!attributionBelow) {
                Spacer(Modifier.width(6.dp))
                attribution()
            }
        }
        if (attributionBelow) {
            Spacer(Modifier.height(4.dp))
            attribution()
        }
    }
}

@Composable
internal fun ExternalRatingsText(imdbId: String, modifier: Modifier = Modifier) {
    var r by remember(imdbId) { mutableStateOf<ExternalRatings?>(null) }
    LaunchedEffect(imdbId) { if (imdbId.isNotBlank()) r = Omdb.ratings(imdbId) }
    val v = r?.takeUnless { it.isEmpty } ?: return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        v.imdb?.let { score ->
            RatingChip {
                Text(
                    "IMDb", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.background(Color(0xFFF5C518), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                )
                Text(score, style = Typo.Label)
            }
        }
        v.rottenTomatoes?.let { score ->
            val fresh = RatingsLogic.rtFresh(score)
            RatingChip {
                Text(if (fresh) "🍅" else "🟢", fontSize = 14.sp)
                Text(score, style = Typo.Label)
            }
        }
        v.metacritic?.let { score ->
            RatingChip {
                Text(
                    score, color = if (RatingsLogic.metacriticLevel(score) == 0) Color.White else Color.Black,
                    fontSize = 12.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.background(MetacriticColors[RatingsLogic.metacriticLevel(score)], RoundedCornerShape(3.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
                Text("Metacritic", style = Typo.Caption)
            }
        }
    }
}

/** Metacritic's own colours: red (bad), yellow (mixed), green (good). */
private val MetacriticColors = listOf(Color(0xFFFF0000), Color(0xFFFFCC33), Color(0xFF66CC33))

@Composable
private fun RatingChip(content: @Composable () -> Unit) {
    // no box around it: the mark and the score sit on the backdrop like the rest of the meta line
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { content() }
}

/**
 * The details background still; with [Prefs.motion] it very slowly zooms and drifts (20 s there, 20 s back). The
 * drift starts only after the screen has settled, so it never competes with the entry animation.
 */
@Composable
private fun MovingBackdrop(url: String?, modifier: Modifier = Modifier) {
    val drift = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Prefs.motion) {
        if (!Prefs.motion) { drift.snapTo(0f); return@LaunchedEffect }
        delay(1_200)
        while (true) {
            drift.animateTo(1f, androidx.compose.animation.core.tween(20_000, easing = androidx.compose.animation.core.LinearEasing))
            drift.animateTo(0f, androidx.compose.animation.core.tween(20_000, easing = androidx.compose.animation.core.LinearEasing))
        }
    }
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier.graphicsLayer {
            val p = drift.value
            scaleX = 1f + 0.08f * p; scaleY = scaleX
            translationX = -size.width * 0.025f * p
            translationY = -size.height * 0.012f * p
        },
    )
}

/** The poster on the details screen slides in from the left and grows to its place. */
private fun Modifier.posterEntry(): Modifier = composed {
    val a = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) {
        withFrameNanos { }; withFrameNanos { }
        a.animateTo(1f, androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
    }
    graphicsLayer {
        val p = a.value
        alpha = p
        scaleX = 0.82f + 0.18f * p; scaleY = scaleX
        translationX = (1f - p) * -220.dp.toPx()
    }
}

/** Opens the trailer in the YouTube app (or any app / browser that handles the link). */
internal fun openTrailer(context: Context, key: String) {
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
private fun DetailExtras(
    extras: Tmdb.Extras,
    onItem: (Movie) -> Unit,
    onPerson: (CastMember) -> Unit,
    backToPerson: Int? = null,
    memory: DetailsMemory? = null,
    onBackFocused: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth().background(Ink.Base).padding(bottom = 48.dp)) {
        if (extras.cast.isNotEmpty()) {
            Text("OBSADA", style = Typo.Overline, modifier = Modifier.padding(start = 56.dp, top = 8.dp))
            WindowedRow(
                extras.cast, visible = CAST_VISIBLE, gap = 16.dp, key = { it.id }, contentType = "person",
                modifier = Modifier.padding(horizontal = 52.dp),
                focusIndex = backToPerson?.let { id -> extras.cast.indexOfFirst { it.id == id }.takeIf { it >= 0 } },
                firstVisible = if (backToPerson != null) memory?.personRowStart else null,
                onFocusRestored = onBackFocused,
                onWindowMoved = { memory?.personRowStart = it },
            ) { p, w -> PersonCard(p, w, onClick = { onPerson(p) }) }
        }
        if (extras.similar.isNotEmpty()) {
            Text("PODOBNE", style = Typo.Overline, modifier = Modifier.padding(start = 56.dp, top = 12.dp))
            WindowedRow(
                extras.similar, visible = SIMILAR_VISIBLE, gap = 18.dp, key = { "${it.mediaType}:${it.id}" }, contentType = "poster",
                modifier = Modifier.padding(horizontal = 52.dp),
            ) { m, w -> PosterCard(m, onClick = { onItem(m) }, width = w, typeBadge = true) }
        }
    }
}

@Composable
internal fun PersonCard(p: CastMember, width: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    val circle = minOf(width, 112.dp)
    Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        TvCard(onClick, Modifier.size(circle), radius = circle / 2) {
            if (p.profileUrl != null) {
                TileImage(p.profileUrl, p.name, circle, circle, Modifier.fillMaxSize().clip(CircleShape))
            } else {
                Box(Modifier.fillMaxSize(), Alignment.Center) { Text(p.name.take(1), style = Typo.Headline) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(p.name, style = Typo.Label.copy(fontSize = 13.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(
            p.character.ifBlank { " " }, style = Typo.Caption.copy(fontSize = 11.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun MovieDetails(movie: Movie, full: Movie, focus: FocusRequester, onPlay: (Movie, Int?, Int?) -> Unit, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize().padding(horizontal = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 48.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("FILM", style = Typo.Overline)
                UpcomingBadge(full, Modifier.padding(start = 12.dp))
            }
            Spacer(Modifier.height(10.dp))
            TitleLogo(movie, Typo.LargeTitle, maxWidth = 440.dp, maxHeight = 120.dp)
            if (full.originalTitle.isNotBlank() && full.originalTitle != movie.title) {
                Spacer(Modifier.height(4.dp))
                Text(full.originalTitle, style = Typo.BodySecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // the IMDb / Metacritic ratings keep their room: the line gives way (one genre) first
                MetaLine(
                    movie.year, movie.rating, "Film", Modifier.weight(1f, fill = false),
                    genres = full.genres, date = Release.fullDate(full.premiere),
                )
                ExternalRatingsText(full.imdbId, Modifier.padding(start = 18.dp))
            }
            StreamingRow(full.streaming, Modifier.padding(top = 12.dp))
            Spacer(Modifier.height(if (full.streaming.isEmpty()) 20.dp else 16.dp))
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
                    .posterEntry()
                    .clip(RoundedCornerShape(16.dp))
                    .border(BorderStroke(0.75.dp, glassEdgeBrush()), RoundedCornerShape(16.dp)), // ultra-thin glass edge
            )
        }
    }
}

/** Series: Season chips -> episode cards (Apple TV style) -> sources for the chosen episode. */
@Composable
private fun SeriesDetails(movie: Movie, full: Movie, focus: FocusRequester, onPlay: (Movie, Int?, Int?) -> Unit, actions: @Composable () -> Unit, memory: DetailsMemory) {
    // start where the user is in this series ("Kontynuuj oglądanie"), otherwise at S1E1
    val resume = remember(movie.id) { WatchHistory.entries.firstOrNull { it.isTv && it.tmdbId == movie.id } }
    var season by remember { mutableIntStateOf(resume?.season ?: 1) }
    var episode by remember { mutableIntStateOf(resume?.episode ?: 1) }
    // pick the first real season once TMDb told us which exist
    // back from the player: the season / episode that played (or the next one when it was watched to the end)
    var returnTo by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(full.seasons) {
        if (memory.played != null && returnTo == null && full.seasons.isNotEmpty()) {
            val latest = WatchHistory.entries.firstOrNull { it.isTv && it.tmdbId == movie.id }
            returnTo = returnTarget(memory, latest, { s, e -> WatchHistory.episodes[WatchHistory.episodeKey(movie.id, s, e)] }, full.seasons)
            returnTo?.let { (s, e) -> season = s; episode = e }
        }
        if (full.seasons.isNotEmpty() && full.seasons.none { it.number == season }) { season = full.seasons.first().number; episode = 1 }
    }
    val returnFocus = remember { FocusRequester() }
    var returnPending by remember { mutableStateOf(memory.played != null) }
    // nothing to land on (episodes failed / no such episode): the Play button, as before
    LaunchedEffect(returnPending) { if (returnPending) { delay(4000); if (returnPending) { returnPending = false; focus.tryFocus() } } }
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SERIAL", style = Typo.Overline)
            UpcomingBadge(full, Modifier.padding(start = 12.dp))
        }
        Spacer(Modifier.height(4.dp))
        TitleLogo(movie, Typo.LargeTitle.copy(fontSize = 34.sp), maxLines = 1, maxWidth = 360.dp, maxHeight = 64.dp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MetaLine(
                movie.year, movie.rating, "Serial", Modifier.weight(1f, fill = false),
                extra = if (full.seasons.isNotEmpty()) Release.seasonsLabel(full.seasons.size) else null,
                genres = full.genres, date = Release.fullDate(full.premiere),
            )
            ExternalRatingsText(full.imdbId, Modifier.padding(start = 18.dp))
        }
        StreamingRow(full.streaming, Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(if (full.streaming.isEmpty()) 8.dp else 6.dp))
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
        // fixed grid: exactly 7 equal pills, a sliding window moves by one tile (see WindowRow)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = 10.dp
            val seasonWidth = (maxWidth - RowInset * 2 - gap * (SEASONS_VISIBLE - 1)) / SEASONS_VISIBLE
            val seasonRow = rememberWindowRow(SEASONS_VISIBLE)
            HorizontalRow(overscrollEffect = null, contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(gap), state = seasonRow.list) {
                itemsIndexed(seasonNumbers, key = { _, n -> n }, contentType = { _, _ -> "chip" }) { i, n ->
                    Box(Modifier.width(seasonWidth).windowFocus(seasonRow, i)) {
                        CategoryChip(
                            "Sezon $n", selected = n == season,
                            onClick = { season = n; episode = 1 },
                            modifier = Modifier.fillMaxWidth(), fillWidth = true,
                            onFocusChange = { f -> if (f) focusedSeason = n else if (focusedSeason == n) focusedSeason = -1 },
                        )
                    }
                }
            }
        }

        Text("ODCINKI", style = Typo.Overline, modifier = Modifier.padding(top = 4.dp))
        val eps = episodes
        when {
            epError != null -> Text("Nie udało się pobrać odcinków: ${epError!!.take(100)}", style = Typo.Caption, color = Ink.Danger)
            eps == null -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 8.dp)) {
                repeat(EPISODES_VISIBLE) { SkeletonBox(Modifier.width(196.dp).height(160.dp)) }
            }
            eps.isEmpty() -> Text("Brak odcinków w tym sezonie.", style = Typo.BodySecondary)
            else -> BoxWithConstraints(Modifier.fillMaxWidth()) {
                val gap = 14.dp
                val episodeWidth = (maxWidth - RowInset * 2 - gap * (EPISODES_VISIBLE - 1)) / EPISODES_VISIBLE
                // remembered inside this branch: a new season (list reloaded) starts again at windowStart = 0
                val episodeRow = rememberWindowRow(EPISODES_VISIBLE)
                LaunchedEffect(eps, season, returnTo) {
                    val target = returnTo
                    if (!returnPending || target == null || target.first != season) return@LaunchedEffect
                    val idx = eps.indexOfFirst { it.number == episode }
                    if (idx >= 0) {
                        episodeRow.start = idx.coerceAtMost((eps.size - EPISODES_VISIBLE).coerceAtLeast(0))
                        episodeRow.list.scrollToItem(episodeRow.start)
                        var ok = false
                        for (n in 0 until 6) { withFrameNanos { }; if (returnFocus.tryFocus()) { ok = true; break } }
                        if (!ok) Log.d(PythonBridge.TAG, "DetailsScreen: return focus S${season}E$episode not restored")
                        if (!ok) focus.tryFocus()
                    } else focus.tryFocus()
                    returnPending = false // last: this effect must not be cancelled by its own flag
                }
                HorizontalRow(overscrollEffect = null, contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(gap), state = episodeRow.list) {
                    itemsIndexed(eps, key = { _, e -> "$season:${e.number}" }, contentType = { _, _ -> "episode" }) { i, e ->
                        Box(Modifier.width(episodeWidth).windowFocus(episodeRow, i).let { m -> if (e.number == episode && returnTo != null) m.focusRequester(returnFocus) else m }) {
                            EpisodeCard(
                                e, selected = e.number == episode, seriesOngoing = Release.seriesOngoing(full.status), width = episodeWidth,
                                progress = WatchHistory.episodes[WatchHistory.episodeKey(movie.id, season, e.number)],
                                onClick = { episode = e.number; onPlay(full, season, e.number) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(e: Episode, selected: Boolean, seriesOngoing: Boolean, width: androidx.compose.ui.unit.Dp, progress: Float?, onClick: () -> Unit) {
    val upcoming = Release.episodeUpcoming(e.airDate, seriesOngoing)
    TvCard(onClick, Modifier.width(width), radius = 12.dp) {
        Column(Modifier.alpha(if (upcoming) 0.55f else 1f)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Ink.SurfaceHigh)) {
                if (e.stillUrl != null) {
                    TileImage(e.stillUrl, e.name, width, width * 9 / 16, Modifier.fillMaxSize())
                }
                GlassTag("O${e.number}", Modifier.align(Alignment.TopStart).padding(7.dp), accent = if (selected) Ink.AccentSoft else null)
                if (upcoming) {
                    GlassTag("Wkrótce", Modifier.align(Alignment.TopEnd).padding(7.dp), accent = UpcomingBlue)
                } else if (progress != null && progress >= WatchHistory.FINISHED_FRACTION) {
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
                if (upcoming) {
                    Text(
                        if (e.airDate.isBlank()) "Data premiery nieznana" else "Premiera: ${Release.format(e.airDate)}",
                        style = Typo.Caption.copy(fontSize = 12.sp), color = UpcomingBlue, maxLines = 1,
                    )
                } else {
                    Text(
                        listOfNotNull(e.runtime?.takeIf { it > 0 }?.let { "$it min" }, e.airDate.takeIf { it.isNotBlank() }?.let { Release.format(it) }).joinToString(" · ").ifBlank { " " },
                        style = Typo.Caption.copy(fontSize = 12.sp), maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Accent for "not out yet" (distinct from the orange brand accent used for selection). */
internal val UpcomingBlue = Color(0xFF64B5F6)

/** "Wkrótce · 18 gru 2026" for titles that have not been released yet; nothing otherwise. */
@Composable
internal fun UpcomingBadge(movie: Movie, modifier: Modifier = Modifier) {
    if (!movie.isUpcoming) return
    val date = Release.parse(movie.releaseDate)
    GlassTag(if (date != null) "Wkrótce · ${Release.format(movie.releaseDate)}" else "Wkrótce", modifier, accent = UpcomingBlue)
}

/** Minimal-scroll bring-into-view (like the framework default), except that nothing scrolls while [topFocused]. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class TopAwareBringIntoViewSpec(private val topFocused: State<Boolean>) : BringIntoViewSpec {
    override val scrollAnimationSpec: androidx.compose.animation.core.AnimationSpec<Float> =
        androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (topFocused.value) return 0f
        val trailing = offset + size
        return when {
            offset >= 0f && trailing <= containerSize -> 0f // already fully visible
            offset < 0f && trailing > containerSize -> 0f   // larger than the viewport: leave it
            kotlin.math.abs(offset) < kotlin.math.abs(trailing - containerSize) -> offset
            else -> trailing - containerSize
        }
    }
}

/**
 * A horizontal LazyRow with the normal bring-into-view behaviour. The page-level spec (which freezes the vertical
 * scroll while the main info is focused) is provided above and would otherwise also stop these rows from scrolling.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HorizontalRow(
    contentPadding: PaddingValues,
    horizontalArrangement: Horizontal,
    overscrollEffect: androidx.compose.foundation.OverscrollEffect? = null,
    /** Non-null = the row is scrolled by [WindowRow] on item focus; the framework bring-into-view is off. */
    state: LazyListState? = null,
    content: LazyListScope.() -> Unit,
) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides if (state != null) RowNoBringIntoViewSpec else RowBringIntoViewSpec) {
        LazyRow(
            state = state ?: rememberLazyListState(),
            overscrollEffect = overscrollEffect, contentPadding = contentPadding,
            horizontalArrangement = horizontalArrangement, content = content,
        )
    }
}

private val rowNeverFrozen = object : State<Boolean> { override val value = false }
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val RowBringIntoViewSpec = TopAwareBringIntoViewSpec(rowNeverFrozen)
private val rowAlwaysFrozen = object : State<Boolean> { override val value = true }
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val RowNoBringIntoViewSpec = TopAwareBringIntoViewSpec(rowAlwaysFrozen)

private const val SEASONS_VISIBLE = 7
private const val EPISODES_VISIBLE = 4
private const val CAST_VISIBLE = 7
private const val SIMILAR_VISIBLE = 6

/** Room inside a tile row for the focus outline / scale; tiles are sized so exactly N fit between these insets. */
private val RowInset = 4.dp
private val RowPadding = PaddingValues(horizontal = RowInset, vertical = 8.dp)

/**
 * Sliding window over a row of equally wide tiles: [visible] tiles are on screen, [start] is the first of them.
 * Focus entering the window never scrolls; focus past an edge moves the window by exactly the missing tiles
 * (one tile in, the oldest one out), flush with the left inset.
 */
private class WindowRow(val list: LazyListState, val visible: Int) {
    var start by mutableIntStateOf(0)

    suspend fun onFocus(index: Int) {
        val target = when {
            index > start + visible - 1 -> index - visible + 1
            index < start -> index
            else -> return
        }
        start = target
        list.animateScrollToItem(target, 0)
    }
}

@Composable
private fun rememberWindowRow(visible: Int, first: Int = 0): WindowRow {
    val list = rememberLazyListState(first)
    return remember(list, visible) { WindowRow(list, visible).also { it.start = first } }
}

@Composable
private fun Modifier.windowFocus(row: WindowRow, index: Int): Modifier {
    val scope = rememberCoroutineScope()
    return onFocusChanged { if (it.hasFocus) scope.launch { row.onFocus(index) } }
}

/**
 * A row of exactly [visible] equal tiles across the available width (minus [RowInset] on both sides for the focus
 * outline), moved by a [WindowRow] (one tile in, one out) with the framework bring-into-view off.
 */
@Composable
private fun <T> WindowedRow(
    items: List<T>,
    visible: Int,
    gap: androidx.compose.ui.unit.Dp,
    key: (T) -> Any,
    contentType: String,
    modifier: Modifier = Modifier,
    /** Coming back: this tile takes the focus (the window opens on it), then [onFocusRestored]. */
    focusIndex: Int? = null,
    /** The window's first tile coming back (default: so that [focusIndex] is in it). */
    firstVisible: Int? = null,
    onFocusRestored: () -> Unit = {},
    /** The first visible tile, whenever the window moves. */
    onWindowMoved: (Int) -> Unit = {},
    tile: @Composable (item: T, width: androidx.compose.ui.unit.Dp) -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = (maxWidth - RowInset * 2 - gap * (visible - 1)) / visible
        val start = focusIndex?.let { i ->
            firstVisible?.takeIf { i in it until it + visible } ?: minOf(i, items.size - visible)
        }?.coerceAtLeast(0) ?: 0
        val row = rememberWindowRow(visible, start)
        LaunchedEffect(row) { androidx.compose.runtime.snapshotFlow { row.start }.collect { onWindowMoved(it) } }
        val back = remember { FocusRequester() }
        if (focusIndex != null) LaunchedEffect(Unit) {
            withFrameNanos { }
            if (back.tryFocus()) onFocusRestored()
        }
        HorizontalRow(overscrollEffect = null, contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(gap), state = row.list) {
            itemsIndexed(items, key = { _, it -> key(it) }, contentType = { _, _ -> contentType }) { i, item ->
                Box(Modifier.width(width).windowFocus(row, i).then(if (i == focusIndex) Modifier.focusRequester(back) else Modifier)) { tile(item, width) }
            }
        }
    }
}
