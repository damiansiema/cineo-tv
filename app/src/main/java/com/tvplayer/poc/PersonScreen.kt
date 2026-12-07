package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.CancellationException

/** An actor's movies and series (opened from the cast row of the details screen). */
@Composable
fun PersonScreen(person: CastMember, onItem: (Movie) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var items by remember { mutableStateOf<List<Movie>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(person.id) {
        try {
            items = Tmdb.personCredits(person.id)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        }
    }
    val first = remember { FocusRequester() }
    val gridState = rememberLazyGridState()

    val mobile = LocalMobile.current // phone / tablet: smaller margins, as many columns as fit
    Column(
        Modifier.fillMaxSize().background(Ink.Base)
            .padding(start = if (mobile) 16.dp else 56.dp, end = if (mobile) 16.dp else 40.dp, top = if (mobile) 16.dp else 28.dp),
    ) {
        Text(person.name, style = Typo.Title)
        Text("Filmy i seriale", style = Typo.BodySecondary)
        Spacer(Modifier.height(14.dp))
        val list = items
        when {
            error != null -> Text("Nie udało się pobrać filmografii: ${error!!.take(140)}", style = Typo.Caption, color = Ink.Danger)
            list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Spinner(size = 24.dp)
                Spacer(Modifier.width(12.dp))
                Text("Ładowanie…", style = Typo.BodySecondary)
            }
            list.isEmpty() -> Text("Brak tytułów.", style = Typo.BodySecondary)
            else -> {
                LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
                LazyVerticalGrid(
                    columns = if (mobile) GridCells.Adaptive(MobilePosterWidth) else GridCells.Fixed(6),
                    state = gridState,
                    overscrollEffect = null,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 56.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (mobile) 10.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    itemsIndexed(list, key = { _, m -> "${m.mediaType}:${m.id}" }, contentType = { _, _ -> "poster" }) { i, m ->
                        PosterCard(
                            m, onClick = { onItem(m) },
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                            width = null, typeBadge = true,
                        )
                    }
                }
            }
        }
    }
}
