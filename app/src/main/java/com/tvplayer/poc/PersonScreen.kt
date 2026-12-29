package com.tvplayer.poc

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.CategoryChip
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.TileImage
import com.tvplayer.poc.ui.TvCard
import com.tvplayer.poc.ui.Typo
import com.tvplayer.poc.ui.WindowedTileRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate

/** What the person screen was left on (a title opened from it), so coming back lands there again. */
class PersonMemory {
    var filter = PersonFilter.ALL
    /** Index (in the filtered list) of the poster that was opened; null = start on the photo. */
    var index: Int? = null
    /** First visible poster then (the same part of the row comes back). */
    var first = 0
}

/** Sizes of the TV person screen (safe area 48 dp at the sides). */
private object PersonDimens {
    val side = 48.dp
    val top = 27.dp
    val photoWidth = 130.dp
    val photoHeight = 195.dp
    val photoGap = 28.dp
    const val bioLines = 5
    const val rowVisible = 7
    val rowGap = 14.dp
    val bioStep = 96.dp // ▲▼ in the full biography: about four lines
    val safeBottom = 27.dp // TV overscan: nothing important below this
}

/** An actor's / director's page: photo, dates, biography and filmography (opened from the cast of a title). */
@Composable
fun PersonScreen(person: CastMember, onItem: (Movie) -> Unit, onBack: () -> Unit, memory: PersonMemory = PersonMemory()) {
    BackHandler(onBack = onBack)
    var data by remember { mutableStateOf<PersonDetails?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(person.id) {
        try {
            data = Tmdb.person(person.id)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            error = t.message ?: t.toString()
        }
    }
    if (LocalMobile.current) PersonMobile(person, data, error, onItem)
    else PersonTv(person, data, error, memory, onItem)
}

/** "Urodzony: …" for the person, null without dates. */
private fun PersonDetails.life(): String? = PersonLogic.lifeLine(gender, birthday, deathday, LocalDate.now())

@Composable
private fun PersonPhoto(url: String?, name: String, width: Dp, height: Dp, modifier: Modifier = Modifier) {
    if (url != null) {
        TileImage(url, name, width, height, modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)))
    } else {
        Box(modifier.fillMaxSize().background(Ink.SurfaceHigh), Alignment.Center) {
            Text(name.take(1), style = Typo.Title.copy(color = Ink.TextSecondary))
        }
    }
}

@Composable
private fun PersonTv(person: CastMember, data: PersonDetails?, error: String?, memory: PersonMemory, onItem: (Movie) -> Unit) {
    val photoFocus = remember { FocusRequester() }
    val bioFocus = remember { FocusRequester() }
    val pillsEnter = remember { FocusRequester() }
    var bioOpen by remember { mutableStateOf(false) }
    var bioOverflows by remember { mutableStateOf(false) }
    // which element takes the focus next: 0 = photo, 1 = the full biography (bumped to re-run)
    var focusTarget by remember { mutableStateOf(0) }
    var focusTick by remember { mutableIntStateOf(0) }
    val restoreIndex = remember { memory.index }
    var filter by remember { mutableStateOf(memory.filter) }

    BackHandler(enabled = bioOpen) { bioOpen = false; focusTarget = 0; focusTick++ }
    LaunchedEffect(focusTick) {
        withFrameNanos { }
        if (focusTarget == 1) bioFocus.tryFocus()
        else if (restoreIndex == null || focusTick > 0) photoFocus.tryFocus()
    }

    val name = data?.name?.ifBlank { null } ?: person.name
    val bio = data?.biography.orEmpty()
    Column(Modifier.fillMaxSize().background(Ink.Base).padding(top = PersonDimens.top)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = PersonDimens.side)
                .then(if (bioOpen) Modifier.weight(1f) else Modifier),
        ) {
            TvCard(
                onClick = { if (bioOverflows && bio.isNotEmpty()) { bioOpen = true; focusTarget = 1; focusTick++ } },
                modifier = Modifier.size(PersonDimens.photoWidth, PersonDimens.photoHeight).focusRequester(photoFocus),
            ) {
                PersonPhoto(data?.profileUrl ?: person.profileUrl, name, PersonDimens.photoWidth, PersonDimens.photoHeight)
            }
            Spacer(Modifier.width(PersonDimens.photoGap))
            Column(Modifier.weight(1f).then(if (bioOpen) Modifier.fillMaxHeight() else Modifier)) {
                Text(name, style = Typo.Title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                data?.life()?.let { Text(it, style = Typo.BodySecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                data?.placeOfBirth?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = Typo.Caption.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(12.dp))
                when {
                    error != null -> Text("Nie udało się pobrać danych osoby: ${error.take(140)}", style = Typo.Caption, color = Ink.Danger)
                    data == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Spinner(size = 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Ładowanie…", style = Typo.BodySecondary)
                    }
                    bio.isEmpty() -> Unit
                    !bioOpen -> Text(
                        bio, style = Typo.Body.copy(fontSize = 16.sp, lineHeight = 23.sp, color = Ink.TextSecondary),
                        maxLines = PersonDimens.bioLines, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { bioOverflows = it.hasVisualOverflow },
                    )
                    else -> FullBiography(bio, bioFocus, Modifier.weight(1f))
                }
            }
        }
        if (!bioOpen && data != null) {
            Spacer(Modifier.height(12.dp))
            Filmography(data.credits, filter, { filter = it }, pillsEnter, restoreIndex, memory, onItem)
        }
    }
}

