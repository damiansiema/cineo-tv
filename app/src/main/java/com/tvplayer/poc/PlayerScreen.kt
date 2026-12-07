package com.tvplayer.poc

import android.content.ContextWrapper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.runtime.produceState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.GlassTag
import com.tvplayer.poc.ui.liquidGlass
import com.tvplayer.poc.ui.Panel
import com.tvplayer.poc.ui.PlayPauseGlyph
import com.tvplayer.poc.ui.Pill
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay

private const val SEEK_STEP_MS = 10_000L
private const val SEEK_BIG_STEP_MS = 30_000L
private const val OVERLAY_HIDE_MS = 4_000L
private const val PROGRESS_SAVE_MS = 7_000L
/** Series only: the next-episode card shows this long before the end and counts down [NEXT_COUNTDOWN_S]. */
private const val NEXT_CARD_BEFORE_END_MS = 30_000L
private const val NEXT_LOOKUP_BEFORE_END_MS = 3 * 60_000L
private const val NEXT_COUNTDOWN_S = 10
/** Movies, end card: how many similar titles it offers. */
private const val END_SIMILAR_COUNT = 6
/** Movies: the "Następna część / Podobne" card shows this long before the end (and when the movie ends). */
private const val END_CARD_BEFORE_END_MS = 60_000L
/** The pause screen (title, episode, overview, cast) appears after this long in pause. */
private const val PAUSE_INFO_AFTER_MS = 5_000L

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

private fun describeError(e: PlaybackException): String {
    val cause = e.cause
    return when {
        cause is HttpDataSource.InvalidResponseCodeException -> "Serwer odrzucił żądanie (HTTP ${cause.responseCode})."
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Brak połączenia z serwerem źródła."
        e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "Serwer zwrócił błąd HTTP."
        e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
            e.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Ten format nie jest obsługiwany na tym urządzeniu."
        else -> e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')
    }
}

