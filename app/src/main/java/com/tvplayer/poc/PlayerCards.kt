package com.tvplayer.poc

import androidx.compose.animation.core.Animatable
import com.tvplayer.poc.ui.TvCard
import com.tvplayer.poc.ui.Pill
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.GlassButton
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.LiquidButton
import com.tvplayer.poc.ui.MetaLine
import com.tvplayer.poc.ui.TileImage
import com.tvplayer.poc.ui.Typo
import com.tvplayer.poc.ui.liquidGlass

private val CardShape = RoundedCornerShape(22.dp)
private val StillShape = RoundedCornerShape(14.dp)

/**
 * The end of an episode: the next one's still with an orange ring that runs out with the countdown, its number and
 * name, and the same buttons as on the details screen ("Odtwórz teraz" plays it at once, "Anuluj" stays here).
 */
@Composable
fun NextEpisodeCard(
    show: Movie,
    season: Int,
    episode: Int,
    details: Episode?,
    countdown: Int,
    totalSeconds: Int,
    focus: FocusRequester,
    onPlay: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    /** Settings → "Następny odcinek automatycznie" off: no countdown ring, the card only offers the buttons. */
    auto: Boolean = true,
) {
    // the ring runs smoothly from full to empty over the whole countdown (the number ticks every second)
    val ring = remember { Animatable(countdown.toFloat() / totalSeconds) }
    LaunchedEffect(Unit) { if (auto) ring.animateTo(0f, tween(countdown * 1000, easing = LinearEasing)) }
    Row(
        modifier.width(640.dp).liquidGlass(CardShape, baseAlpha = 0.94f).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(232.dp).height(130.dp).clip(StillShape).background(Ink.SurfaceHigh), Alignment.Center) {
            TileImage(details?.stillUrl ?: show.backdropUrl, details?.name, 232.dp, 130.dp, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
            if (auto) Box(Modifier.size(62.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape), Alignment.Center) {
                Canvas(Modifier.size(62.dp)) {
                    val w = 3.5.dp.toPx()
                    val inset = w / 2 + 1.dp.toPx()
                    val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
                    drawArc(Color.White.copy(alpha = 0.18f), 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(w))
                    drawArc(Ink.Accent, -90f, 360f * ring.value, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
                }
                Text("$countdown", style = Typo.Headline.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold))
            }
        }
        Spacer(Modifier.width(20.dp))
        Column(Modifier.weight(1f)) {
            Text("NASTĘPNY ODCINEK", style = Typo.Overline.copy(color = Ink.Accent))
            Spacer(Modifier.height(6.dp))
            Text(
                listOfNotNull("Sezon $season · Odcinek $episode", details?.runtime?.takeIf { it > 0 }?.let { "$it min" }).joinToString("  ·  "),
                style = Typo.Caption,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                details?.name?.takeIf { it.isNotBlank() } ?: show.title,
                style = Typo.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiquidButton("Odtwórz teraz", onPlay, Modifier.focusRequester(focus))
                Spacer(Modifier.width(10.dp))
                GlassButton("Anuluj", onCancel)
            }
        }
    }
}

/** Near the end of a movie: the next part (its backdrop and logo, "Obejrzyj") and similar titles (open their page). */
@Composable
fun MovieEndCard(
    sequel: Movie?,
    similar: List<Movie>,
    focus: FocusRequester,
    onPlay: (Movie) -> Unit,
    onOpen: (Movie) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.width(720.dp).liquidGlass(CardShape, baseAlpha = 0.94f).padding(18.dp)) {
        if (sequel != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(232.dp).height(130.dp).clip(StillShape).background(Ink.SurfaceHigh)) {
                    TileImage(sequel.backdropUrl ?: sequel.posterUrl, sequel.title, 232.dp, 130.dp, Modifier.fillMaxSize())
                }
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("NASTĘPNA CZĘŚĆ", style = Typo.Overline.copy(color = Ink.Accent))
                    Spacer(Modifier.height(8.dp))
                    TitleLogo(sequel, Typo.Headline, maxLines = 1, maxWidth = 300.dp, maxHeight = 56.dp)
                    Spacer(Modifier.height(6.dp))
                    MetaLine(sequel.year, sequel.rating, "Film")
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiquidButton("Obejrzyj", { onPlay(sequel) }, Modifier.focusRequester(focus))
                        Spacer(Modifier.width(10.dp))
                        GlassButton("Szczegóły", { onOpen(sequel) })
                        Spacer(Modifier.width(10.dp))
                        GlassButton("Zamknij", onClose)
                    }
                }
            }
        }
        if (similar.isNotEmpty()) {
            if (sequel != null) Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("MOŻE CI SIĘ SPODOBAĆ", style = Typo.Overline, modifier = Modifier.weight(1f))
                if (sequel == null) GlassButton("Zamknij", onClose)
            }
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(similar.size, key = { "${similar[it].mediaType}:${similar[it].id}" }) { i ->
                    val m = similar[i]
                    SimilarTile(
                        m, onClick = { onOpen(m) },
                        modifier = if (i == 0 && sequel == null) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
        }
    }
}

/**
 * "Może ci się spodobać": a wide 16:9 still like the "Kontynuuj oglądanie" tiles, a Film / Serial tag on it and the
 * title with year and score below. Focus: the same white rim as every card, the still gently zooms in.
 */
@Composable
private fun SimilarTile(m: Movie, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val width = 216.dp
    var focused by remember { mutableStateOf(false) }
    val zoom by animateFloatAsState(if (focused) 1.06f else 1f, tween(260), label = "similarZoom")
    Column(Modifier.width(width)) {
        TvCard(onClick, modifier.onFocusChanged { focused = it.hasFocus || it.isFocused }.fillMaxWidth().aspectRatio(16f / 9f), radius = 14.dp) {
            Box(Modifier.fillMaxSize().clip(StillShape)) {
                val image = m.backdropPath?.let { "https://image.tmdb.org/t/p/w500$it" } ?: m.posterUrl
                TileImage(image, m.title, width, width * 9 / 16, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom })
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(48.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))),
                )
                Pill(
                    if (m.isTv) "Serial" else "Film",
                    if (m.isTv) Ink.Accent else Ink.TextPrimary,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(m.title, style = Typo.Label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
        MetaLine(m.year, m.rating, "", Modifier.padding(horizontal = 2.dp))
    }
}
