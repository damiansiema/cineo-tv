package com.tvplayer.poc

import android.util.Log

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import com.tvplayer.poc.ui.HeroInk
import com.tvplayer.poc.ui.liquidGlass
import com.tvplayer.poc.ui.LiquidPill
import com.tvplayer.poc.ui.GlassBase
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.BrandBrushVertical
import com.tvplayer.poc.ui.CineoLogo
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.NavIcon
import com.tvplayer.poc.ui.NavIconView
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.delay

enum class Tab(val label: String, val icon: NavIcon) {
    HOME("Strona Główna", NavIcon.Home),
    MOVIES("Filmy", NavIcon.Film),
    SERIES("Seriale", NavIcon.Tv),
    SEARCH("Wyszukiwanie", NavIcon.Search),
    SETTINGS("Ustawienia", NavIcon.Sliders),
}

/** Floating "dock" island: width collapsed (focus on content) / expanded (focus inside), and its gap from the screen edge. */
val RailCollapsed = 62.dp
val RailExpanded = 196.dp
val RailMargin = 28.dp // TV overscan safe margin
/** Settings → Wygląd → "Górna": the navigation is an island on top of the screen instead of the side dock. */
val navTop: Boolean get() = AppSettings.navPosition == NavPosition.TOP
/** Top island: its gap from the top edge (TV safe area) and its height when collapsed (focus on the content). */
val IslandTopInset = TopNavDimens.islandTop
val IslandCollapsedHeight = TopNavDimens.islandHeight
/**
 * Left inset every tab uses so that its content starts right of the (collapsed) side island; with the top island the
 * content takes the full width (only the TV safe margin). The expanded island floats OVER the content.
 */
val ContentStart: Dp get() = if (navTop) TopNavDimens.contentStart else RailMargin + RailCollapsed + 22.dp
/** Top inset of the content: below the collapsed top island; 0 with the side dock (each tab keeps its own top spacing). */
val ContentTop: Dp get() = if (navTop) TopNavDimens.contentTop else 0.dp

/**
 * Where one tab was left: the key of the element focused last and the scroll positions (index + offset) of its lists,
 * rows and grids. Saved when the tab is left (a title opened, focus to the navigation), put back once the element
 * has the focus again ([rememberFocus]), so the screen looks exactly as it was.
 */
@Stable
class FocusMemory {
    var key by mutableStateOf<String?>(null)
    private val lists = LinkedHashMap<String, androidx.compose.foundation.lazy.LazyListState>()
    private val grids = LinkedHashMap<String, androidx.compose.foundation.lazy.grid.LazyGridState>()
    private val saved = HashMap<String, Pair<Int, Int>>()

    fun track(name: String, state: androidx.compose.foundation.lazy.LazyListState) { lists[name] = state }
    fun track(name: String, state: androidx.compose.foundation.lazy.grid.LazyGridState) { grids[name] = state }

    fun savePositions() {
        saved.clear()
        lists.forEach { (n, s) -> saved["l:$n"] = s.firstVisibleItemIndex to s.firstVisibleItemScrollOffset }
        grids.forEach { (n, s) -> saved["g:$n"] = s.firstVisibleItemIndex to s.firstVisibleItemScrollOffset }
    }

    /** Undoes what bringing the restored element into view moved (one-shot). */
    suspend fun restorePositions() {
        if (saved.isEmpty()) return
        val copy = HashMap(saved).also { saved.clear() }
        // bringing the focused element into view starts a frame or two later: let it start and finish first
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        repeat(30) {
            if (lists.values.none { it.isScrollInProgress } && grids.values.none { it.isScrollInProgress }) return@repeat
            androidx.compose.runtime.withFrameNanos { }
        }
        lists.forEach { (n, s) ->
            val (i, o) = copy["l:$n"] ?: return@forEach
            if (s.firstVisibleItemIndex != i || s.firstVisibleItemScrollOffset != o) s.scrollToItem(i, o)
        }
        grids.forEach { (n, s) ->
            val (i, o) = copy["g:$n"] ?: return@forEach
            if (s.firstVisibleItemIndex != i || s.firstVisibleItemScrollOffset != o) s.scrollToItem(i, o)
        }
    }
}

