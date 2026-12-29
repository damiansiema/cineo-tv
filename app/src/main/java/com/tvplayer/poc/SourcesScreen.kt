package com.tvplayer.poc

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.tvplayer.poc.ui.liquidGlass
import com.tvplayer.poc.ui.SkeletonBox
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import com.tvplayer.poc.ui.CategoryChip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.tvplayer.poc.ui.ButtonKind
import com.tvplayer.poc.ui.Ink
import com.tvplayer.poc.ui.LiquidPill
import com.tvplayer.poc.ui.GlassTag
import com.tvplayer.poc.ui.GlassButton
import com.tvplayer.poc.ui.GlassBase
import com.tvplayer.poc.ui.Panel
import com.tvplayer.poc.ui.Pill
import com.tvplayer.poc.ui.PulseText
import com.tvplayer.poc.ui.Spinner
import com.tvplayer.poc.ui.TvButton
import com.tvplayer.poc.ui.TvCard
import com.tvplayer.poc.ui.TvDialog
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** Survives navigation to the player / Providers and back: results are not searched again, focus + scroll are restored. */
@Stable
class SourcesHolder {
    var result by mutableStateOf<StreamsResult?>(null)
    var failure by mutableStateOf<String?>(null)
    var focusIndex by mutableIntStateOf(0)
    var searchToken by mutableIntStateOf(0)   // bump to search again
    var loadedToken: Int = -1
    /** The movie as searched (with imdb id) and how many automatic repeats for partial results were made since the last search. */
    var searched: Movie? = null
    /** Episode title / air date sent to providers with the search (null = movie or unknown). */
    var episodeInfo: EpisodeInfo? = null
    var partialRetries = 0
    /** The remembered source was tried once already (going back from the player shows the list, no second try). */
    var autoTried = false
    /** The list already slid in once (coming back from the player it is simply there). */
    var revealedToken: Int = -1
    val listState = LazyListState()
    /** The selected tab; null until the results arrive (then [defaultSourceTab]). Kept while searching again. Not saved to disk. */
    var tab by mutableStateOf<SourceTab?>(null)
    /** False right after a tab was picked: the list must not grab the focus from the pill. */
    var listMayTakeFocus = true
}

