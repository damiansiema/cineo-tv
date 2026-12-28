package com.tvplayer.poc

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Box
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toOkioPath
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.theme.TvPlayerPocTheme

sealed interface Screen {
    /** The main shell: navigation rail + Home / Movies / Series / Search / Providers tabs. */
    data object Shell : Screen
    /** Full-screen Providers (opened from the sources screen); the same screen is also the "Dostawcy" tab. */
    data object Providers : Screen
    /** TorBox management: the user's own account (files, add a link, delete). */
    data object TorBoxFiles : Screen
    /** [memory]: what was started from this screen, so that coming back lands on the right season / episode. */
    data class Details(val movie: Movie, val memory: DetailsMemory = DetailsMemory()) : Screen
    data class Person(val person: CastMember, val memory: PersonMemory = PersonMemory()) : Screen
    /** [holder] keeps results/scroll/focus alive while the user is in the player or in Providers. */
    /** [autoPick]: start the source that played last time for this title, when its provider offers it again. */
    data class Sources(
        val movie: Movie,
        val holder: SourcesHolder,
        val season: Int?,
        val episode: Int?,
        val autoPick: Boolean = false,
    ) : Screen
    /** [info] = what is playing (title / season / episode) for the overlay and the watch history; null when there is no title (no history). */
    data class Player(val source: StreamSource, val info: PlaybackInfo?) : Screen
}