/** How many frames [rememberFocus] keeps trying to put the focus back on the remembered element. */
private const val RESTORE_FRAMES = 8

/**
 * Everything that must survive opening Details/Sources/Player and coming back: the selected tab, each tab's data,
 * scroll positions and last focused element.
 */
@Stable
class ShellState {
    /** Start screen is shown until the first catalogue load finishes (or fails); one-shot. */
    var splash by mutableStateOf(true)
    var tab by mutableStateOf(Tab.HOME)
    var railFocused by mutableStateOf(false)
    /** True when the next composed element that was focused last (or the tab's default element) should grab focus. */
    var restoreFocus by mutableStateOf(true)
    /** Attached to the tab's primary first element (chip bar / hero CTA / search field / Zainstaluj). */
    val entry = FocusRequester()
    /**
     * Set when the user pressed RIGHT on the dock but the tab's entry element is not on screen yet (tab just switched,
     * catalogue still loading, ...): the entry element grabs focus as soon as it is composed (see [rememberFocus]).
     */
    var pendingEnter = false
    /** Registered by the active tab: brings its entry element back into composition (e.g. scrolls the list to the top). */
    var enterFallback: (suspend () -> Unit)? = null
    /** Top island: the element focused last in the content (and its tab), for ▼ from the island. */
    var lastFocus: Pair<Tab, FocusRequester>? = null
    /** Top island: the tab whose content had the focus last. */
    var contentTab: Tab? = null

    /** Entering a tab from the navigation: its last focused element takes the focus back (see [rememberFocus]). */
    var restoreTick by mutableIntStateOf(0)
    var restoreOnEnter = false

    val home = HomeTabState()
    val movies = BrowseState(MediaKind.MOVIE)
    val series = BrowseState(MediaKind.TV)
    val search = SearchState()

    fun memoryOf(t: Tab): FocusMemory? = when (t) {
        Tab.HOME -> home.focus
        Tab.MOVIES -> movies.focus
        Tab.SERIES -> series.focus
        Tab.SEARCH -> search.focus
        else -> null
    }

    /** The current tab is left (a title opened, focus to the navigation): remember its scroll positions. */
    fun savePositions() { memoryOf(tab)?.savePositions() }
}

/** requestFocus() that reports failure instead of throwing when the requester is not attached (item not composed). */
fun FocusRequester.tryFocus(): Boolean = try {
    val r: Any? = requestFocus()
    r != false
} catch (e: Exception) {
    false
}

/**
 * Remembers focus in [mem] and, when [ShellState.restoreFocus] is pending, gives focus back to the element that had it
 * (or to the one marked [default] when nothing was focused yet). [requester] lets the tab's entry element reuse
 * [ShellState.entry].
 */
@Composable
fun Modifier.rememberFocus(
    shell: ShellState,
    mem: FocusMemory,
    key: String,
    default: Boolean = false,
    requester: FocusRequester? = null,
): Modifier {
    val fr = requester ?: remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (requester === shell.entry && shell.pendingEnter && shell.railFocused) {
            // RIGHT was pressed on the dock while this entry element did not exist yet
            withFrameNanos { }
            if (fr.tryFocus()) {
                mem.key = key
                shell.pendingEnter = false
                shell.restoreFocus = false
                return@LaunchedEffect
            }
        }
        if (shell.restoreFocus && (mem.key == key || (mem.key == null && default))) {
            // coming back (Details, "Podobne", player...): the element may need a few frames to be laid out again
            // (lazy grid / row restoring its scroll); try for several frames instead of giving up after one
            for (attempt in 1..RESTORE_FRAMES) {
                withFrameNanos { }
                if (!shell.restoreFocus) return@LaunchedEffect // someone else took the focus meanwhile
                if (fr.tryFocus()) {
                    mem.key = key
                    shell.restoreFocus = false
                    if (attempt > 1) Log.d(PythonBridge.TAG, "Focus restore: $key after $attempt frames")
                    withFrameNanos { }
                    mem.restorePositions()
                    return@LaunchedEffect
                }
            }
            Log.w(PythonBridge.TAG, "Focus restore failed: $key")
        }
    }
    // entering the tab from the navigation (dock / island): back to this element when it was the last one focused
    val tick = shell.restoreTick
    LaunchedEffect(tick) {
        if (tick == 0 || !shell.restoreOnEnter || mem.key != key) return@LaunchedEffect
        for (attempt in 1..RESTORE_FRAMES) {
            withFrameNanos { }
            if (!shell.restoreOnEnter) return@LaunchedEffect
            if (fr.tryFocus()) {
                shell.restoreOnEnter = false
                withFrameNanos { }
                mem.restorePositions()
                return@LaunchedEffect
            }
        }
    }
    return this.focusRequester(fr).onFocusChanged {
        if (it.isFocused || it.hasFocus) mem.key = key
    }
}