@OptIn(UnstableApi::class)
@Composable
/** [info] = what is being played (title/season/episode); null for the Debug test stream (no title, no history). */
fun PlayerScreen(
    source: StreamSource,
    info: PlaybackInfo?,
    onBack: () -> Unit,
    /** Series: go to the given season / episode (the countdown at the end of an episode). */
    onNextEpisode: ((Int, Int) -> Unit)? = null,
    /** Movies, end card: play the next part ([Movie] from TMDb's collection). */
    onPlayTitle: ((Movie) -> Unit)? = null,
    /** Movies, end card: open a similar title's details. */
    onOpenTitle: ((Movie) -> Unit)? = null,
) {
    // English source without provider subtitles: look up Polish ones first (<= 4 s, silent on failure)
    val wantAuto = source.subtitles.isEmpty() && isEnglishSource(source.language)
    val auto by produceState<List<SubtitleTrack>?>(if (wantAuto) null else emptyList(), source) {
        if (wantAuto) value = SubtitleFetcher.polishFor(info)
    }
    val ready = auto
    if (ready == null) {
        BackHandler(onBack = onBack)
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) { Spinner(size = 44.dp) }
        return
    }
    PlayerContent(source.copy(subtitles = source.subtitles + ready), ready.mapNotNull { Uri.parse(it.url).host }.toSet(), info, onBack, onNextEpisode, onPlayTitle, onOpenTitle)
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerContent(
    source: StreamSource,
    autoSubtitleHosts: Set<String>,
    info: PlaybackInfo?,
    onBack: () -> Unit,
    onNextEpisode: ((Int, Int) -> Unit)?,
    onPlayTitle: ((Movie) -> Unit)?,
    onOpenTitle: ((Movie) -> Unit)?,
) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val player = remember(source, attempt) {
        // the app's shared OkHttp client: IPv4-first DNS (broken IPv6 on some TV boxes) and one connection pool;
        // OkHttp follows http <-> https redirects by default
        // provider headers (Referer/Cookie…) are NOT sent to the third-party host of auto-fetched subtitles
        val dataSourceFactory = ResolvingDataSource.Factory(OkHttpDataSource.Factory(Net.client)) { spec ->
            if (spec.uri.host in autoSubtitleHosts) spec else spec.withAdditionalHeaders(source.headers)
        }
        // Polish subtitles (external .vtt or from the HLS manifest) are switched on automatically when present
        val trackSelector = DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters().setPreferredTextLanguages("pl", "pol", "polish"))
        }
        ExoPlayer.Builder(context)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                // resume: start at the saved position of exactly this movie / episode (null = from the beginning)
                val resumeMs = info?.let { WatchHistory.resumePosition(it.movie, it.season, it.episode) }
                if (resumeMs != null) Log.d(PythonBridge.TAG, "Player: resuming ${info.heading} at ${resumeMs}ms")
                val item = MediaItem.Builder().setUri(source.url)
                    .setSubtitleConfigurations(source.subtitles.map { t ->
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse(t.url))
                            .setMimeType(subtitleMime(t.url))
                            .setLanguage(t.lang.ifBlank { null })
                            .setLabel(t.label.ifBlank { null })
                            .build()
                    })
                    .build()
                setMediaItem(item, resumeMs ?: C.TIME_UNSET)
                playWhenReady = true
                prepare()
            }
    }
    var error by remember(player) { mutableStateOf<PlaybackException?>(null) }
    var isPlaying by remember(player) { mutableStateOf(false) }
    var buffering by remember(player) { mutableStateOf(true) }
    var ended by remember(player) { mutableStateOf(false) }
    var position by remember(player) { mutableLongStateOf(0L) }
    var duration by remember(player) { mutableLongStateOf(0L) }
    var buffered by remember(player) { mutableLongStateOf(0L) }
    var textTracks by remember(player) { mutableStateOf<List<TextOption>>(emptyList()) }
    var interaction by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(true) }
    // series: the next-episode countdown at the end of an episode
    val isEpisode = info?.movie?.isTv == true && info.season != null && info.episode != null
    var nextEpisode by remember(player) { mutableStateOf<Pair<Int, Int>?>(null) }
    var nextLookedUp by remember(player) { mutableStateOf(false) }
    var nextCancelled by remember(player) { mutableStateOf(false) }
    var countdown by remember(player) { mutableIntStateOf(NEXT_COUNTDOWN_S) }
    var nextDetails by remember(player) { mutableStateOf<Episode?>(null) } // name, still and length for the card
    // movies: the next part of the collection and similar titles, offered near the end
    val isMovie = info != null && !info.movie.isTv
    var endSequel by remember(player) { mutableStateOf<Movie?>(null) }
    var endSimilar by remember(player) { mutableStateOf<List<Movie>>(emptyList()) }
    var endLookedUp by remember(player) { mutableStateOf(false) }
    var endCancelled by remember(player) { mutableStateOf(false) }
    var played by remember(player) { mutableStateOf(false) }
    var playWhenReady by remember(player) { mutableStateOf(true) }
    // held ◀ / ▶: the target is shown on the progress bar and the player seeks once the arrow is let go
    var seekTarget by remember(player) { mutableStateOf<Long?>(null) }
    val seekHold = remember(player) { SeekHold() }
    // ▲ cycles the picture mode; its name is shown for a moment
    var aspectShownAt by remember { mutableIntStateOf(0) }
    var aspectLabel by remember { mutableStateOf(false) }
    LaunchedEffect(aspectShownAt) { if (aspectShownAt > 0) { aspectLabel = true; delay(1_800); aspectLabel = false } }
    var holdId by remember(player) { mutableIntStateOf(0) } // a new press restarts the hold ticker
    var pauseScreen by remember(player) { mutableStateOf(false) }
    var pauseInfo by remember(info) { mutableStateOf<PauseInfo?>(null) }

    /** Writes the current position to the watch history (ignored by WatchHistory until >= 5 s watched). */
    fun saveProgress() {
        if (info == null || error != null) return
        val d = player.duration
        if (d != C.TIME_UNSET && d > 0) WatchHistory.record(info, player.currentPosition, d)
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                // the source works: start it again next time ("Kontynuuj oglądanie", next episode)
                if (playing && !played) { played = true; info?.let { SourceMemory.remember(it.movie, source) } }
                if (!playing) saveProgress() // pause, end of stream, buffering
            }
            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) { playWhenReady = ready }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                ended = state == Player.STATE_ENDED
            }
            override fun onTracksChanged(tracks: Tracks) { textTracks = textOptions(tracks) }
            override fun onPlayerError(e: PlaybackException) {
                Log.w(PythonBridge.TAG, "Player error for ${source.url}: ${e.errorCodeName}", e)
                error = e
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            saveProgress() // leaving the player (Back / navigation) - must happen before release()
            player.release()
        }
    }
    // periodic save while playing, and when the app goes to the background
    LaunchedEffect(player) {
        while (true) {
            delay(PROGRESS_SAVE_MS)
            if (player.isPlaying) saveProgress()
        }
    }
    val lifecycle = remember(context) {
        generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is ComponentActivity }
            .let { (it as? ComponentActivity)?.lifecycle }
    }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) saveProgress() }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            buffered = player.bufferedPosition
            delay(250)
        }
    }
    // the controls stay visible while paused / buffering / ended / failed, otherwise fade out after a few seconds
    LaunchedEffect(interaction, isPlaying, buffering, ended, error) {
        overlayVisible = true
        if (isPlaying && !buffering && !ended && error == null) {
            delay(OVERLAY_HIDE_MS)
            overlayVisible = false
        }
    }
    // a few seconds in pause (not buffering): what is playing, the episode, its overview and cast
    val paused = !playWhenReady && !buffering && !ended && error == null && info != null
    LaunchedEffect(paused, interaction) {
        pauseScreen = false
        if (paused) { delay(PAUSE_INFO_AFTER_MS); pauseScreen = true }
    }
    LaunchedEffect(pauseScreen) {
        if (!pauseScreen || pauseInfo != null || info == null) return@LaunchedEffect
        pauseInfo = try {
            Tmdb.pauseInfo(info)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "Player: pause info failed", t)
            PauseInfo("", "", emptyList()) // still show the title; do not ask again for this playback
        }
    }
    val remaining = if (duration > 0) duration - position else Long.MAX_VALUE
    // look up the next episode near the end (once), then show the countdown card for the last seconds
    LaunchedEffect(player, remaining <= NEXT_LOOKUP_BEFORE_END_MS || ended) {
        if (!isEpisode || onNextEpisode == null || nextLookedUp || !(remaining <= NEXT_LOOKUP_BEFORE_END_MS || ended)) return@LaunchedEffect
        nextLookedUp = true
        nextEpisode = try {
            Tmdb.nextEpisode(info!!.movie.id, info.season!!, info.episode!!)
        } catch (e: kotlinx.coroutines.CancellationException) {
            nextLookedUp = false
            throw e
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "Player: next episode lookup failed", t)
            null
        }
        val (ns, ne) = nextEpisode ?: return@LaunchedEffect
        // only for the card's look (the episode's name and still); playback does not wait for it
        nextDetails = try {
            Tmdb.episodes(info!!.movie.id, ns).firstOrNull { it.number == ne }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            null
        }
    }
    LaunchedEffect(player, remaining <= NEXT_LOOKUP_BEFORE_END_MS || ended) {
        if (!isMovie || onOpenTitle == null || endLookedUp || !(remaining <= NEXT_LOOKUP_BEFORE_END_MS || ended)) return@LaunchedEffect
        endLookedUp = true
        val movie = info!!.movie
        try {
            endSequel = try { Tmdb.sequel(movie.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (t: Throwable) { null }
            endSimilar = Tmdb.recommendations(movie)
                .filterNot { Taste.isDisliked(it) || it.id == endSequel?.id || (it.id == movie.id && it.mediaType == movie.mediaType) }
                .take(END_SIMILAR_COUNT)
        } catch (e: kotlinx.coroutines.CancellationException) {
            endLookedUp = false
            throw e
        }
    }
    val endCard = isMovie && error == null &&
        NextEpisodeRules.showCard(endSequel != null || endSimilar.isNotEmpty(), endCancelled, error != null, remaining, ended, END_CARD_BEFORE_END_MS)
    val nextCard = NextEpisodeRules.showCard(nextEpisode != null, nextCancelled, error != null, remaining, ended, NEXT_CARD_BEFORE_END_MS)
    LaunchedEffect(nextCard) {
        if (!nextCard) { countdown = NEXT_COUNTDOWN_S; return@LaunchedEffect }
        while (countdown > 0) { delay(1000); countdown-- }
        nextEpisode?.let { (s, e) -> onNextEpisode?.invoke(s, e) }
    }

    BackHandler(onBack = onBack)
    BackHandler(enabled = nextCard) { nextCancelled = true }
    BackHandler(enabled = endCard) { endCancelled = true }
    BackHandler(enabled = pauseScreen) { interaction++ } // Back first just closes the pause screen
    // while ◀ / ▶ stays held: move the target every tick (growing steps), seek once it is let go
    LaunchedEffect(holdId) {
        if (holdId == 0) return@LaunchedEffect
        delay(SeekHold.HOLD_DELAY_MS)
        while (seekHold.held(android.os.SystemClock.uptimeMillis())) {
            val now = android.os.SystemClock.uptimeMillis()
            seekTarget = PlayerLogic.clampTarget((seekTarget ?: player.currentPosition) + seekHold.direction * seekHold.stepMs(now), duration)
            interaction++
            delay(SeekHold.TICK_MS)
        }
        seekTarget?.let { player.seekTo(it) }
        seekTarget = null
        seekHold.end()
        interaction++
    }

    val rootFocus = remember { FocusRequester() }
    val errorFocus = remember { FocusRequester() }
    val nextFocus = remember { FocusRequester() }
    val endFocus = remember { FocusRequester() }
    LaunchedEffect(error, nextCard, endCard) {
        withFrameNanos { }
        runCatching {
            when {
                error != null -> errorFocus.requestFocus()
                nextCard -> nextFocus.requestFocus()
                endCard -> endFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        }
    }

    fun togglePlay() {
        interaction++
        when {
            ended -> { player.seekTo(0); player.play() }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }
    /** Cycles subtitles: track 1 -> track 2 -> ... -> off -> track 1. */
    fun cycleSubtitles() {
        interaction++
        val opts = textTracks
        if (opts.isEmpty()) return
        val cur = opts.indexOfFirst { it.selected }
        val params = player.trackSelectionParameters.buildUpon()
        if (cur == opts.lastIndex) {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            params.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .addOverride(TrackSelectionOverride(opts[cur + 1].group, 0))
        }
        player.trackSelectionParameters = params.build()
    }
    fun seekBy(delta: Long) {
        interaction++
        val target = (player.currentPosition + delta).coerceAtLeast(0)
        player.seekTo(if (duration > 0) target.coerceAtMost(duration) else target)
    }
    /** ◀ / ▶ down: a new press jumps 10 s at once and starts a hold (see [SeekHold]); repeats of a held key are absorbed. */
    fun arrowDown(direction: Int, native: android.view.KeyEvent) {
        if (!seekHold.keyDown(direction, native.eventTime, native.repeatCount)) return
        seekTarget?.let { player.seekTo(it); seekTarget = null } // a pending target of the previous hold
        seekBy(direction * SEEK_STEP_MS)
        holdId++
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { e ->
                // a panel with buttons is open: let focus move between its buttons
                if (error != null || nextCard || endCard) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) {
                    if (e.key == Key.DirectionLeft || e.key == Key.DirectionRight) { seekHold.keyUp(e.nativeKeyEvent.eventTime); return@onPreviewKeyEvent true }
                    return@onPreviewKeyEvent false
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> { togglePlay(); true }
                    Key.MediaPlay -> { interaction++; player.play(); true }
                    Key.MediaPause -> { interaction++; player.pause(); true }
                    Key.DirectionLeft -> { arrowDown(-1, e.nativeKeyEvent); true }
                    Key.DirectionRight -> { arrowDown(1, e.nativeKeyEvent); true }
                    Key.MediaRewind -> { seekBy(-SEEK_BIG_STEP_MS); true }
                    Key.MediaFastForward -> { seekBy(SEEK_BIG_STEP_MS); true }
                    Key.DirectionDown, Key.Captions -> { cycleSubtitles(); true }
                    Key.DirectionUp -> { interaction++; Prefs.chooseAspect(Prefs.aspect.next()); aspectShownAt++; true }
                    else -> false
                }
            }
            .focusRequester(rootFocus)
            .focusable(),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    useController = false              // our own Compose overlay below
                    resizeMode = Prefs.aspect.resizeMode()
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    isFocusable = false
                    keepScreenOn = true
                }
            },
            update = { it.player = player; it.resizeMode = Prefs.aspect.resizeMode() },
            onRelease = { it.player = null },
        )

        val shownPosition = seekTarget ?: position
        val now = java.time.LocalTime.now()
        AnimatedVisibility(
            visible = overlayVisible && error == null && !pauseScreen,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            ControlsOverlay(
                info?.heading ?: source.title, source, shownPosition, duration, buffered, isPlaying, ended, textTracks, ::cycleSubtitles,
                clock = PlayerLogic.clock(now),
                endsAt = PlayerLogic.endsAt(now, shownPosition, duration),
                seeking = seekTarget != null,
                info = info,
            )
        }
        AnimatedVisibility(
            visible = pauseScreen && error == null && info != null,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (info != null) PauseScreen(info, pauseInfo, position, duration)
        }

        AnimatedVisibility(
            visible = nextCard,
            enter = fadeIn(tween(300)) + slideInVertically(tween(380, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 4 },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 110.dp),
        ) {
            nextEpisode?.let { (ns, ne) ->
                NextEpisodeCard(
                    show = info!!.movie, season = ns, episode = ne, details = nextDetails,
                    countdown = countdown, totalSeconds = NEXT_COUNTDOWN_S, focus = nextFocus,
                    onPlay = { onNextEpisode?.invoke(ns, ne) },
                    onCancel = { nextCancelled = true },
                )
            }
        }

        AnimatedVisibility(
            visible = endCard,
            enter = fadeIn(tween(300)) + slideInVertically(tween(380, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(200)) + slideOutVertically(tween(240)) { it / 4 },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 110.dp),
        ) {
            MovieEndCard(
                sequel = endSequel,
                similar = endSimilar,
                focus = endFocus,
                onPlay = { m -> onPlayTitle?.invoke(m) },
                onOpen = { m -> onOpenTitle?.invoke(m) },
                onClose = { endCancelled = true },
            )
        }

        if (aspectLabel) {
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 36.dp).liquidGlass(RoundedCornerShape(50), baseAlpha = 0.85f)
                    .padding(horizontal = 24.dp, vertical = 10.dp),
            ) {
                Text("Obraz: ${Prefs.aspect.label}", style = Typo.Headline)
            }
        }

        if (buffering && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(96.dp).liquidGlass(CircleShape, baseAlpha = 0.75f), contentAlignment = Alignment.Center) {
                    Spinner(size = 44.dp)
                }
            }
        }

        if (error != null) {
            Box(Modifier.fillMaxSize().background(Ink.Scrim), contentAlignment = Alignment.Center) {
                Panel(Modifier.width(640.dp)) {
                    Text("Nie można odtworzyć źródła", style = Typo.Headline)
                    Spacer(Modifier.height(8.dp))
                    Text(describeError(error!!), style = Typo.Body)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOf(source.provider, source.host).filter { it.isNotBlank() }.joinToString("  ·  "),
                        style = Typo.Caption,
                    )
                    Spacer(Modifier.height(24.dp))
                    Row {
                        TvButton("Wróć do źródeł", onBack, Modifier.focusRequester(errorFocus), kind = ButtonKind.Primary)
                        Spacer(Modifier.width(12.dp))
                        TvButton("Spróbuj ponownie", { attempt++ })
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlsOverlay(
    heading: String,
    source: StreamSource,
    position: Long,
    duration: Long,
    buffered: Long,
    playing: Boolean,
    ended: Boolean,
    textTracks: List<TextOption>,
    onSubtitles: () -> Unit,
    clock: String,
    endsAt: String?,
    seeking: Boolean,
    /** What is playing: its logo replaces the text title; series also get "Sezon · Odcinek". */
    info: PlaybackInfo? = null,
) {
    Box(Modifier.fillMaxSize()) {
        // top: what is playing
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                .padding(start = 56.dp, end = 56.dp, top = 32.dp, bottom = 48.dp),
        ) {
            if (info != null) {
                TitleLogo(info.movie, Typo.Headline, maxLines = 1, maxWidth = 360.dp, maxHeight = 72.dp)
                if (info.movie.isTv && info.season != null && info.episode != null) {
                    Spacer(Modifier.height(4.dp))
                    Text("Sezon ${info.season}  ·  Odcinek ${info.episode}", style = Typo.Label.copy(color = Ink.TextSecondary))
                }
            } else {
                Text(heading, style = Typo.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (source.quality.isNotBlank()) GlassTag(source.quality, accent = Ink.Accent)
                if (audioLabel(source).isNotBlank()) GlassTag(audioLabel(source), accent = Ink.Success)
                val where = listOf(source.provider, source.host).filter { it.isNotBlank() }.joinToString(" · ")
                if (where.isNotBlank()) Text(where, style = Typo.Caption, modifier = Modifier.align(Alignment.CenterVertically))
            }
        }

        // top right: subtitles button (D-pad: Down cycles tracks -> off)
        if (textTracks.isNotEmpty()) {
            val cur = textTracks.firstOrNull { it.selected }
            Box(
                Modifier.align(Alignment.TopEnd).padding(top = 28.dp, end = 56.dp)
                    .liquidGlass(RoundedCornerShape(50), baseAlpha = 0.8f)
                    .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onSubtitles)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text("▼  Napisy: ${cur?.label ?: "wyłączone"}", style = Typo.Label)
            }
        }

        // centre: the target time while an arrow is held (big, so the speed-up is visible), else paused / ended
        if (seeking) {
            Box(
                Modifier.align(Alignment.Center).liquidGlass(RoundedCornerShape(50), baseAlpha = 0.8f)
                    .padding(horizontal = 28.dp, vertical = 14.dp),
            ) {
                Text(fmt(position), style = Typo.LargeTitle.copy(color = Ink.Accent))
            }
        } else if (!playing) {
            Box(Modifier.align(Alignment.Center).size(96.dp).liquidGlass(CircleShape, baseAlpha = 0.75f), contentAlignment = Alignment.Center) {
                PlayPauseGlyph(playing = false, size = 40.dp, modifier = Modifier.padding(start = 4.dp))
            }
        }

        // bottom: progress + hints
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(start = 56.dp, end = 56.dp, top = 56.dp, bottom = 36.dp),
        ) {
            val total = duration.coerceAtLeast(1)
            val played = (position.toFloat() / total).coerceIn(0f, 1f)
            val buf = (buffered.toFloat() / total).coerceIn(0f, 1f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlayPauseGlyph(playing = playing && !ended, size = 22.dp)
                Spacer(Modifier.width(16.dp))
                Text(fmt(position), style = if (seeking) Typo.Label.copy(color = Ink.Accent) else Typo.Label, modifier = Modifier.width(72.dp))
                // the same orange gradient as the "Kontynuuj oglądanie" progress, on a faint track
                Box(Modifier.weight(1f).height(18.dp), contentAlignment = Alignment.CenterStart) {
                    Box(Modifier.fillMaxWidth().height(6.dp).background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(3.dp)))
                    Box(Modifier.fillMaxWidth(buf).height(6.dp).background(Color.White.copy(alpha = 0.28f), RoundedCornerShape(3.dp)))
                    Box(Modifier.fillMaxWidth(played).height(18.dp), contentAlignment = Alignment.CenterEnd) {
                        Box(
                            Modifier.fillMaxWidth().height(6.dp).align(Alignment.Center)
                                .background(Brush.horizontalGradient(listOf(Ink.AccentSoft, Ink.Accent, Ink.AccentDeep)), RoundedCornerShape(3.dp)),
                        )
                        Box(Modifier.size(16.dp).background(Color.White, CircleShape))
                    }
                }
                Text(
                    if (duration > 0) fmt(duration) else "—",
                    style = Typo.Label.copy(color = Ink.TextSecondary),
                    modifier = Modifier.width(88.dp).padding(start = 16.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "◀ ▶  przewijanie (przytrzymaj = szybciej)    OK  pauza    ▲  obraz: ${Prefs.aspect.label}    ▼  napisy    Wstecz  źródła",
                    style = Typo.Caption.copy(color = Ink.TextTertiary),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 38.dp).weight(1f),
                )
                Text(
                    if (endsAt != null) "$clock  ·  koniec o $endsAt" else clock,
                    style = Typo.Label.copy(color = Ink.TextSecondary),
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    }
}

/** One selectable text (subtitle) track. */
private class TextOption(val group: androidx.media3.common.TrackGroup, val label: String, val selected: Boolean)

private fun textOptions(tracks: Tracks): List<TextOption> =
    tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.isSupported }.map { g ->
        val f = g.getTrackFormat(0)
        val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }
            ?.let { java.util.Locale.forLanguageTag(it).getDisplayLanguage(java.util.Locale("pl")).replaceFirstChar(Char::uppercase) }
        TextOption(g.mediaTrackGroup, f.label ?: lang ?: "Napisy", g.isSelected)
    }

/** After a few seconds in pause: the title, the episode, its overview and cast over a dimmed picture. */
@Composable
private fun PauseScreen(info: PlaybackInfo, details: PauseInfo?, positionMs: Long, durationMs: Long) {
    // nothing else recomposes while paused: tick the clock (and "koniec o") by itself
    val now by produceState(java.time.LocalTime.now()) { while (true) { delay(5_000); value = java.time.LocalTime.now() } }
    val clock = PlayerLogic.clock(now)
    val endsAt = PlayerLogic.endsAt(now, positionMs, durationMs)
    Box(
        Modifier.fillMaxSize().background(
            Brush.horizontalGradient(0f to Color(0xF2000000), 0.55f to Color(0xB3000000), 1f to Color(0x40000000)),
        ),
    ) {
        Column(Modifier.align(Alignment.CenterStart).padding(start = 72.dp, end = 72.dp).width(640.dp)) {
            Text("WSTRZYMANO", style = Typo.Overline)
            Spacer(Modifier.height(10.dp))
            TitleLogo(info.movie, Typo.LargeTitle, maxWidth = 460.dp, maxHeight = 130.dp)
            if (info.movie.isTv && info.season != null && info.episode != null) {
                Spacer(Modifier.height(6.dp))
                val name = details?.episodeName?.takeIf { it.isNotBlank() }
                Text(
                    "Sezon ${info.season}, odcinek ${info.episode}" + (name?.let { "  ·  $it" } ?: ""),
                    style = Typo.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            val overview = details?.overview?.takeIf { it.isNotBlank() } ?: info.movie.overview.takeIf { it.isNotBlank() }
            if (overview != null) {
                Spacer(Modifier.height(14.dp))
                Text(overview, style = Typo.BodySecondary, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
            if (!details?.cast.isNullOrEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("Obsada: " + details!!.cast.joinToString(", "), style = Typo.Caption, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(22.dp))
            Text(
                (if (endsAt != null) "$clock  ·  po wznowieniu koniec o $endsAt" else clock) + "      OK  wznów",
                style = Typo.Label.copy(color = Ink.TextSecondary),
            )
        }
    }
}

@OptIn(UnstableApi::class)
private fun AspectMode.resizeMode(): Int = when (this) {
    AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    AspectMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}