class MainActivity : ComponentActivity() {
    /** A card of the TV home screen's "Play Next" row (cineo://watch/...), handled by the navigation below. */
    private val deepLink = mutableStateOf<Uri?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        deepLink.value = intent.data
    }

    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) deepLink.value = intent?.data
        Media3LogMask.install() // before any player exists: no stream URL / key in Media3's own log lines
        WatchHistory.init(applicationContext.filesDir)
        SourceMemory.init(applicationContext.filesDir)
        MyList.init(applicationContext.filesDir)
        Taste.init(applicationContext.filesDir)
        Prefs.init(applicationContext)
        AppSettings.init(applicationContext)
        Tmdb.initLogoCache(applicationContext)
        Omdb.init(applicationContext)
        TorBox.init(applicationContext)
        Tb7.init(applicationContext)
        CineoAccount.init(applicationContext)
        TorBox.applyPluginRule() // at every start (after both inits): key present = plugin on, no key = off, signed out of Cineo only
        // the Cineo sound, once per cold start: decoded in the background now, played together with the logo
        if (savedInstanceState == null && Prefs.startupSound) StartupSound.prepare(applicationContext)
        SingletonImageLoader.setSafe { ctx ->
            ImageLoader.Builder(ctx)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.client })) }
                .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.20).build() }
                .diskCache { DiskCache.Builder().directory(ctx.cacheDir.resolve("img").toOkioPath()).maxSizeBytes(200L * 1024 * 1024).build() }
                .build()
        }
        // phone / tablet: the touch layout; a TV keeps the TV layout (decided once, see isMobileDevice)
        val mobile = isMobileDevice(this)
        setContent {
            CompositionLocalProvider(LocalMobile provides mobile) {
            TvPlayerPocTheme {
                Surface(modifier = Modifier.fillMaxSize().background(Ink.Base), shape = RectangleShape) {
                    val stack = remember { mutableStateListOf<Screen>(Screen.Shell) }
                    val shell = remember { ShellState() }
                    LaunchedEffect(Unit) { StartupGate.homeReady.await(); Updater.checkOnStart() }
                    // Cineo account: sync the plugin list in the background once the first content is up (quiet when offline)
                    LaunchedEffect(Unit) { StartupGate.homeReady.await(); delay(3000); CineoAccount.autoSync(applicationContext) }
                    LaunchedEffect(Unit) { StartupGate.homeReady.await(); delay(5000); ProviderUpdates.checkIfDue(ProviderPaths(filesDir)); ProviderUpdates.checkNotesIfDue() } // "!" on Settings → Dostawcy
                    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
                    /** Leaving the shell: when we come back, put focus on the element that was focused. */
                    fun push(screen: Screen) { shell.savePositions(); shell.restoreFocus = true; stack.add(screen) }

                    // keep the launcher's "Play Next" row in step with "Kontynuuj oglądanie"
                    LaunchedEffect(Unit) {
                        StartupGate.homeReady.await() // not while the first Home content is still loading / rendering
                        snapshotFlow { WatchHistory.entries }.collectLatest { entries ->
                            delay(1500) // playback saves often: sync once things settle
                            withContext(Dispatchers.IO) { WatchNext.sync(applicationContext, entries) }
                        }
                    }
                    // opened from that row: straight to the title, like a Continue card
                    val link = deepLink.value
                    LaunchedEffect(link) {
                        val (type, id) = WatchNext.parse(link) ?: return@LaunchedEffect
                        deepLink.value = null
                        val e = WatchHistory.entries.firstOrNull { it.mediaType == type && it.tmdbId == id } ?: return@LaunchedEffect
                        while (stack.size > 1) stack.removeAt(stack.lastIndex)
                        if (e.finished) push(Screen.Details(e.toMovie()))
                        else push(Screen.Sources(e.toMovie(), SourcesHolder(), e.season, e.episode, autoPick = true))
                    }

                    AnimatedContent(
                        targetState = stack.last(),
                        transitionSpec = {
                            (fadeIn(tween(220, delayMillis = 60)) + scaleIn(tween(260), initialScale = 0.98f)) togetherWith
                                fadeOut(tween(140))
                        },
                        label = "screens",
                    ) { screen ->
                        when (screen) {
                            Screen.Shell -> if (mobile) {
                                MobileShell(
                                    shell,
                                    onItem = { push(Screen.Details(it)) },
                                    onContinue = { e ->
                                        if (e.finished) push(Screen.Details(e.toMovie()))
                                        else push(Screen.Sources(e.toMovie(), SourcesHolder(), e.season, e.episode, autoPick = true))
                                    },
                                    onProviders = { push(Screen.Providers) },
                                )
                            } else MainShell(
                                shell,
                                onItem = { push(Screen.Details(it)) },
                                // "Kontynuuj oglądanie": straight to the sources of that movie / saved or next episode / sequel;
                                // a finished episode whose successor is not known yet opens the series page instead
                                onContinue = { e ->
                                    if (e.finished) push(Screen.Details(e.toMovie()))
                                    else push(Screen.Sources(e.toMovie(), SourcesHolder(), e.season, e.episode, autoPick = true))
                                },
                                onTorBox = { push(Screen.TorBoxFiles) },
                            )
                            Screen.Providers -> SettingsScreen(onBack = ::pop, onTorBox = { stack.add(Screen.TorBoxFiles) }) // has its own phone layout
                            Screen.TorBoxFiles -> TorBoxScreen(onBack = ::pop, onPlay = { stack.add(Screen.Player(it, null)) })
                            is Screen.Details -> if (mobile && !wideLandscape()) {
                                MobileDetailsScreen(
                                    screen.movie,
                                    onPlay = { m, season, episode -> if (season != null && episode != null) { screen.memory.played = season to episode; screen.memory.playedAt = System.currentTimeMillis() }; stack.add(Screen.Sources(m, SourcesHolder(), season, episode)) },
                                    memory = screen.memory,
                                    onBack = ::pop,
                                    onItem = { stack.add(Screen.Details(it)) },
                                    onPerson = { screen.memory.person = it.id; stack.add(Screen.Person(it)) },
                                )
                            } else Box(Modifier.fillMaxSize()) {
                                // TV, or a tablet held sideways: the wide TV page (on a tablet with a back arrow)
                                DetailsScreen(
                                    screen.movie,
                                    onPlay = { m, season, episode -> if (season != null && episode != null) { screen.memory.played = season to episode; screen.memory.playedAt = System.currentTimeMillis() }; stack.add(Screen.Sources(m, SourcesHolder(), season, episode)) },
                                    memory = screen.memory,
                                    onBack = ::pop,
                                    onItem = { stack.add(Screen.Details(it)) },
                                    onPerson = { screen.memory.person = it.id; stack.add(Screen.Person(it)) },
                                )
                                if (mobile) BackArrowButton(::pop, Modifier.padding(16.dp))
                            }
                            is Screen.Person -> PersonScreen(screen.person, onItem = { stack.add(Screen.Details(it)) }, onBack = ::pop, memory = screen.memory)
                            is Screen.Sources -> {
                                // has its own upright phone layout (no turning, back arrow on top)
                                SourcesScreen(
                                screen.movie,
                                screen.holder,
                                screen.season,
                                screen.episode,
                                onSelect = { stack.add(Screen.Player(it, PlaybackInfo(screen.movie, screen.season, screen.episode))) },
                                onOpenProviders = { stack.add(Screen.Providers) },
                                onBack = ::pop,
                                autoPick = screen.autoPick,
                                )
                            }
                            // the player has its own phone controls (not the scaled TV overlay)
                            is Screen.Player -> {
                                MobileScreenMode(landscape = true, immersive = true)
                                PlayerScreen(
                                screen.source, screen.info, onBack = ::pop,
                                // end of an episode: replace this episode's sources + player with the next one's,
                                // starting the same provider again when it has the episode
                                onNextEpisode = screen.info?.let { info ->
                                    { season: Int, episode: Int ->
                                        pop()
                                        if (stack.lastOrNull() is Screen.Sources) pop()
                                        stack.add(Screen.Sources(info.movie, SourcesHolder(), season, episode, autoPick = true))
                                    }
                                },
                                // end of a movie: the next part (its sources) or a similar title (its page), replacing
                                // this movie's sources + player
                                onPlayTitle = { m ->
                                    pop()
                                    if (stack.lastOrNull() is Screen.Sources) pop()
                                    stack.add(Screen.Sources(m, SourcesHolder(), null, null))
                                },
                                onOpenTitle = { m ->
                                    pop()
                                    if (stack.lastOrNull() is Screen.Sources) pop()
                                    stack.add(Screen.Details(m))
                                },
                                )
                            }
                        }
                    }
                    UpdateDialog()
                }
            }
            }
        }
    }
}
