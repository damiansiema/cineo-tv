package com.tvplayer.poc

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
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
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
    PROVIDERS("Dostawcy", NavIcon.Extensions),
}

/** Floating "dock" island: width collapsed (focus on content) / expanded (focus inside), and its gap from the screen edge. */
val RailCollapsed = 62.dp
val RailExpanded = 196.dp
val RailMargin = 28.dp // TV overscan safe margin
/** Left inset every tab uses so that its content starts right of the (collapsed) island. The expanded island floats OVER the content. */
val ContentStart = RailMargin + RailCollapsed + 22.dp

/** Last focused element key of one tab. */
@Stable
class FocusMemory { var key by mutableStateOf<String?>(null) }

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

    val home = HomeTabState()
    val movies = BrowseState(MediaKind.MOVIE)
    val series = BrowseState(MediaKind.TV)
    val search = SearchState()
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
            withFrameNanos { }
            if (runCatching { fr.requestFocus() }.isSuccess) {
                mem.key = key
                shell.restoreFocus = false
            }
        }
    }
    return this.focusRequester(fr).onFocusChanged { if (it.isFocused || it.hasFocus) mem.key = key }
}

@Composable
fun MainShell(
    shell: ShellState,
    onItem: (Movie) -> Unit,
    onDebug: () -> Unit,
    onContinue: (WatchEntry) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val railRequesters = remember { Tab.entries.associateWith { FocusRequester() } }

    // Back on a tab: first go to the rail; Back on the rail falls through to the system (leaves the app).
    BackHandler(enabled = !shell.railFocused) {
        runCatching { railRequesters.getValue(shell.tab).requestFocus() }
    }
    val enterScope = rememberCoroutineScope()
    /** RIGHT / OK-right on a dock item: move focus into the tab's content and collapse the dock - reliably. */
    fun enterContent(switchedTab: Boolean) {
        shell.pendingEnter = true // covers an entry element that is composed later (tab switch, loading)
        enterScope.launch {
            suspend fun left(): Boolean { withFrameNanos { }; return !shell.railFocused }
            if (switchedTab) { withFrameNanos { }; withFrameNanos { } } // let the new tab compose (and grab focus by itself)
            if (left()) { shell.pendingEnter = false; return@launch }
            // 1) the tab's entry element (hero CTA / selected chip / search field / "Zainstaluj")
            shell.entry.tryFocus()
            if (left()) { shell.pendingEnter = false; return@launch }
            // 2) it is not composed (e.g. hero scrolled out of the lazy list): let the tab bring it back
            shell.enterFallback?.invoke()
            if (left()) { shell.pendingEnter = false; return@launch }
            // 3) anything focusable to the right
            focusManager.moveFocus(FocusDirection.Right)
            if (left()) { shell.pendingEnter = false; return@launch }
            // 4) nothing yet (still loading): the entry element takes focus when it appears
            delay(4000)
            shell.pendingEnter = false
        }
    }

    Box(Modifier.fillMaxSize().background(Ink.Base)) {
        // ---- tab content (full width; each tab insets itself by ContentStart) ----
        val alpha = remember(shell.tab) { Animatable(0f) }
        LaunchedEffect(shell.tab) { alpha.animateTo(1f, tween(220)) }
        Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) {
            when (shell.tab) {
                Tab.HOME -> HomeTab(shell, shell.home, onItem, onContinue)
                Tab.MOVIES -> BrowseTab(shell, shell.movies, "Filmy", onItem)
                Tab.SERIES -> BrowseTab(shell, shell.series, "Seriale", onItem)
                Tab.SEARCH -> SearchTab(shell, shell.search, onItem)
                Tab.PROVIDERS -> ProvidersScreen(
                    onBack = null,
                    entryRequester = shell.entry,
                    startPadding = ContentStart,
                    onDebug = onDebug,
                    autoFocus = shell.restoreFocus, // e.g. coming back from the Debug screen
                    onAutoFocused = { shell.restoreFocus = false },
                )
            }
        }
        // ---- left-edge vignette under the island: faint at rest, stronger and wider while it is expanded.
        //      The content below is full-bleed (hero / posters run under the island) and is never resized. ----
        val scrimStrength by animateFloatAsState(if (shell.railFocused) 1f else 0.62f, tween(220), label = "railScrim")
        val scrimWidth by animateDpAsState(if (shell.railFocused) 360.dp else 150.dp, tween(220), label = "railScrimW")
        Box(
            Modifier.align(Alignment.CenterStart).fillMaxHeight().width(scrimWidth)
                .graphicsLayer { this.alpha = scrimStrength }
                .background(Brush.horizontalGradient(0f to HeroInk.copy(alpha = 0.72f), 0.55f to HeroInk.copy(alpha = 0.32f), 1f to Color.Transparent)),
        )
        // ---- floating navigation island (overlays the content when expanded) ----
        NavRail(shell, railRequesters, onEnterContent = { enterContent(it) }, modifier = Modifier.align(Alignment.CenterStart))
        // ---- start screen: flat #0D0F14 + the "C" mark, no text, no spinner; fades out once the catalogue is ready ----
        LaunchedEffect(shell.home.rows, shell.home.error) {
            if (shell.home.rows != null || shell.home.error != null) shell.splash = false
        }
        AnimatedVisibility(visible = shell.splash, enter = androidx.compose.animation.EnterTransition.None, exit = fadeOut(tween(350))) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0D0F14)), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(com.tvplayer.poc.R.drawable.ic_cineo_logo),
                    contentDescription = null,
                    modifier = Modifier.size(104.dp),
                )
            }
        }
    }
}

private val IslandShape = RoundedCornerShape(26.dp)
private val IslandFill = Color(0xFF14161D)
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
        RailItem(Tab.PROVIDERS, shell, expanded, requesters.getValue(Tab.PROVIDERS), onFocus = focusCb(Tab.PROVIDERS), onEnterContent)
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
        focusedFill = Color.White,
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