@Composable
fun SourcesScreen(
    movie: Movie,
    holder: SourcesHolder,
    season: Int?,
    episode: Int?,
    onSelect: (StreamSource) -> Unit,
    onOpenProviders: () -> Unit,
    onBack: () -> Unit,
    /** Start the source that played last time for this title right away, when its provider offers it again. */
    autoPick: Boolean = false,
) {
    // Card headlines: movie title (movies) or title + S{se}E{ep} (series), e.g. "Mentalista S1E1".
    // Same for every source card of this movie; the provider / host label goes to the subtitle.
    val headline = if (movie.isTv && season != null && episode != null) {
        "${movie.title} S${season}E${episode}"
    } else movie.title
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val paths = remember { ProviderPaths(ctx.filesDir) }
    var resolving by remember { mutableStateOf<StreamSource?>(null) }
    var resolveError by remember { mutableStateOf<String?>(null) }
    /** A source that is bought / downloaded on pressing it waits here for Tak / Anuluj (30 s without an answer = Anuluj). */
    var asking by remember { mutableStateOf<PurchaseAsk?>(null) }
    var checkingTransfer by remember { mutableStateOf(false) }

    LaunchedEffect(holder.searchToken) {
        if (holder.loadedToken == holder.searchToken) return@LaunchedEffect // already searched (returned from player)
        holder.loadedToken = holder.searchToken
        holder.result = null
        holder.failure = null
        holder.focusIndex = 0
        holder.partialRetries = 0
        holder.listMayTakeFocus = true
        try {
            // Make sure we have imdb_id/original_title even if the user clicked "Odtwórz" before DetailsScreen finished.
            var m = movie
            if (m.imdbId.isBlank() || m.originalLanguage.isBlank()) {
                Log.d(PythonBridge.TAG, "SourcesScreen: imdb_id missing for tmdb_id=${m.id}, fetching TMDb details")
                m = try {
                    Tmdb.details(m).also { Log.d(PythonBridge.TAG, "SourcesScreen: details -> imdb_id='${it.imdbId}' original_title='${it.originalTitle}'") }
                } catch (t: Throwable) {
                    Log.w(PythonBridge.TAG, "SourcesScreen: TMDb details failed, searching without imdb_id", t)
                    m
                }
            }
            // the user's own TorBox files (when a key is set) next to the providers' sources, at the top
            val found = m
            holder.searched = m
            // episode title (PL + EN) and air date for providers: one cached TMDb request, at most 3 s, null on failure
            val info = if (m.isTv && season != null && episode != null) {
                withTimeoutOrNull(3_000) { Tmdb.episodeInfo(m.id, season, episode) }?.takeIf { !it.isEmpty }
            } else null
            holder.episodeInfo = info
            val (res, own) = kotlinx.coroutines.coroutineScope {
                // TorBox files can be hidden in Settings ("Pokazuj pliki TorBox jako źródła")
                val showTorBox = AppSettings.showTorBoxSources
                val tb = async { if (showTorBox) runCatching { TorBox.sourcesFor(found, season, episode) } else Result.success(emptyList()) }
                PythonBridge.findStreams(found, paths, season, episode, info = info) to tb.await()
            }
            val merged = withoutTorBox(StreamsResult(
                own.getOrDefault(emptyList()) + res.streams,
                res.errors + listOfNotNull(own.exceptionOrNull()?.let { ProviderError("TorBox", it.safeMessage()) }),
            ), hide = !AppSettings.showTorBoxSources)
            val tbAll = merged.streams.filter { isTorBoxSource(it) }
            Log.d(PythonBridge.TAG, "SourcesScreen: TorBox ${tbAll.size} sources, 4K ${tbAll.count { isUhdSource(it) }}, show 4K=${AppSettings.showTorBox4k}")
            holder.result = withoutTorBox4k(merged, hide = !AppSettings.showTorBox4k).also { AppSettings.noteSearch(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            holder.loadedToken = -1 // interrupted (e.g. the screen was left): search again next time
            throw e
        } catch (t: Throwable) {
            holder.failure = t.stackTraceToString()
        }
    }

    // a provider that answered partially (resolve_data.partial) is asked again after ~4 s, at most twice; only its own results are replaced.
    // The key changes with a new search (result becomes null) and the effect ends with the screen, so both cancel pending repeats.
    LaunchedEffect(holder.searchToken, holder.result != null) {
        val m = holder.searched ?: return@LaunchedEffect
        val token = holder.searchToken
        while (true) {
            val before = holder.result ?: return@LaunchedEffect
            val ids = nextRetry(before.streams, holder.partialRetries) ?: return@LaunchedEffect
            delay(PARTIAL_RETRY_DELAY_MS)
            holder.partialRetries++
            val fresh = try { PythonBridge.findStreams(m, paths, season, episode, only = ids, info = holder.episodeInfo) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { continue }
            val cur = holder.result
            if (cur == null || holder.searchToken != token) return@LaunchedEffect
            val merged = mergeProviderResults(cur.streams, fresh.streams, ids)
            val t = holder.tab
            if (t != null) holder.focusIndex = remapFocus(streamsFor(t, cur.streams), streamsFor(t, merged), holder.focusIndex)
            holder.result = StreamsResult(merged, cur.errors.filter { e -> e.provider !in ids } + fresh.errors)
        }
    }

    /** Plays a source: directly, or after the provider's resolve step (one at a time). */
    fun startPlay(src: StreamSource) {
        if (resolving != null) return // block repeated clicks while resolving
        resolveError = null
        if (!src.needsResolve) {
            onSelect(src)
            return
        }
        resolving = src
        scope.launch {
            try {
                val resolved = if (src.providerId == TorBox.PROVIDER_ID) TorBox.resolve(src) else PythonBridge.resolve(src, paths)
                onSelect(resolved.copy(listed = src))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                val msg = t.safeMessage()
                resolveError = resolveFailureText(src, msg)
                // an expired link stays in the list, but the next press asks before buying again
                if (isExpiredLink(msg)) holder.result = holder.result?.let { it.copy(streams = markNotOwned(it.streams, src)) }
            }
            resolving = null
        }
    }

    /** The entry point for a click AND for the next-episode autoplay: asks first when the file is not on the account yet; Anuluj = no resolve at all. */
    fun play(src: StreamSource) {
        if (resolving != null || asking != null || checkingTransfer) return
        if (!needsPurchaseConfirm(src)) { startPlay(src); return }
        scope.launch {
            checkingTransfer = true
            val left = try { PythonBridge.transferInfo(src, paths) } finally { checkingTransfer = false }
            val ask = PurchaseAsk(src, purchaseQuestion(src, left), kotlinx.coroutines.CompletableDeferred())
            asking = ask
            val yes = awaitDecision(ask.decision)
            asking = null
            if (yes) startPlay(src) else Log.d(PythonBridge.TAG, "SourcesScreen: zakup anulowany (${src.provider})")
        }
    }

    val r = holder.result
    val searching = r == null && holder.failure == null
    val mobile = LocalMobile.current // phone / tablet: upright layout, back arrow, provider errors under the list

    // the tab the previous episode was watched from (this session), or - when continuing - the remembered source's category
    fun preferredTab(): SourceTab? = SourceTabSession.last(movie)
        ?: if (autoPick) SourceMemory.forResume(movie, season, episode)?.first?.let { tabOfProvider(it.providerId) } else null
    // the pills on offer: Cineo always, TorBox with a key, TB7 with a login and the plugin on (read again with every new result)
    val available = remember(r) {
        availableTabs(
            hasTorBoxKey = TorBox.apiKey.isNotBlank() && AppSettings.showTorBoxSources,
            hasTb7Login = Tb7.store.load() != null,
            tb7Enabled = isProviderEnabledInConfig(paths.configFile.takeIf { it.isFile }?.readText(), "ext:$TB7_PLUGIN_ID"),
            streams = r?.streams.orEmpty(),
        )
    }
    val tab = validTab(holder.tab, available) ?: r?.let { defaultSourceTab(it.streams, preferredTab(), available) } ?: SourceTab.CINEO
    LaunchedEffect(r) { if (r != null && validTab(holder.tab, available) == null) holder.tab = tab }
    val pillRequesters = remember { SourceTab.entries.associateWith { FocusRequester() } }
    fun selectTab(t: SourceTab) {
        if (holder.tab == t) return
        holder.tab = t
        holder.focusIndex = 0
        holder.listMayTakeFocus = false
        scope.launch { holder.listState.scrollToItem(0) }
    }

    LaunchedEffect(r) {
        if (!autoPick || r == null || holder.autoTried) return@LaunchedEffect
        holder.autoTried = true
        // the fingerprint of this episode / movie (or the previous episode's), matched on the results we have now:
        // a later result never switches what is already playing (autoTried)
        val remembered = SourceMemory.forResume(movie, season, episode)
        val (src, match) = resumeOrDefault(remembered?.first, r.streams, exact = remembered?.second == true)
            ?.takeIf { mayAutoplay(it.first) }
            ?: return@LaunchedEffect // nothing fitting, or a file that costs transfer: the list stays for the user to choose
        Log.d(PythonBridge.TAG, "SourcesScreen: auto-starting remembered source ${src.providerId} / ${src.host} (match=${match ?: "default"})")
        PlayerNotice.set(resumeNotice(match, src))
        play(src)
    }

    Box(Modifier.fillMaxSize().background(Ink.Base)) {
    // the film's still behind everything, darkened on the left where the list is
    AsyncImage(
        model = movie.backdropUrl,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.6f },
    )
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Ink.Base, 0.45f to Ink.Base.copy(alpha = 0.90f), 1f to Ink.Base.copy(alpha = 0.25f))))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Ink.Base.copy(alpha = 0.85f))))
    Column(Modifier.fillMaxSize().padding(horizontal = if (mobile) 16.dp else 56.dp, vertical = if (mobile) 12.dp else 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (mobile) {
                BackArrowButton(onBack)
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                if (mobile) TitleLogo(movie, Typo.Headline, maxLines = 1, maxWidth = 200.dp, maxHeight = 44.dp)
                else TitleLogo(movie, Typo.Title, maxLines = 1, maxWidth = 340.dp, maxHeight = 64.dp)
                Spacer(Modifier.height(if (mobile) 4.dp else 6.dp))
                Text(
                    if (season != null && episode != null) {
                        if (mobile) "Wybierz źródło  ·  S$season · O$episode" else "Wybierz źródło  ·  Sezon $season, odcinek $episode"
                    } else "Wybierz źródło",
                    style = if (mobile) Typo.Caption else Typo.BodySecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!searching) {
                GlassButton(if (mobile) "Odśwież" else "Szukaj ponownie", { holder.searchToken++ })
            }
        }
        Spacer(Modifier.height(if (mobile) 14.dp else 20.dp))

        // transient state banners (resolve in progress / resolve failed)
        resolving?.let {
            Row(
                Modifier.fillMaxWidth().liquidGlass(androidx.compose.foundation.shape.RoundedCornerShape(16.dp), baseAlpha = 0.9f).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spinner(size = 22.dp)
                Spacer(Modifier.width(12.dp))
                Text("Rozwiązywanie źródła…  ${it.provider}", style = Typo.Label)
            }
            Spacer(Modifier.height(12.dp))
        }
        if (checkingTransfer) {
            Row(
                Modifier.fillMaxWidth().liquidGlass(androidx.compose.foundation.shape.RoundedCornerShape(16.dp), baseAlpha = 0.9f).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spinner(size = 22.dp)
                Spacer(Modifier.width(12.dp))
                Text("Sprawdzam transfer…", style = Typo.Label)
            }
            Spacer(Modifier.height(12.dp))
        }
        resolveError?.let {
            ErrorBanner(it)
            Spacer(Modifier.height(12.dp))
        }

        when {
            holder.failure != null -> Panel(Modifier.fillMaxWidth()) {
                Text("Wyszukiwanie nie powiodło się", style = Typo.Headline, color = Ink.Danger)
                Spacer(Modifier.height(6.dp))
                Text(holder.failure!!.lines().take(4).joinToString("\n"), style = Typo.Caption, maxLines = 6)
            }
            searching -> Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spinner(size = 24.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Szukanie źródeł…", style = Typo.Label.copy(color = Ink.TextSecondary))
                }
                Spacer(Modifier.height(16.dp))
                // the shape of the list that is coming (rows pulse until the sources arrive)
                repeat(4) { i ->
                    SkeletonBox(Modifier.fillMaxWidth(if (mobile) 1f else if (i % 2 == 0) 0.62f else 0.54f).height(if (mobile) 84.dp else 62.dp), radius = 16.dp)
                    Spacer(Modifier.height(10.dp))
                }
            }
            mobile -> Column(Modifier.weight(1f).fillMaxWidth()) {
                val res = r!!
                val shown = streamsFor(tab, res.streams)
                Text("DOSTĘPNE ŹRÓDŁA", style = Typo.Overline)
                Spacer(Modifier.height(8.dp))
                SourceTabPills(res.streams, available, tab, ::selectTab, pillRequesters)
                Spacer(Modifier.height(10.dp))
                if (shown.isEmpty()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                        EmptyTabPanel(tab, onOpenProviders)
                        if (res.errors.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            ProviderErrorsCard(res.errors, onOpenProviders, Modifier.fillMaxWidth())
                        }
                    }
                } else {
                    SourceList(
                        shown, holder, seriesNote = movie.isTv, headline = headline, enabled = resolving == null, upTo = if (showTabRow(available)) pillRequesters.getValue(tab) else null,
                        footer = {
                            if (res.errors.isNotEmpty()) ProviderErrorsCard(res.errors, onOpenProviders, Modifier.fillMaxWidth().padding(top = 8.dp))
                        },
                    ) { src -> play(src) }
                }
            }
            else -> Row(Modifier.weight(1f).fillMaxWidth()) {
                val res = r!!
                val shown = streamsFor(tab, res.streams)
                // ---- left: the tabs + playable sources ----
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("DOSTĘPNE ŹRÓDŁA", style = Typo.Overline)
                        if (showTabRow(available)) Spacer(Modifier.width(18.dp))
                        SourceTabPills(res.streams, available, tab, ::selectTab, pillRequesters)
                    }
                    Spacer(Modifier.height(10.dp))
                    if (shown.isEmpty()) EmptyTabPanel(tab, onOpenProviders)
                    else SourceList(shown, holder, seriesNote = movie.isTv, headline = headline, enabled = resolving == null, upTo = if (showTabRow(available)) pillRequesters.getValue(tab) else null) { src -> play(src) }
                }
                // ---- right: provider errors, kept apart from playable sources ----
                if (res.errors.isNotEmpty()) {
                    Spacer(Modifier.width(28.dp))
                    ProviderErrorsCard(res.errors, onOpenProviders, Modifier.width(380.dp))
                }
            }
        }
    }
    }
    asking?.let { PurchaseDialog(it) }
}

