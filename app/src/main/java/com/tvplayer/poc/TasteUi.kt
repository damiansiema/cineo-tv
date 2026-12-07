package com.tvplayer.poc

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.AppTextField
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo

/** Label of the details screen's rating button: the current thumbs, or "Oceń". */
fun ratingLabel(m: Movie): String {
    val r = Taste.of(m)
    val thumbs = when { r == null -> "Oceń"; r.liked -> "👍"; r.disliked -> "👎"; else -> "Oceń" }
    return if (r?.note?.isNotBlank() == true) "$thumbs  ·  📝" else thumbs
}

/** 👍 / 👎 as two toggles (pressing the active one clears the rating). */
@Composable
fun ThumbButtons(movie: Movie, modifier: Modifier = Modifier, first: FocusRequester? = null, onChanged: () -> Unit = {}) {
    val r = Taste.of(movie)
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TvButton(
            if (r?.liked == true) "👍  Podoba mi się ✓" else "👍  Podoba mi się",
            { Taste.rate(movie, if (r?.liked == true) 0 else 1); onChanged() },
            Modifier.weight(1f).let { if (first != null) it.focusRequester(first) else it },
            kind = if (r?.liked == true) ButtonKind.Primary else ButtonKind.Secondary,
        )
        TvButton(
            if (r?.disliked == true) "👎  Nie dla mnie ✓" else "👎  Nie dla mnie",
            { Taste.rate(movie, if (r?.disliked == true) 0 else -1); onChanged() },
            Modifier.weight(1f),
            kind = if (r?.disliked == true) ButtonKind.Primary else ButtonKind.Secondary,
        )
    }
}

/** Details screen: thumbs plus the user's own note. */
@Composable
fun RateDialog(movie: Movie, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    var note by remember { mutableStateOf(Taste.of(movie)?.note.orEmpty()) }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    fun save() { if (note.trim() != Taste.of(movie)?.note.orEmpty()) Taste.note(movie, note); onDismiss() }
    TvDialog(onDismiss = ::save, width = 620.dp) {
        Text(movie.title, style = Typo.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(4.dp))
        Text("„Podoba mi się” podsuwa podobne tytuły w „Polecane dla Ciebie”, „Nie dla mnie” je ukrywa.", style = Typo.Caption)
        Spacer(Modifier.height(18.dp))
        ThumbButtons(movie, Modifier.fillMaxWidth(), first = focus)
        Spacer(Modifier.height(18.dp))
        Text("NOTATKA", style = Typo.Overline)
        Spacer(Modifier.height(6.dp))
        AppTextField(
            value = note,
            onValueChange = { note = it.take(TasteLogic.MAX_NOTE) },
            hint = "np. „polecił Marek”, „obejrzeć z dziećmi”…",
            modifier = Modifier.fillMaxWidth(),
            imeAction = ImeAction.Done,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Zapisz", ::save, kind = ButtonKind.Primary)
            if (Taste.of(movie)?.note?.isNotBlank() == true) TvButton("Usuń notatkę", { note = ""; Taste.note(movie, ""); onDismiss() })
        }
    }
}

/** The user's note under the overview on the details screen (nothing when there is none). */
@Composable
fun NoteLine(movie: Movie, modifier: Modifier = Modifier, maxLines: Int = 2) {
    val text = Taste.of(movie)?.note?.takeIf { it.isNotBlank() } ?: return
    Text(
        "📝  $text",
        style = Typo.BodySecondary.copy(fontStyle = FontStyle.Italic),
        color = Ink.TextSecondary,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Long OK / Menu on a poster: rate it or put it on "Moja lista" without opening it. */
@Composable
fun PosterMenu(movie: Movie, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
    TvDialog(onDismiss = onDismiss, width = 560.dp) {
        Text(movie.title, style = Typo.Headline, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(listOf(movie.year, if (movie.isTv) "Serial" else "Film").filter { it.isNotBlank() }.joinToString(" · "), style = Typo.BodySecondary)
        Spacer(Modifier.height(20.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ThumbButtons(movie, Modifier.fillMaxWidth(), first = focus, onChanged = onDismiss)
            TvButton(
                if (MyList.contains(movie)) "Usuń z Mojej listy" else "+  Dodaj do Mojej listy",
                { MyList.toggle(movie); onDismiss() },
                Modifier.fillMaxWidth(),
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
