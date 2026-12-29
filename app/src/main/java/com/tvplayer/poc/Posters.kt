package com.tvplayer.poc

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.TileImage
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Pill
import com.tvplayer.poc.ui.SkeletonBox
import com.tvplayer.poc.ui.TvCard
import com.tvplayer.poc.ui.Typo

private val posterShape = RoundedCornerShape(14.dp)

/** 2:3 poster with caption. [width] = null fills the available width (grid cells). */
@Composable
fun PosterCard(
    item: Movie,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 150.dp,
    @Suppress("UNUSED_PARAMETER") typeBadge: Boolean = false, // no longer drawn: the caption below already shows the type
    /** Long OK / Menu: [PosterMenu] (rate, "Moja lista"). */
    onLongClick: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    PrefetchLogo(item, focused)
    val inView = rememberWholeTileInView()
    Column((if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()).then(inView.modifier)) {
        TvCard(
            onClick,
            modifier.onFocusChanged { focused = it.hasFocus || it.isFocused; if (it.isFocused) inView.request() }.fillMaxWidth().aspectRatio(2f / 3f),
            radius = 14.dp, onLongClick = onLongClick,
        ) {
            Box(Modifier.fillMaxSize()) {
                if (item.posterUrl != null) {
                    val w = width ?: 190.dp
                    TileImage(item.posterUrl, item.title, w, w * 1.5f, Modifier.fillMaxSize().clip(posterShape))
                } else {
                    Text(item.title, style = Typo.Caption, modifier = Modifier.align(Alignment.Center).padding(12.dp))
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(item.title, style = Typo.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        Text(
            listOf(item.year, if (item.isTv) "Serial" else "Film").filter { it.isNotBlank() }.joinToString(" · "),
            style = Typo.Caption,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

@Composable
fun SkeletonPoster(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
        Spacer(Modifier.height(14.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(14.dp), radius = 6.dp)
        Spacer(Modifier.height(6.dp))
        SkeletonBox(Modifier.fillMaxWidth(0.4f).height(12.dp), radius = 6.dp)
    }
}

private fun formatRemaining(ms: Long): String {
    val min = (ms / 60_000L).toInt().coerceAtLeast(1)
    return if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
}

/** "Kontynuuj oglądanie" card: 16:9 backdrop with a thin progress bar at the bottom, title and S/E + time left below. */
@Composable
fun ContinueCard(
    entry: WatchEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 280.dp,
    onLongClick: (() -> Unit)? = null,
) {
    val inView = rememberWholeTileInView()
    Column(Modifier.width(width).then(inView.modifier)) {
        TvCard(onClick, modifier.onFocusChanged { if (it.isFocused) inView.request() }.fillMaxWidth().aspectRatio(16f / 9f), radius = 14.dp, onLongClick = onLongClick) {
            Box(Modifier.fillMaxSize()) {
                val image = entry.backdropPath?.let { "https://image.tmdb.org/t/p/w500$it" }
                    ?: entry.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" }
                if (image != null) {
                    TileImage(image, entry.title, width, width * 9 / 16, Modifier.fillMaxSize().clip(posterShape))
                } else {
                    Text(entry.title, style = Typo.Caption, modifier = Modifier.align(Alignment.Center).padding(12.dp))
                }
                // soft dark gradient at the bottom so the progress bar reads on any thumbnail
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000)))),
                )
                // progress: Cineo orange gradient floating above the bottom edge, on a translucent track
                if (!entry.upNext) Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 11.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.22f)),
                ) {
                    Box(
                        Modifier.fillMaxHeight().fillMaxWidth(entry.progress.coerceAtLeast(0.03f))
                            .clip(RoundedCornerShape(2.dp))
                            .background(Brush.horizontalGradient(listOf(Ink.AccentSoft, Ink.Accent, Ink.AccentDeep))),
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(entry.title, style = Typo.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        val episode = if (entry.isTv && entry.season != null && entry.episode != null) "S${entry.season}E${entry.episode}" else null
        val left = "zostało ${formatRemaining(entry.remainingMs)}"
        Text(
            when {
                entry.upNext && episode != null -> "Następny odcinek  ·  $episode"
                entry.upNext -> "Następna część"
                entry.finished && episode != null -> "$episode  ·  obejrzany"
                episode != null -> "$episode  ·  $left"
                else -> "Film  ·  $left"
            },
            style = Typo.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
}

/** Room kept below a focused tile's caption: the TV's bottom safe area (27 dp) and a little more. */
private val TileBottomMargin = 36.dp

/**
 * The focus scroll brings into view only the focused card (the picture), so a tile in the lowest visible row ended with its
 * title and "rok · typ" cut off. This asks the scrolling parents for the whole tile (picture + captions) and a margin below.
 * Snapping lists ([com.tvplayer.poc.ui.RowsBringIntoView]) align the top, which is the same for the picture and the tile.
 */
@androidx.compose.runtime.Stable
internal class WholeTileInView(private val scope: kotlinx.coroutines.CoroutineScope, private val marginPx: Float) {
    private val requester = androidx.compose.foundation.relocation.BringIntoViewRequester()
    private var size = androidx.compose.ui.unit.IntSize.Zero
    val modifier: Modifier = Modifier
        .onSizeChanged { size = it }
        .bringIntoViewRequester(requester)

    fun request() {
        if (size.height == 0) return
        scope.launch {
            requester.bringIntoView(androidx.compose.ui.geometry.Rect(0f, 0f, size.width.toFloat(), size.height + marginPx))
        }
    }
}

@Composable
internal fun rememberWholeTileInView(): WholeTileInView {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { TileBottomMargin.toPx() }
    return remember(scope, margin) { WholeTileInView(scope, margin) }
}
