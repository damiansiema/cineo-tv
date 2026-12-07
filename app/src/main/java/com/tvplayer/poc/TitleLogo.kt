package com.tvplayer.poc

import android.content.Context
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.tv.material3.Text
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Size
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The title as its official TMDb logo (Polish, else English). While the logo loads the place stays empty, so the text
 * title does not flash before it. The text is shown when the title has no logo, the logo fails, or it takes longer
 * than [LOGO_WAIT_MS]; a logo that arrives after that still replaces the text.
 *
 * The logo is downloaded with the image loader directly (not AsyncImage), so loading does not depend on the image
 * being visible or laid out yet.
 */
@Composable
fun TitleLogo(
    movie: Movie,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    maxWidth: Dp = 420.dp,
    maxHeight: Dp = 110.dp,
) {
    val ctx = LocalContext.current
    var logo by remember(movie.mediaType, movie.id) { mutableStateOf<ImageBitmap?>(null) }
    var showText by remember(movie.mediaType, movie.id) { mutableStateOf(false) }
    LaunchedEffect(movie.mediaType, movie.id) {
        val timer = launch { delay(LOGO_WAIT_MS); showText = true }
        val bitmap = loadLogo(ctx, movie)
        timer.cancel()
        if (bitmap != null) logo = bitmap else showText = true
    }
    val l = logo
    when {
        l != null -> Image(
            l, contentDescription = movie.title, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
            modifier = modifier.widthIn(max = maxWidth).heightIn(max = maxHeight),
        )
        showText -> Text(movie.title, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)
        // still loading: keep roughly the room of the title so the rest of the screen does not move
        else -> Box(modifier.heightIn(min = maxHeight * 0.6f))
    }
}

/** The logo as a bitmap, or null when the title has none or it could not be downloaded (the reason is logged). */
private suspend fun loadLogo(ctx: Context, movie: Movie): ImageBitmap? {
    val url = Tmdb.logoUrl(movie) ?: return null
    return try {
        when (val r = SingletonImageLoader.get(ctx).execute(logoRequest(ctx, url))) {
            is SuccessResult -> r.image.asDrawable(ctx.resources).toBitmap().asImageBitmap()
            is ErrorResult -> { Log.w(PythonBridge.TAG, "TitleLogo: $url failed", r.throwable); null }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        Log.w(PythonBridge.TAG, "TitleLogo: $url failed", t)
        null
    }
}

/** The same request for showing and prefetching, so a prefetched logo is a cache hit. */
private fun logoRequest(ctx: Context, url: String) = ImageRequest.Builder(ctx).data(url).size(Size(1000, 300)).build()

/**
 * Called while a poster stays focused: looks the logo up and downloads it in advance, so the details screen can show
 * it right away.
 */
@Composable
fun PrefetchLogo(movie: Movie, active: Boolean) {
    val ctx = LocalContext.current
    LaunchedEffect(movie.mediaType, movie.id, active) {
        if (!active) return@LaunchedEffect
        delay(PREFETCH_AFTER_MS) // only for posters the user stops on, not every one passed by
        val url = Tmdb.logoUrl(movie) ?: return@LaunchedEffect
        SingletonImageLoader.get(ctx).enqueue(logoRequest(ctx, url))
    }
}

private const val PREFETCH_AFTER_MS = 400L

/** How long the place of the title may stay empty waiting for the logo before the text title is shown meanwhile. */
private const val LOGO_WAIT_MS = 4_000L