/** The whole biography (OK on the photo): ▲▼ scroll it smoothly, Back closes it. */
@Composable
private fun FullBiography(bio: String, focus: FocusRequester, modifier: Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { PersonDimens.bioStep.toPx() }
    // bottom: the pill sits above the TV safe margin (overscan on real sets), never scrolls with the text
    Column(modifier.fillMaxWidth().padding(bottom = PersonDimens.safeBottom)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Box(
            Modifier.fillMaxSize()
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    when (e.key) {
                        Key.DirectionDown, Key.DirectionUp -> {
                            if (e.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(if (e.key == Key.DirectionDown) step else -step) }
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight -> true // focus stays on the text
                        else -> false
                    }
                }
                .focusable()
                .verticalScroll(scroll),
        ) {
            // extra bottom room: the last line scrolls up out of the fade
            Text(bio, style = Typo.Body.copy(fontSize = 16.sp, lineHeight = 24.sp, color = Ink.TextSecondary), modifier = Modifier.padding(bottom = 28.dp))
        }
        // the text fades out above the pill instead of running under it
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Ink.Base.copy(alpha = 0f), Ink.Base))),
        )
        }
        Spacer(Modifier.height(10.dp))
        // a dark translucent pill with light text (surface tone + thin border, so it also shows on the black OLED page)
        Box(
            Modifier.background(Ink.SurfaceHigh.copy(alpha = 0.85f), RoundedCornerShape(50))
                .border(1.dp, Ink.BorderStrong, RoundedCornerShape(50))
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text("◀ Wstecz – zamknij biografię", style = Typo.Caption.copy(fontSize = 14.sp, color = Ink.TextPrimary), maxLines = 1)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Filmography(
    credits: List<Movie>,
    filter: PersonFilter,
    onFilter: (PersonFilter) -> Unit,
    pillsEnter: FocusRequester,
    restoreIndex: Int?,
    memory: PersonMemory,
    onItem: (Movie) -> Unit,
) {
    val shown = PersonLogic.filter(credits, filter)
    // only the filters that have titles (Wszystko always)
    val filters = PersonFilter.entries.filter { it == PersonFilter.ALL || PersonLogic.filter(credits, it).isNotEmpty() }
    Row(Modifier.padding(horizontal = PersonDimens.side), verticalAlignment = Alignment.CenterVertically) {
        Text("Filmografia", style = Typo.Headline.copy(fontSize = 20.sp))
        Text("  ${shown.size}", style = Typo.BodySecondary.copy(fontWeight = FontWeight.Medium))
        Spacer(Modifier.width(22.dp))
        // focus coming down from the photo lands on the chosen pill; focus on a pill chooses it (as in Filmy / Seriale)
        Row(
            Modifier.focusProperties { enter = { pillsEnter } }.focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            filters.forEach { f ->
                CategoryChip(
                    label = f.label, selected = f == filter, onClick = { onFilter(f) }, compact = true,
                    onFocusChange = { if (it && f != filter) onFilter(f) },
                    modifier = if (f == filter) Modifier.focusRequester(pillsEnter) else Modifier,
                )
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    if (shown.isEmpty()) {
        Text("Brak pozycji.", style = Typo.BodySecondary, modifier = Modifier.padding(horizontal = PersonDimens.side, vertical = 12.dp))
        return
    }
    key(filter) {
        val back = restoreIndex?.takeIf { filter == memory.filter && it < shown.size }
        val visible = PersonDimens.rowVisible
        val state = rememberLazyListState(
            back?.let { i -> (memory.first.takeIf { i in it until it + visible } ?: minOf(i, shown.size - visible)).coerceAtLeast(0) } ?: 0,
        )
        val backFocus = remember { FocusRequester() }
        if (back != null) LaunchedEffect(Unit) {
            withFrameNanos { }
            if (!backFocus.tryFocus()) pillsEnter.tryFocus()
            memory.index = null
        }
        WindowedTileRow(
            state, PersonDimens.rowVisible, PersonDimens.rowGap,
            start = PersonDimens.side, end = PersonDimens.side, padV = 6.dp,
        ) { w, tile ->
            itemsIndexed(shown, key = { _, m -> "${m.mediaType}:${m.id}" }, contentType = { _, _ -> "poster" }) { i, m ->
                PosterCard(
                    m,
                    onClick = { memory.filter = filter; memory.index = i; memory.first = state.firstVisibleItemIndex; onItem(m) },
                    modifier = Modifier.then(tile(i)).then(if (i == back) Modifier.focusRequester(backFocus) else Modifier),
                    width = w, typeBadge = true,
                )
            }
        }
    }
}

/** Phone / tablet: one vertical scroll, the biography opens with "Pokaż więcej". */
@Composable
private fun PersonMobile(person: CastMember, data: PersonDetails?, error: String?, onItem: (Movie) -> Unit) {
    var filter by remember { mutableStateOf(PersonFilter.ALL) }
    var expanded by remember { mutableStateOf(false) }
    var overflows by remember { mutableStateOf(false) }
    val name = data?.name?.ifBlank { null } ?: person.name
    val credits = data?.credits.orEmpty()
    val shown = PersonLogic.filter(credits, filter)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(MobilePosterWidth),
        modifier = Modifier.fillMaxSize().background(Ink.Base),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "head", span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(104.dp, 156.dp).clip(RoundedCornerShape(12.dp))) {
                    PersonPhoto(data?.profileUrl ?: person.profileUrl, name, 104.dp, 156.dp)
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, style = Typo.Title.copy(fontSize = 26.sp))
                    data?.life()?.let { Spacer(Modifier.height(4.dp)); Text(it, style = Typo.BodySecondary.copy(fontSize = 14.sp, lineHeight = 20.sp)) }
                    data?.placeOfBirth?.takeIf { it.isNotBlank() }?.let { Text(it, style = Typo.Caption) }
                }
            }
        }
        item(key = "bio", span = { GridItemSpan(maxLineSpan) }) {
            Column {
                when {
                    error != null -> Text("Nie udało się pobrać danych osoby: ${error.take(140)}", style = Typo.Caption, color = Ink.Danger)
                    data == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Spinner(size = 22.dp); Spacer(Modifier.width(10.dp)); Text("Ładowanie…", style = Typo.BodySecondary)
                    }
                    data.biography.isNotEmpty() -> {
                        Text(
                            data.biography, style = Typo.Body.copy(fontSize = 15.sp, lineHeight = 22.sp, color = Ink.TextSecondary),
                            maxLines = if (expanded) Int.MAX_VALUE else PersonDimens.bioLines, overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                        )
                        if (overflows || expanded) {
                            Text(
                                if (expanded) "Pokaż mniej" else "Pokaż więcej",
                                style = Typo.Label.copy(color = Ink.Accent, fontSize = 15.sp),
                                modifier = Modifier.clickable { expanded = !expanded }.padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
        if (data != null) {
            item(key = "filters", span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Filmografia", style = Typo.Headline.copy(fontSize = 20.sp))
                        Text("  ${shown.size}", style = Typo.BodySecondary)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PersonFilter.entries.filter { it == PersonFilter.ALL || PersonLogic.filter(credits, it).isNotEmpty() }.forEach { f ->
                            CategoryChip(f.label, selected = f == filter, onClick = { filter = f }, compact = true)
                        }
                    }
                }
            }
            if (shown.isEmpty()) item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { Text("Brak pozycji.", style = Typo.BodySecondary) }
            itemsIndexed(shown, key = { _, m -> "${filter}:${m.mediaType}:${m.id}" }, contentType = { _, _ -> "poster" }) { _, m ->
                PosterCard(m, onClick = { onItem(m) }, width = null, typeBadge = true)
            }
        }
    }
}