/** The pending question: the source, the text, and the answer (completed by the dialog; Back = Anuluj). */
private class PurchaseAsk(val src: StreamSource, val question: String, val decision: kotlinx.coroutines.CompletableDeferred<Boolean>)

@Composable
private fun PurchaseDialog(ask: PurchaseAsk) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { cancelFocus.requestFocus() } } // the safe answer has the focus
    TvDialog(onDismiss = { ask.decision.complete(false) }, width = 760.dp) {
        Text("POTWIERDŹ POBRANIE", style = Typo.Overline.copy(color = Ink.Accent))
        Spacer(Modifier.height(8.dp))
        Text(ask.src.title, style = Typo.Headline, maxLines = 4, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(14.dp))
        Text(ask.question, style = Typo.BodySecondary)
        Spacer(Modifier.height(6.dp))
        Text("Bez odpowiedzi przez 30 s pobieranie zostanie anulowane.", style = Typo.Caption, color = Ink.TextTertiary)
        Spacer(Modifier.height(20.dp))
        Row {
            TvButton("Tak", { ask.decision.complete(true) })
            Spacer(Modifier.width(12.dp))
            TvButton("Anuluj", { ask.decision.complete(false) }, Modifier.focusRequester(cancelFocus), kind = ButtonKind.Primary)
        }
    }
}