@Composable
fun MainShell(
    shell: ShellState,
    onItem: (Movie) -> Unit,
    onContinue: (WatchEntry) -> Unit,
    onTorBox: () -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val railRequesters = remember { Tab.entries.associateWith { FocusRequester() } }

    // Back on a tab: first go to the rail; Back on the rail would leave the app: ask first ("Wyjść z Cineo?")
    BackHandler(enabled = !shell.railFocused) {
        runCatching { railRequesters.getValue(shell.tab).requestFocus() }
    }
    var askExit by remember { mutableStateOf(false) }
    BackHandler(enabled = shell.railFocused && !askExit) { askExit = true }
    // focus went to the navigation: remember where the tab was (it may be switched next)
    LaunchedEffect(shell.railFocused) { if (shell.railFocused) shell.savePositions() }
    if (askExit) ExitConfirmDialog(onStay = { askExit = false })
    val enterScope = rememberCoroutineScope()
    /** RIGHT / OK-right on a dock item: move focus into the tab's content and collapse the dock - reliably. */
    fun enterContent(switchedTab: Boolean, direction: FocusDirection = FocusDirection.Right) {
        shell.pendingEnter = true // covers an entry element that is composed later (tab switch, loading)
        enterScope.launch {
            suspend fun left(): Boolean { withFrameNanos { }; return !shell.railFocused }
            if (switchedTab) { withFrameNanos { }; withFrameNanos { } } // let the new tab compose (and grab focus by itself)
            if (left()) { shell.pendingEnter = false; return@launch }
            // 0) the element focused last in this tab (with its scroll positions), when there is one
            if (shell.memoryOf(shell.tab)?.key != null) {
                shell.restoreOnEnter = true
                shell.restoreTick++
                repeat(RESTORE_FRAMES + 2) {
                    withFrameNanos { }
                    if (!shell.railFocused) { shell.restoreOnEnter = false; shell.pendingEnter = false; return@launch }
                }
                shell.restoreOnEnter = false
            }
            // 1) the tab's entry element (hero CTA / selected chip / search field / "Zainstaluj")
            shell.entry.tryFocus()
            if (left()) { shell.pendingEnter = false; return@launch }
            // 2) it is not composed (e.g. hero scrolled out of the lazy list): let the tab bring it back
            shell.enterFallback?.invoke()
            if (left()) { shell.pendingEnter = false; return@launch }
            // the list may need a few frames to lay the entry element out after scrolling: keep trying briefly
            repeat(8) {
                withFrameNanos { }
                if (!shell.railFocused) { shell.pendingEnter = false; return@launch }
                shell.entry.tryFocus()
            }
            if (left()) { shell.pendingEnter = false; return@launch }
            // 3) anything focusable to the right (below the top island)
            focusManager.moveFocus(direction)
            if (left()) { shell.pendingEnter = false; return@launch }
            // 4) nothing yet (still loading): the entry element takes focus when it appears
            delay(4000)
            shell.pendingEnter = false
        }
    }

    val splash = remember { SplashAnim(played = !shell.splash) }
    // the catalogue starts loading at once, under the start screen
    LaunchedEffect(Unit) { if (shell.home.rows == null && shell.home.error == null) shell.home.load() }
    // the start sound lasts as long as the logo: it fades out when the start screen goes away
    LaunchedEffect(shell.splash) { if (!shell.splash) StartupSound.fadeOut() }
    LaunchedEffect(Unit) {
        withFrameNanos { }; withFrameNanos { } // start the animation on a settled frame
        if (!splash.done) StartupSound.play() // the sound starts with the logo, not before it
        splash.play()
        PythonRuntime.startNow() // only now: nothing heavy competes with the logo animation
        splash.breathe { shell.splash } // Home not ready yet: keep the mark alive, only while the start screen is up
    }
    // Home is built only once the animation has played (nothing heavy runs on the main thread while it plays)
    val contentReady = splash.done
    LaunchedEffect(contentReady, shell.home.rows, shell.home.error) {
        if (!shell.splash || !contentReady) return@LaunchedEffect
        if (shell.home.rows == null && shell.home.error == null) return@LaunchedEffect
        repeat(3) { withFrameNanos { } } // let Home compose and draw its first frames under the start screen
        shell.splash = false
    }
    /** ▼ on the top island: back to the element focused last in this tab; the tab's entry element after a tab switch. */
    fun downFromIsland(t: Tab) {
        val switched = shell.tab != t
        shell.tab = t; shell.restoreFocus = false
        val last = shell.lastFocus
        if (switched || shell.contentTab != t || last == null || last.first != t) { enterContent(true, FocusDirection.Down); return }
        enterScope.launch {
            withFrameNanos { } // not inside the key event
            if (last.second.tryFocus()) { withFrameNanos { }; if (!shell.railFocused) return@launch }
            enterContent(false, FocusDirection.Down) // the element is gone (scrolled away, panel changed): the tab's entry
        }
    }
    /** Top island: the content's focusable elements report themselves (see [com.tvplayer.poc.ui.reportFocus]). */
    val reportFocus: (FocusRequester) -> Unit = remember { { fr -> shell.lastFocus = shell.tab to fr } }
    val top = navTop
    Box(Modifier.fillMaxSize().background(Ink.Base)) {
        // ---- tab content (full width; each tab insets itself by ContentStart / ContentTop) ----
        val alpha = remember(shell.tab) { Animatable(0f) }
        LaunchedEffect(shell.tab) { alpha.animateTo(1f, tween(220)) }
        if (contentReady) Box(
            Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }
                .onFocusChanged { if (it.hasFocus) shell.contentTab = shell.tab },
        ) {
          androidx.compose.runtime.CompositionLocalProvider(
              com.tvplayer.poc.ui.LocalFocusReport provides if (top) reportFocus else null,
          ) {
            when (shell.tab) {
                Tab.HOME -> HomeTab(shell, shell.home, onItem, onContinue)
                Tab.MOVIES -> BrowseTab(shell, shell.movies, "Filmy", onItem)
                Tab.SERIES -> BrowseTab(shell, shell.series, "Seriale", onItem)
                Tab.SEARCH -> SearchTab(shell, shell.search, onItem)
                Tab.SETTINGS -> SettingsScreen(
                    onBack = null,
                    entryRequester = shell.entry,
                    startPadding = ContentStart,
                    topPadding = if (top) ContentTop else null,
                    autoFocus = shell.restoreFocus, // e.g. coming back from Details / Sources / Player
                    onAutoFocused = { shell.restoreFocus = false },
                    onTorBox = onTorBox,
                )
            }
          }
        }
        // ---- left-edge vignette under the island: faint at rest, stronger and wider while it is expanded.
        //      The content below is full-bleed (hero / posters run under the island) and is never resized. ----
        if (top) {
            // ---- a band of the page background behind the island: content scrolled up (Home with the banner) hides under
            //      it instead of showing through; at the very top (banner) the island stays see-through on the picture ----
            val band = islandBandVisible(shell)
            val bandAlpha by animateFloatAsState(if (band) 1f else 0f, tween(180), label = "islandBand")
            Box(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .height(IslandTopInset + IslandCollapsedHeight + TopNavDimens.bandFade)
                    .graphicsLayer { this.alpha = bandAlpha }
                    .background(Brush.verticalGradient(
                        0f to Ink.Base,
                        TopNavDimens.bandSolidFraction to Ink.Base,
                        1f to Color.Transparent,
                    )),
            )
            // ---- top island (overlays the content when expanded; the content is inset below the collapsed island) ----
            TopIsland(shell, railRequesters, onDown = { downFromIsland(it) }, opaque = band, modifier = Modifier.align(Alignment.TopCenter))
            IslandClock(Modifier.align(Alignment.TopEnd).padding(top = IslandTopInset, end = 48.dp).height(IslandCollapsedHeight))
        } else {
        val scrimStrength by animateFloatAsState(if (shell.railFocused) 1f else 0.62f, tween(220), label = "railScrim")
        val scrimWidth by animateDpAsState(if (shell.railFocused) 360.dp else 150.dp, tween(220), label = "railScrimW")
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxHeight().width(scrimWidth)
                .graphicsLayer { this.alpha = scrimStrength }
                .background(Brush.horizontalGradient(0f to HeroInk.copy(alpha = 0.72f), 0.55f to HeroInk.copy(alpha = 0.32f), 1f to Color.Transparent)),
        )
        // ---- floating navigation island (overlays the content when expanded) ----
        NavRail(shell, railRequesters, onEnterContent = { enterContent(it) }, modifier = Modifier.align(Alignment.CenterStart))
        }
        // ---- start screen: flat #0D0F14 + the "C" mark, no text, no spinner; fades out once the catalogue is ready ----
        // ---- start screen ----
        // The animation must not compete with building Home: the catalogue loads (network, background threads) while
        // it plays, but Home is composed only after it (see `contentReady` above), still hidden under the start
        // screen, which then fades out with a slight zoom.
        AnimatedVisibility(
            visible = shell.splash,
            enter = androidx.compose.animation.EnterTransition.None,
            exit = fadeOut(tween(SPLASH_FADE_MS)) + androidx.compose.animation.scaleOut(tween(SPLASH_FADE_MS), targetScale = 1.08f),
        ) {
            Box(Modifier.fillMaxSize().background(Ink.Base), contentAlignment = Alignment.Center) {
                // two thin orange rings ripple out from behind the mark and fade (the mark itself is never altered)
                val ringColor = com.tvplayer.poc.ui.Ink.Accent
                androidx.compose.foundation.Canvas(Modifier.size(420.dp)) {
                    val base = 56.dp.toPx()
                    for (ring in listOf(splash.ring1.value, splash.ring2.value)) {
                        if (ring <= 0f || ring >= 1f) continue
                        drawCircle(
                            ringColor.copy(alpha = (1f - ring) * 0.55f),
                            radius = base + ring * (size.minDimension / 2f - base),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx() * (1f - ring * 0.6f)),
                        )
                    }
                }
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(com.tvplayer.poc.R.drawable.ic_cineo_logo),
                    contentDescription = null,
                    modifier = Modifier.size(104.dp).graphicsLayer {
                        val p = splash.mark.value
                        this.alpha = p.coerceIn(0f, 1f)
                        val s = (0.6f + 0.4f * p) * splash.breath.value
                        scaleX = s; scaleY = s
                    },
                )
            }
        }
    }
}

