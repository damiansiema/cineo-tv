package com.tvplayer.poc.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch

/**
 * Vertical focus scrolling for a list of rows: the focused card is always placed [top] below the list's top edge
 * (room for its row title), so nothing of the row above peeks in. Moving sideways inside a row keeps the same
 * vertical offset, so the list does not move then.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowsBringIntoView(top: Dp, enabled: Boolean = true, content: @Composable () -> Unit) {
    if (!enabled) { content(); return }
    val density = LocalDensity.current
    val spec = remember(top, density) {
        val lead = with(density) { top.toPx() }
        object : BringIntoViewSpec {
            // a critically damped spring, not a fixed-time tween: with the D-pad held, every new press takes over the
            // current speed instead of restarting from zero, so the list glides instead of jerking
            override val scrollAnimationSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val d = offset - lead
                return if (kotlin.math.abs(d) < 1f) 0f else d
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Predictable horizontal focus scrolling for a LazyRow placed inside [content]: an item that is already fully visible
 * never moves the list; one clipped on the left is aligned to [leading] (off the dock), one clipped on the right
 * is brought in with a [trailing] margin. Applies only to scrollables below it (the parent vertical list keeps its own spec).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RowBringIntoView(leading: Dp, trailing: Dp = 48.dp, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val spec = remember(leading, trailing, density) {
        val lead = with(density) { leading.toPx() }
        val trail = with(density) { trailing.toPx() }
        object : BringIntoViewSpec {
            override val scrollAnimationSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f)
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                offset < lead - 1f -> offset - lead
                offset + size > containerSize - trail + 1f -> (offset + size) - (containerSize - trail)
                else -> 0f
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** No framework focus scrolling for a row below it (the row is moved by a [TileWindow]). */
@OptIn(ExperimentalFoundationApi::class)
private val NoHorizontalBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/**
 * "First out, new in": a row of equal tiles where exactly [visible] whole tiles are on screen and [start] is the first.
 * Focus inside the window never scrolls; focus past an edge moves the window by exactly the missing tiles, flush
 * with the row's left edge, so there is never a cut tile on either side.
 */
class TileWindow(private val list: androidx.compose.foundation.lazy.LazyListState, private val visible: Int) {
    // starts where the list already is (a restored scroll position)
    private var start = list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > 0) 1 else 0

    suspend fun onFocus(index: Int) {
        // the list may have been moved from outside (a position put back): follow it while it is at rest
        if (!list.isScrollInProgress) start = list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > 0) 1 else 0
        val target = windowStart(start, index, visible) ?: return
        start = target
        list.animateScrollToItem(target, 0)
    }
}

/** The new first tile when [index] gets the focus with the window at [start]; null = it is visible, no move. */
fun windowStart(start: Int, index: Int, visible: Int): Int? = when {
    index > start + visible - 1 -> index - visible + 1
    index < start -> index
    else -> null
}

/** Width of one tile so that exactly [visible] tiles and their gaps fill [available]. */
fun tileWidth(available: Dp, visible: Int, gap: Dp): Dp = (available - gap * (visible - 1)) / visible

/** Room for the focus rim at both ends of a windowed row (inside its clip). */
val TileRowInset = 4.dp

/**
 * A horizontal row of whole tiles between [start] and [end] (the content margins): [visible] tiles of a computed width,
 * moved by a [TileWindow]. [content] gets the tile width and the modifier each tile (by index) must carry.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WindowedTileRow(
    state: androidx.compose.foundation.lazy.LazyListState,
    visible: Int,
    gap: Dp,
    start: Dp,
    end: Dp,
    padV: Dp,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.(width: Dp, tile: @Composable (Int) -> androidx.compose.ui.Modifier) -> Unit,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        androidx.compose.ui.Modifier.fillMaxWidth().padding(start = start - TileRowInset, end = end - TileRowInset),
    ) {
        val width = tileWidth(maxWidth - TileRowInset * 2, visible, gap)
        val window = remember(state, visible) { TileWindow(state, visible) }
        val tile: @Composable (Int) -> androidx.compose.ui.Modifier = { i ->
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            androidx.compose.ui.Modifier.onFocusChanged { if (it.hasFocus) scope.launch { window.onFocus(i) } }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoHorizontalBringIntoView) {
            androidx.compose.foundation.lazy.LazyRow(
                modifier = modifier,
                state = state,
                overscrollEffect = null,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = TileRowInset, vertical = padV),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(gap),
            ) { content(width, tile) }
        }
    }
}
