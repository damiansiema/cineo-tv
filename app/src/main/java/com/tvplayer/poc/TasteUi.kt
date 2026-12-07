package com.tvplayer.poc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import com.tvplayer.poc.ui.UiIcon
import com.tvplayer.poc.ui.pop
import com.tvplayer.poc.ui.CLOSE_AFTER_TOGGLE_MS
import com.tvplayer.poc.ui.GlassButton

/** The details screen's rating button: "Oceń", or the current thumb (filled). */
@Composable
fun RateButton(m: Movie, onClick: () -> Unit) {
    val r = Taste.of(m)
    when {
        r?.liked == true -> GlassButton("Podoba mi się", onClick, icon = UiIcon.ThumbUp, iconFilled = true, active = true)
        r?.disliked == true -> GlassButton("Nie dla mnie", onClick, icon = UiIcon.ThumbDown, iconFilled = true, active = true)
        else -> GlassButton("Oceń", onClick, icon = UiIcon.ThumbUp)
    }
}

/** Thumb up / down as two toggles (pressing the active one clears the rating); the active one is orange and filled. */
@Composable
fun ThumbButtons(movie: Movie, modifier: Modifier = Modifier, first: FocusRequester? = null, onChanged: () -> Unit = {}) {
    val r = Taste.of(movie)
    // a thumb that gets switched on bounces once (the button itself turns orange: ButtonKind.Primary)
    var likePop by remember { mutableIntStateOf(0) }
    var dislikePop by remember { mutableIntStateOf(0) }
    // a menu that closes after rating waits for the bounce (and the orange button) to be seen
    val scope = rememberCoroutineScope()
    fun changed(on: Boolean) { scope.launch { delay(if (on) CLOSE_AFTER_TOGGLE_MS else 150L); onChanged() } }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TvButton(
            "Podoba mi się",
            {
                val on = r?.liked != true
                Taste.rate(movie, if (on) 1 else 0)
                if (on) likePop++
                changed(on)
            },
            Modifier.weight(1f).pop(likePop).let { if (first != null) it.focusRequester(first) else it },
            kind = if (r?.liked == true) ButtonKind.Active else ButtonKind.Secondary,
            icon = UiIcon.ThumbUp, iconFilled = r?.liked == true,
        )
        TvButton(
            "Nie dla mnie",
            {
                val on = r?.disliked != true
                Taste.rate(movie, if (on) -1 else 0)
                if (on) dislikePop++
                changed(on)
            },
            Modifier.weight(1f).pop(dislikePop),
            kind = if (r?.disliked == true) ButtonKind.Active else ButtonKind.Secondary,
            icon = UiIcon.ThumbDown, iconFilled = r?.disliked == true,
        )
    }
}

/** Details screen: thumb up / down (closes a moment after a choice, once its bounce has been seen). */
@Composable
fun RateDialog(movie: Movie, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    TvDialog(onDismiss = onDismiss, width = 620.dp) {
        Text(movie.title, style = Typo.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text("„Podoba mi się” podsuwa podobne tytuły w „Polecane dla Ciebie”, „Nie dla mnie” je ukrywa.", style = Typo.Caption)
        Spacer(Modifier.height(18.dp))
        ThumbButtons(movie, Modifier.fillMaxWidth(), first = focus, onChanged = onDismiss)
    }
}

/** Long OK / Menu on a poster: rate it or put it on "Moja lista" without opening it. */
@Composable
fun PosterMenu(movie: Movie, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var listPop by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    TvDialog(onDismiss = onDismiss, width = 560.dp) {
        Text(movie.title, style = Typo.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOf(movie.year, if (movie.isTv) "Serial" else "Film").filter { it.isNotBlank() }.joinToString(" · "), style = Typo.BodySecondary)
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ThumbButtons(movie, Modifier.fillMaxWidth(), first = focus, onChanged = onDismiss)
            val onList = MyList.contains(movie)
            TvButton(
                if (onList) "Na mojej liście" else "Dodaj do Mojej listy",
                {
                    val adding = !onList
                    MyList.toggle(movie)
                    if (adding) listPop++
                    scope.launch { delay(if (adding) CLOSE_AFTER_TOGGLE_MS else 150L); onDismiss() }
                },
                Modifier.fillMaxWidth().pop(listPop),
                kind = if (onList) ButtonKind.Active else ButtonKind.Secondary,
                icon = if (onList) UiIcon.Check else UiIcon.Plus,
            )
            TvButton("Anuluj", onDismiss, Modifier.fillMaxWidth())
        }
    }
}

/** Which genre rows the home screen shows. */
@Composable
fun GenresDialog(onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    TvDialog(onDismiss = onDismiss, width = 760.dp) {
        Text("Gatunki na ekranie głównym", style = Typo.Headline)
        Spacer(Modifier.height(4.dp))
        Text("Zaznaczone gatunki pojawiają się jako osobne rzędy filmów.", style = Typo.Caption)
        Spacer(Modifier.height(18.dp))
        val selected = Prefs.homeGenres
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            HomeGenres.ALL.chunked(4).forEachIndexed { r, chunk ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    chunk.forEachIndexed { c, g ->
                        CategoryChip(
                            (if (g.key in selected) "✓  " else "") + g.label,
                            selected = g.key in selected,
                            onClick = { Prefs.toggleGenre(g.key) },
                            modifier = Modifier.width(160.dp).let { if (r == 0 && c == 0) it.focusRequester(focus) else it },
                            fillWidth = true,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        TvButton("Gotowe", onDismiss, Modifier.padding(top = 2.dp), kind = ButtonKind.Primary)
    }
}
