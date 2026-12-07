package com.tvplayer.poc.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Size

/** List/grid tile image: explicit pixel size matching the tile (no oversized decode); a short fade when it arrives from the network (images from memory appear at once). */
@Composable
fun TileImage(url: String?, contentDescription: String?, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val request = remember(url, width, height) {
        ImageRequest.Builder(ctx).data(url)
            .size(Size(with(density) { width.roundToPx() }, with(density) { height.roundToPx() }))
            .crossfade(160)
            .build()
    }
    AsyncImage(model = request, contentDescription = contentDescription, contentScale = ContentScale.Crop, modifier = modifier)
}
