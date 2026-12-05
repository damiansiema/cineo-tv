package com.tvplayer.poc

import android.os.Bundle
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
    data class Details(val movie: Movie) : Screen
    /** [holder] keeps results/scroll/focus alive while the user is in the player or in Providers. */
    data class Sources(val movie: Movie, val holder: SourcesHolder, val season: Int?, val episode: Int?) : Screen
    /** [info] = what is playing (title / season / episode) for the overlay and the watch history; null when there is no title (no history). */
    data class Player(val source: StreamSource, val info: PlaybackInfo?) : Screen
}

class MainActivity : ComponentActivity() {
    @OptIn(ExperimentalTvMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchHistory.init(applicationContext.filesDir)
        SingletonImageLoader.setSafe { ctx ->
            ImageLoader.Builder(ctx)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.client })) }
                .memoryCache { MemoryCache.Builder().maxSizePercent(ctx, 0.20).build() }
                .diskCache { DiskCache.Builder().directory(ctx.cacheDir.resolve("img").toOkioPath()).maxSizeBytes(200L * 1024 * 1024).build() }
                .build()
        }
        setContent {
            TvPlayerPocTheme {
                Surface(modifier = Modifier.fillMaxSize().background(Ink.Base), shape = RectangleShape) {
                    val stack = remember { mutableStateListOf<Screen>(Screen.Shell) }
                    val shell = remember { ShellState() }
                    LaunchedEffect(Unit) { Updater.checkOnStart() }
                    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
                    /** Leaving the shell: when we come back, put focus on the element that was focused. */
                    fun push(screen: Screen) { shell.restoreFocus = true; stack.add(screen) }

                    AnimatedContent(
                        targetState = stack.last(),
                        transitionSpec = {
                            (fadeIn(tween(220, delayMillis = 60)) + scaleIn(tween(260), initialScale = 0.98f)) togetherWith
                                fadeOut(tween(140))
                        },
                        label = "screens",
                    ) { screen ->
                        when (screen) {
                            Screen.Shell -> MainShell(
                                shell,
                                onItem = { push(Screen.Details(it)) },
                                // "Kontynuuj oglądanie": straight to the sources of that movie / saved or next episode / sequel;
                                // a finished episode whose successor is not known yet opens the series page instead
                                onContinue = { e ->
                                    if (e.finished) push(Screen.Details(e.toMovie()))
                                    else push(Screen.Sources(e.toMovie(), SourcesHolder(), e.season, e.episode))
                                },
                            )
                            Screen.Providers -> ProvidersScreen(onBack = ::pop)
                            is Screen.Details -> DetailsScreen(
                                screen.movie,
                                onPlay = { m, season, episode -> stack.add(Screen.Sources(m, SourcesHolder(), season, episode)) },
                                onBack = ::pop,
                            )
                            is Screen.Sources -> SourcesScreen(
                                screen.movie,
                                screen.holder,
                                screen.season,
                                screen.episode,
                                onSelect = { stack.add(Screen.Player(it, PlaybackInfo(screen.movie, screen.season, screen.episode))) },
                                onOpenProviders = { stack.add(Screen.Providers) },
                                onBack = ::pop,
                            )
                            is Screen.Player -> PlayerScreen(screen.source, screen.info, onBack = ::pop)
                        }
                    }
                    UpdateDialog()
                }
            }
        }
    }
}