private const val SPLASH_RING1_DELAY_MS = 250L
private const val SPLASH_RING2_DELAY_MS = 520L
private const val SPLASH_RING_MS = 900
private const val SPLASH_FADE_MS = 420

/**
 * The start screen's animation: the mark grows in with a soft spring, two rings ripple out from behind it, then it
 * breathes gently until Home is ready. Only transforms of the unchanged logo image (no new artwork).
 */
@androidx.compose.runtime.Stable
class SplashAnim(played: Boolean) {
    val mark = androidx.compose.animation.core.Animatable(if (played) 1f else 0f)
    val ring1 = androidx.compose.animation.core.Animatable(if (played) 1f else 0f)
    val ring2 = androidx.compose.animation.core.Animatable(if (played) 1f else 0f)
    val breath = androidx.compose.animation.core.Animatable(1f)
    var done by mutableStateOf(played)

    suspend fun play() {
        if (done) return
        coroutineScope {
            launch { mark.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.62f, stiffness = 160f)) }
            launch {
                delay(SPLASH_RING1_DELAY_MS)
                ring1.animateTo(1f, tween(SPLASH_RING_MS, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
            }
            launch {
                delay(SPLASH_RING2_DELAY_MS)
                ring2.animateTo(1f, tween(SPLASH_RING_MS, easing = androidx.compose.animation.core.LinearOutSlowInEasing))
            }
        }
        done = true
    }