@Composable
private fun SourceList(
    streams: List<StreamSource>,
    holder: SourcesHolder,
    seriesNote: Boolean,
    headline: String,
    enabled: Boolean,
    /** Up from the first source goes to the active tab pill. */
    upTo: FocusRequester? = null,
    /** Phone / tablet: shown after the last source (the provider errors). */
    footer: (@Composable () -> Unit)? = null,
    onClick: (StreamSource) -> Unit,
) {
    // subtitles computed once for the whole list (duplicate / sequential numbers depend on the other rows)
    val tb7Name = remember { Tb7.store.serviceName() }
    val subtitles = remember(streams) { sourceSubtitles(streams).mapIndexed { i, t -> tb7RowSubtitle(t, streams[i], tb7Name) } }
    LaunchedEffect(streams) { delay(1_500); holder.revealedToken = holder.searchToken }
    LazyColumn(
        state = holder.listState,
        overscrollEffect = null,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
    ) {
        // the language column makes room for "MULTi" only when some source on the list has it (titles stay aligned)
        val audioWidth = if (streams.any { it.multiAudio }) 168.dp else 104.dp
        itemsIndexed(streams, key = { i, s -> "$i:${s.url}" }, contentType = { _, _ -> "source" }) { i, src ->
            val fr = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                if (i == holder.focusIndex && holder.listMayTakeFocus) { withFrameNanos { }; runCatching { fr.requestFocus() } }
            }
            // first time the results arrive the cards slide up one after another
            val reveal = remember { Animatable(if (holder.revealedToken == holder.searchToken) 1f else 0f) }
            LaunchedEffect(Unit) {
                if (reveal.value < 1f) { delay(minOf(i, 8) * 70L); reveal.animateTo(1f, tween(320, easing = FastOutSlowInEasing)) }
            }
            SourceRow(
                src,
                audioWidth = audioWidth,
                seriesNote = seriesNote,
                headline = headline,
                subtitleOverride = subtitles[i],
                enabled = enabled,
                onClick = { holder.focusIndex = i; onClick(src) },
                modifier = Modifier.focusRequester(fr)
                    .let { m -> if (i == 0 && upTo != null) m.focusProperties { up = upTo } else m }
                    .onFocusChanged { if (it.isFocused) { holder.focusIndex = i; holder.listMayTakeFocus = true } }
                    .graphicsLayer { alpha = reveal.value; translationY = (1f - reveal.value) * 28.dp.toPx() },
            )
        }
        if (footer != null) item(key = "footer", contentType = "footer") { footer() }
    }
}