    /** While Home is still loading after the intro: a slow, small pulse of the mark. */
    suspend fun breathe(whileShown: () -> Boolean) {
        while (whileShown()) {
            breath.animateTo(1.05f, tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            breath.animateTo(1f, tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
}

private val IslandShape = RoundedCornerShape(26.dp)
private val IslandFill: Color get() = Ink.Surface
private val ItemHeight = 42.dp
private val IconSize = 22.dp

@OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun NavRail(
    shell: ShellState,
    requesters: Map<Tab, FocusRequester>,
    onEnterContent: (switchedTab: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val expanded = shell.railFocused
    val width by animateDpAsState(if (expanded) RailExpanded else RailCollapsed, tween(220), label = "railWidth")
    var focusedTab by remember { mutableStateOf<Tab?>(null) }
    // Selecting while moving along the island (debounced), like the tvOS tab bar; OK selects immediately.
    LaunchedEffect(focusedTab) {
        val t = focusedTab ?: return@LaunchedEffect
        if (t != shell.tab) { delay(280); shell.restoreFocus = false; shell.tab = t } // a tab switch must not steal focus from the island
    }
    fun focusCb(t: Tab): (Boolean) -> Unit = { f -> focusedTab = if (f) t else if (focusedTab == t) null else focusedTab }

    // The island hugs its content (wrap height), is vertically centred and detached from the edge.
    Column(
        modifier
            .padding(start = RailMargin)
            .width(width)
            .clip(IslandShape)
            .background(IslandFill) // flat, opaque #14161D - no blur, no shadow, no gradients
            .border(1.dp, Color.White.copy(alpha = 0.10f), IslandShape)
            .padding(12.dp)
            .onFocusChanged { shell.railFocused = it.hasFocus }
            .focusProperties { enter = { requesters.getValue(shell.tab) } } // always land on the active tab
            .focusGroup(),
    ) {
        // brand: just the "C" mark, centred in the full island width (follows the width animation, no vertical shift)
        Box(Modifier.fillMaxWidth().height(38.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.tvplayer.poc.R.drawable.ic_cineo_logo),
                contentDescription = "Cineo",
                modifier = Modifier.size(30.dp),
            )
        }
        IslandSeparator()
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (t in listOf(Tab.HOME, Tab.MOVIES, Tab.SERIES, Tab.SEARCH)) {
                RailItem(t, shell, expanded, requesters.getValue(t), onFocus = focusCb(t), onEnterContent)
            }
        }
        IslandSeparator()
        RailItem(Tab.SETTINGS, shell, expanded, requesters.getValue(Tab.SETTINGS), onFocus = focusCb(Tab.SETTINGS), onEnterContent)
    }
}

@Composable
private fun IslandSeparator() {
    Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(Color(0x14FFFFFF)))
}

@Composable
private fun RailItem(
    tab: Tab,
    shell: ShellState,
    expanded: Boolean,
    requester: FocusRequester,
    onFocus: (Boolean) -> Unit,
    onEnterContent: (switchedTab: Boolean) -> Unit,
) {
    val active = shell.tab == tab
    // Rest: no background. Active tab (focus elsewhere): only a faint matte tint (white 8%, no rim).
    // Focused: flat white pill with dark icon/text - no glow, no shadow, so no light bleeds onto the neighbours.
    LiquidPill(
        onClick = { shell.tab = tab; shell.restoreFocus = false },
        modifier = Modifier
            .fillMaxWidth()
            .height(ItemHeight)
            .focusRequester(requester)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                    val switched = shell.tab != tab
                    shell.tab = tab; shell.restoreFocus = false; onEnterContent(switched); true
                } else false
            },
        shape = RoundedCornerShape(15.dp),
        selected = active,
        restFill = Color.Transparent,
        selectedFill = Color.White.copy(alpha = 0.08f),
        focusedFill = Ink.FocusFill,
        focusedContent = Ink.OnFocus,
        restContent = Ink.TextSecondary,
        selectedContent = Color.White,
        restRim = 0f,
        selectedRim = 0f,
        focusedRim = 0f,
        focusedScale = 1.02f,
        // icon keeps its x position while the island grows: (38dp inner width - 22dp icon) / 2 = 8dp
        contentPadding = PaddingValues(start = 8.dp, end = 10.dp),
        fillContent = true,
        onFocusChange = onFocus,
    ) { c ->
        NavIconView(tab.icon, c, size = IconSize)
        AnimatedVisibility(visible = expanded, enter = fadeIn(tween(160, delayMillis = 70)), exit = fadeOut(tween(80))) {
            Text(
                tab.label,
                color = c,
                style = Typo.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// top island (Settings → Wygląd → "Górna")
// ---------------------------------------------------------------------------------------------------------------

private val TopIslandShape = RoundedCornerShape(50)
private const val ISLAND_ANIM_MS = 220

/**
 * The navigation as a pill centred on top of the screen. Expanded (focus inside): icon + label for every item.
 * Collapsed (focus in the content): icons only, smaller. ◀ ▶ move along it (the tab follows like on the side dock,
 * OK selects at once), ▼ goes back to the content. On Home it lies over the banner, so it is a little see-through.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TopIsland(
    shell: ShellState,
    requesters: Map<Tab, FocusRequester>,
    onDown: (Tab) -> Unit,
    /** The background band is behind it: no see-through fill. */
    opaque: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val expanded = shell.railFocused
    var focusedTab by remember { mutableStateOf<Tab?>(null) }
    // the same debounced selection as the side dock
    LaunchedEffect(focusedTab) {
        val t = focusedTab ?: return@LaunchedEffect
        if (t != shell.tab) { delay(280); shell.restoreFocus = false; shell.tab = t }
    }
    fun focusCb(t: Tab): (Boolean) -> Unit = { f -> focusedTab = if (f) t else if (focusedTab == t) null else focusedTab }
    val overHero = shell.tab == Tab.HOME && !opaque
    val fill by androidx.compose.animation.animateColorAsState(
        if (overHero) Ink.Surface.copy(alpha = 0.72f) else Ink.Surface, tween(ISLAND_ANIM_MS), label = "islandFill",
    )
    val gap by animateDpAsState(if (expanded) 4.dp else 2.dp, tween(ISLAND_ANIM_MS), label = "islandGap")
    Row(
        modifier
            .padding(top = IslandTopInset)
            .clip(TopIslandShape)
            .background(fill)
            .border(1.dp, Ink.Border, TopIslandShape)
            .padding(TopNavDimens.islandPadding)
            .onFocusChanged { shell.railFocused = it.hasFocus }
            .focusProperties { enter = { requesters.getValue(shell.tab) } } // always land on the active tab
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        val logo = TopNavDimens.logoSize // fixed: expanding changes only the width
        Box(Modifier.height(TopNavDimens.itemHeight).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(com.tvplayer.poc.R.drawable.ic_cineo_logo),
                contentDescription = "Cineo",
                modifier = Modifier.size(logo),
            )
        }
        IslandDivider()
        for (t in listOf(Tab.HOME, Tab.MOVIES, Tab.SERIES, Tab.SEARCH)) {
            IslandItem(t, shell, expanded, requesters.getValue(t), focusCb(t), onDown)
        }
        IslandDivider()
        IslandItem(Tab.SETTINGS, shell, expanded, requesters.getValue(Tab.SETTINGS), focusCb(Tab.SETTINGS), onDown)
    }
}

@Composable
private fun IslandDivider() {
    Box(Modifier.padding(horizontal = 2.dp).width(1.dp).height(18.dp).background(Ink.Border))
}

@Composable
private fun IslandItem(
    tab: Tab,
    shell: ShellState,
    expanded: Boolean,
    requester: FocusRequester,
    onFocus: (Boolean) -> Unit,
    onDown: (Tab) -> Unit,
) {
    val active = shell.tab == tab
    var focused by remember { mutableStateOf(false) }
    val spec = tween<Color>(150)
    // active: a light pill with dark content; focus: our thin light ring (a 1 dp gap from the pill)
    val pill by androidx.compose.animation.animateColorAsState(
        when { active -> Ink.TextPrimary; focused -> Color.White.copy(alpha = 0.08f); else -> Color.Transparent }, spec, label = "islandPill",
    )
    val content by androidx.compose.animation.animateColorAsState(
        when { active -> Ink.Base; focused -> Ink.TextPrimary; else -> Ink.TextSecondary }, spec, label = "islandContent",
    )
    val ring by androidx.compose.animation.animateColorAsState(if (focused) Ink.TextPrimary else Color.Transparent, spec, label = "islandRing")
    // one height and icon size in both states: only the width animates (horizontal padding + the label)
    val padH by animateDpAsState(
        if (expanded) TopNavDimens.itemPadExpanded else TopNavDimens.itemPadCollapsed, tween(ISLAND_ANIM_MS), label = "islandItemPad",
    )
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        Modifier
            .height(TopNavDimens.itemHeight)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused; onFocus(it.isFocused) }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> { onDown(tab); true }
                    Key.DirectionUp -> true // nothing above the island
                    Key.DirectionLeft -> tab == Tab.HOME // the ends keep the focus (never into the content)
                    Key.DirectionRight -> tab == Tab.SETTINGS
                    else -> false
                }
            }
            .border(2.dp, ring, TopIslandShape)
            .padding(3.dp)
            .background(pill, TopIslandShape)
            .clickable(interactionSource = interaction, indication = null) { shell.tab = tab; shell.restoreFocus = false }
            .padding(horizontal = padH),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavIconView(tab.icon, content, size = TopNavDimens.iconSize)
        androidx.compose.animation.AnimatedVisibility(
            visible = expanded,
            // the label grows out of its icon (revealed from its first letter) and fades with it
            enter = fadeIn(tween(ISLAND_ANIM_MS)) + androidx.compose.animation.expandHorizontally(tween(ISLAND_ANIM_MS), expandFrom = Alignment.Start),
            exit = fadeOut(tween(ISLAND_ANIM_MS)) + androidx.compose.animation.shrinkHorizontally(tween(ISLAND_ANIM_MS), shrinkTowards = Alignment.Start),
        ) {
            Text(
                tab.label,
                color = content,
                style = Typo.Label.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** HH:mm on the right of the top island's line, small and grey; ticks on the minute. */
@Composable
private fun IslandClock(modifier: Modifier = Modifier) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            now = System.currentTimeMillis()
        }
    }
    val text = remember(now / 60_000) { java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(now)) }
    Box(modifier, contentAlignment = Alignment.Center) {
        // a small dark translucent pill + shadow keep it readable over a bright backdrop
        Box(
            Modifier.background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Typo.Label.copy(
                fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Ink.TextPrimary,
                shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 6f),
            ))
        }
    }
}

/** Only where content can scroll up under the island: Home with the banner, once the list has left its top. */
@Composable
private fun islandBandVisible(shell: ShellState): Boolean {
    val home = shell.home
    val scrolled by remember(home) {
        androidx.compose.runtime.derivedStateOf { home.listState.firstVisibleItemIndex > 0 || home.listState.firstVisibleItemScrollOffset > 0 }
    }
    return shell.tab == Tab.HOME && home.hero != null && Prefs.showHero && scrolled
}