/** Neutral (grey) tag of a file with several audio tracks; the Settings choice "Język dźwięku w plikach MULTi" applies to it. */
private const val MULTI_TAG = "MULTi"

/** Container/stream type for the viewer ("HLS", "MP4"...). Null when unknown or not resolved yet - nothing technical is shown then. */
private fun streamType(src: StreamSource): String? {
    if (src.needsResolve) return null
    val u = src.url.lowercase()
    return when {
        ".m3u8" in u -> "HLS"
        ".mpd" in u -> "DASH"
        ".mp4" in u -> "MP4"
        ".mkv" in u -> "MKV"
        ".webm" in u -> "WebM"
        else -> null
    }
}

@Composable
private fun SourceRow(
    src: StreamSource,
    audioWidth: androidx.compose.ui.unit.Dp,
    seriesNote: Boolean,
    headline: String,    // movie title (+ "S{se}E{ep}" for series) - same for all cards
    subtitleOverride: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // the real quality / subtitles of a direct HLS stream (its playlist is read in the background), else the provider's label
    val probe by androidx.compose.runtime.produceState<ProbeInfo?>(null, src.url) { value = StreamProbe.probe(src) }
    val quality = probe?.quality?.takeIf { it.isNotBlank() } ?: src.quality
    val subs = subtitleLangs(src, probe)
    val subsLabel = if (subs.isEmpty()) null else "Napisy " + subs.take(3).joinToString(" ")
    // Matte tile (#15171E). Focus = slightly lighter fill (#222631) + a clean light 1.5 dp rim; no glow, barely any scaling.
    LiquidPill(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        restFill = GlassBase.copy(alpha = 0.88f),
        focusedFill = Ink.SurfaceHigh,
        restContent = Color.White,
        focusedContent = Ink.TextPrimary,
        restRim = 0.08f,
        focusedScale = 1.01f,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
        fillContent = true,
    ) { _ ->
        if (LocalMobile.current) {
            // phone: the title over the full width, the tags in a line below it
            Column(Modifier.weight(1f)) {
                Text(headline, style = Typo.Label.copy(fontWeight = FontWeight.Bold, color = Ink.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                SubtitleWithSize(subtitleOverride, src.size)
                DebugFileName(src)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (quality.isNotBlank()) GlassTag(quality, accent = if (qualityRank(quality) <= 1) Ink.AccentSoft else null)
                    val audio = audioLabel(src)
                    if (audio.isNotBlank()) GlassTag(audio, accent = if (isAiLector(src)) Ink.Warning else if (audioRank(src) == 0) Ink.Success else null)
                    if (src.multiAudio) GlassTag(MULTI_TAG)
                    subsLabel?.let { GlassTag(it, accent = if ("PL" in subs) Ink.Accent else null) }
                    streamType(src)?.let { GlassTag(it) }
                    if (src.unencrypted) GlassTag("bez szyfrowania")
                    if (seriesNote && !src.episodeAware) GlassTag("bez odcinka")
                }
            }
        } else {
        // fixed tag columns keep the titles aligned; an unknown quality / language leaves its column empty (no "?" / "—")
        Box(Modifier.width(62.dp), contentAlignment = Alignment.CenterStart) {
            if (quality.isNotBlank()) GlassTag(quality, accent = if (qualityRank(quality) <= 1) Ink.AccentSoft else null)
        }
        Row(Modifier.width(audioWidth), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val audio = audioLabel(src)
            if (audio.isNotBlank()) GlassTag(audio, accent = if (isAiLector(src)) Ink.Warning else if (audioRank(src) == 0) Ink.Success else null)
            if (src.multiAudio) GlassTag(MULTI_TAG)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(headline, style = Typo.Label.copy(fontWeight = FontWeight.Bold, color = Ink.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            SubtitleWithSize(subtitleOverride, src.size)
            DebugFileName(src)
        }
        Spacer(Modifier.width(12.dp))
        if (seriesNote && !src.episodeAware) {
            // the provider does not take season/episode: its sources are series-level
            GlassTag("bez wyboru odcinka")
            Spacer(Modifier.width(8.dp))
        }
        subsLabel?.let {
            GlassTag(it, accent = if ("PL" in subs) Ink.Accent else null)
            Spacer(Modifier.width(8.dp))
        }
        streamType(src)?.let { GlassTag(it) }
        if (src.unencrypted) {
            Spacer(Modifier.width(8.dp))
            GlassTag("bez szyfrowania")
        }
        }
    }
}

/** "tb7 · POBIERAJ" and, after it, " · 9,74 GB" in grey. */
/**
 * The source's full file / torrent name, for checking language labels: the provider's `file_name` / `filename` /
 * `name` (in resolve_data or the source), and for the user's own TorBox files the file name itself. "" = none.
 */
internal fun sourceFileName(src: StreamSource): String {
    fun pick(o: JSONObject?): String =
        listOf("file_name", "filename", "name").firstNotNullOfOrNull { k -> o?.optString(k)?.trim()?.takeIf { it.isNotEmpty() } }.orEmpty()
    val rd = runCatching { JSONObject(src.resolveData) }.getOrNull()
    val raw = runCatching { JSONObject(src.rawJson) }.getOrNull()
    pick(rd).ifEmpty { pick(raw) }.let { if (it.isNotEmpty()) return it }
    // own TorBox files ("Moje pliki"): the title is the file name
    return if (src.providerId == TorBox.PROVIDER_ID && rd?.has("file") == true) src.title else ""
}

/** DEBUG builds only: the full file name under the row's caption (grey, smaller, up to 2 lines). Release: nothing. */
@Composable
private fun DebugFileName(src: StreamSource) {
    if (!BuildConfig.DEBUG) return
    val name = remember(src) { sourceFileName(src) }
    if (name.isEmpty()) return
    Text(name, style = Typo.Caption.copy(fontSize = 11.sp, color = Ink.TextTertiary), maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun SubtitleWithSize(subtitle: String, size: String) {
    val (main, extra) = rowSubtitleParts(subtitle, size)
    if (extra == null) { Text(main, style = Typo.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis); return }
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            append(main)
            pushStyle(androidx.compose.ui.text.SpanStyle(color = Ink.TextTertiary)); append(extra); pop()
        },
        style = Typo.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ErrorBanner(message: String) {
    Row(
        Modifier.fillMaxWidth()
            .background(Ink.Danger.copy(alpha = 0.12f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text("⚠", style = Typo.Label, color = Ink.Danger)
        Spacer(Modifier.width(10.dp))
        Text(message, style = Typo.Label, color = Ink.Danger, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ProviderErrorsCard(errors: List<ProviderError>, onOpenProviders: () -> Unit, modifier: Modifier = Modifier) {
    Panel(modifier) {
        Text("BŁĘDY DOSTAWCÓW  ·  ${errors.size}", style = Typo.Overline, color = Ink.Danger)
        Spacer(Modifier.height(12.dp))
        errors.take(6).forEach { err ->
            Text(err.provider.removePrefix("ext:"), style = Typo.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(humanizeProviderError(err.error), style = Typo.Caption, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
        }
        if (errors.size > 6) {
            Text("+${errors.size - 6} więcej (szczegóły w logcat, tag TVPlayer)", style = Typo.Caption, color = Ink.TextTertiary)
            Spacer(Modifier.height(12.dp))
        }
        TvButton("Otwórz Dostawców", onOpenProviders, compact = true)
    }
}

/** "Cineo · 12" / "TorBox · 58" / "TB7 · 0": the pills on offer, also with a count of 0 (the list then says why). */
@Composable
private fun SourceTabPills(streams: List<StreamSource>, available: List<SourceTab>, selected: SourceTab, onSelect: (SourceTab) -> Unit, requesters: Map<SourceTab, FocusRequester>) {
    if (!showTabRow(available)) return // a single category: no pills
    val counts = tabCounts(streams)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        for (t in available) {
            CategoryChip(tabLabel(t, counts[t] ?: 0, Tb7.store.serviceName()), selected = t == selected, onClick = { onSelect(t) }, modifier = Modifier.focusRequester(requesters.getValue(t)),
                // focus alone switches the category (no OK needed); the same pill keeps focus, only the list below changes
                onFocusChange = { if (it && shouldSwitchTab(selected, t)) onSelect(t) })
        }
    }
}

/** A short message instead of an empty list. */
@Composable
private fun EmptyTabPanel(tab: SourceTab, onOpenProviders: () -> Unit) {
    val (title, text) = emptyTabMessage(tab, TorBox.apiKey.isNotBlank(), Tb7.store.serviceName())
    Panel(Modifier.fillMaxWidth()) {
        Text(title, style = Typo.Headline)
        Spacer(Modifier.height(6.dp))
        Text(text, style = Typo.BodySecondary)
        if (tab == SourceTab.CINEO) {
            Spacer(Modifier.height(16.dp))
            TvButton("Otwórz Dostawców", onOpenProviders, kind = ButtonKind.Primary)
        }
    }
}
