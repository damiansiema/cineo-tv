package com.tvplayer.poc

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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import com.tvplayer.poc.ui.Typo
import kotlinx.coroutines.launch

/** Survives navigation to the player / Providers and back: results are not searched again, focus + scroll are restored. */
@Stable
class SourcesHolder {
    var result by mutableStateOf<StreamsResult?>(null)
    var failure by mutableStateOf<String?>(null)
    var focusIndex by mutableIntStateOf(0)
    var searchToken by mutableIntStateOf(0)   // bump to search again
    var loadedToken: Int = -1
    val listState = LazyListState()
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
) {
    // Card headlines: movie title (movies) or title + S{se}E{ep} (series), e.g. "Mentalista S1E1".
    // Same for every source card of this movie; provider numbering goes to the subtitle.
    val headline = if (movie.isTv && season != null && episode != null) {
        "${movie.title} S${season}E${episode}"
    } else movie.title
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val paths = remember { ProviderPaths(ctx.filesDir) }
    var resolving by remember { mutableStateOf<StreamSource?>(null) }
    var resolveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(holder.searchToken) {
        if (holder.loadedToken == holder.searchToken) return@LaunchedEffect // already searched (returned from player)
        holder.loadedToken = holder.searchToken
        holder.result = null
        holder.failure = null
        holder.focusIndex = 0
        try {
            // Make sure we have imdb_id/original_title even if the user clicked "Odtwórz" before DetailsScreen finished.
            var m = movie
            if (m.imdbId.isBlank()) {
                Log.d(PythonBridge.TAG, "SourcesScreen: imdb_id missing for tmdb_id=${m.id}, fetching TMDb details")
                m = try {
                    Tmdb.details(m).also { Log.d(PythonBridge.TAG, "SourcesScreen: details -> imdb_id='${it.imdbId}' original_title='${it.originalTitle}'") }
                } catch (t: Throwable) {
                    Log.w(PythonBridge.TAG, "SourcesScreen: TMDb details failed, searching without imdb_id", t)
                    m
                }
            }
            holder.result = PythonBridge.findStreams(m, paths, season, episode)
        } catch (e: kotlinx.coroutines.CancellationException) {
            holder.loadedToken = -1 // interrupted (e.g. the screen was left): search again next time
            throw e
        } catch (t: Throwable) {
            holder.failure = t.stackTraceToString()
        }
    }

    val r = holder.result
    val searching = r == null && holder.failure == null

    Column(Modifier.fillMaxSize().background(Ink.Base).padding(horizontal = 56.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Wybierz źródło", style = Typo.Title)
                Text(
                    if (season != null && episode != null) "${movie.title}  ·  Sezon $season, odcinek $episode" else movie.title,
                    style = Typo.BodySecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!searching) {
                GlassButton("Szukaj ponownie", { holder.searchToken++ })
            }
        }
        Spacer(Modifier.height(20.dp))

        // transient state banners (resolve in progress / resolve failed)
        resolving?.let {
            Row(
                Modifier.fillMaxWidth().background(Ink.Surface, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Spinner(size = 22.dp)
                Spacer(Modifier.width(12.dp))
                Text("Rozwiązywanie źródła…  ${it.provider}", style = Typo.Label)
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
            searching -> Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
                Spinner(size = 28.dp)
                Spacer(Modifier.width(14.dp))
                PulseText("Szukanie źródeł…")
            }
            else -> Row(Modifier.weight(1f).fillMaxWidth()) {
                val res = r!!
                // ---- left: playable sources ----
                Column(Modifier.weight(1f)) {
                    Text("DOSTĘPNE ŹRÓDŁA  ·  ${res.streams.size}", style = Typo.Overline)
                    Spacer(Modifier.height(10.dp))
                    if (res.streams.isEmpty()) {
                        Panel(Modifier.fillMaxWidth()) {
                            Text("Nie znaleziono źródeł", style = Typo.Headline)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Włącz więcej dostawców albo dodaj nowego w ekranie Dostawcy.",
                                style = Typo.BodySecondary,
                            )
                            Spacer(Modifier.height(16.dp))
                            TvButton("Otwórz Dostawców", onOpenProviders, kind = ButtonKind.Primary)
                        }
                    } else {
                        SourceList(res.streams, holder, seriesNote = movie.isTv, headline = headline, enabled = resolving == null) { src ->
                            if (resolving != null) return@SourceList // block repeated clicks while resolving
                            resolveError = null
                            if (!src.needsResolve) {
                                onSelect(src)
                            } else {
                                resolving = src
                                scope.launch {
                                    try {
                                        onSelect(PythonBridge.resolve(src, paths))
                                    } catch (t: Throwable) {
                                        resolveError = "Nie udało się rozwiązać źródła (${src.provider}): " +
                                            (t.message ?: t.toString()).lines().first().take(200)
                                    }
                                    resolving = null
                                }
                            }
                        }
                    }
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

@Composable
private fun SourceList(
    streams: List<StreamSource>,
    holder: SourcesHolder,
    seriesNote: Boolean,
    headline: String,
    enabled: Boolean,
    onClick: (StreamSource) -> Unit,
) {
    // subtitles computed once for the whole list: providers without own "#N" get
    // sequential per-provider numbers ("provider #1")
    val subtitles = remember(streams) { sourceSubtitles(streams) }
    LazyColumn(
        state = holder.listState,
        overscrollEffect = null,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 8.dp, horizontal = 6.dp),
    ) {
        itemsIndexed(streams, key = { i, s -> "$i:${s.url}" }, contentType = { _, _ -> "source" }) { i, src ->
            val fr = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                if (i == holder.focusIndex) { withFrameNanos { }; runCatching { fr.requestFocus() } }
            }
            SourceRow(
                src,
                seriesNote = seriesNote,
                headline = headline,
                subtitleOverride = subtitles[i],
                enabled = enabled,
                onClick = { holder.focusIndex = i; onClick(src) },
                modifier = Modifier.focusRequester(fr).onFocusChanged { if (it.isFocused) holder.focusIndex = i },
            )
        }
    }
}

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
    seriesNote: Boolean,
    headline: String,    // movie title (+ "S{se}E{ep}" for series) - same for all cards
    subtitleOverride: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Matte tile (#15171E). Focus = slightly lighter fill (#222631) + a clean light 1.5 dp rim; no glow, barely any scaling.
    LiquidPill(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        restFill = GlassBase.copy(alpha = 0.88f),
        focusedFill = Color(0xFF222631),
        restContent = Color.White,
        focusedContent = Color.White,
        restRim = 0.08f,
        focusedRim = 0.75f,
        focusedRimWidth = 1.5.dp,
        focusedScale = 1.01f,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 13.dp),
        fillContent = true,
    ) { _ ->
        // fixed tag columns keep the titles aligned; an unknown quality / language leaves its column empty (no "?" / "—")
        Box(Modifier.width(62.dp), contentAlignment = Alignment.CenterStart) {
            if (src.quality.isNotBlank()) GlassTag(src.quality, accent = if (qualityRank(src.quality) <= 1) Ink.AccentSoft else null)
        }
        Box(Modifier.width(98.dp), contentAlignment = Alignment.CenterStart) {
            if (src.language.isNotBlank()) GlassTag(src.language, accent = if (languageRank(src.language) == 0) Ink.Success else null)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(headline, style = Typo.Label.copy(fontWeight = FontWeight.Bold, color = Ink.TextPrimary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitleOverride, style = Typo.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
        if (seriesNote && !src.episodeAware) {
            // the provider does not take season/episode: its sources are series-level
            GlassTag("bez wyboru odcinka")
            Spacer(Modifier.width(8.dp))
        }
        streamType(src)?.let { GlassTag(it) }
    }
}

/**
 * Final subtitles for the whole list: "<provider lowercase> #N". Providers that
 * already number their sources ("Name #5 (embed)") keep that number;
 * the others get sequential numbers per provider in list order ("name #1");
 * "(embed)" markers are carried over.
 */
internal fun sourceSubtitles(streams: List<StreamSource>): List<String> {
    val counters = HashMap<String, Int>()
    return streams.map { src ->
        val prov = src.provider.ifBlank {
            src.providerId.removePrefix("ext:").ifBlank { "źródło" }
        }
        val name = prov.lowercase()
        val numbered = Regex("#\\s*([0-9]+)").find(src.title)
        val num = numbered?.groupValues?.get(1)
            ?: counters.merge(name, 1, Int::plus)?.toString()
            ?: "1"
        val embedTag = if (Regex("\\(embed\\)").containsMatchIn(src.title)) " (embed)" else ""
        "$name #$num$embedTag"
    }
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

/** Turns raw provider exceptions into something a human can act on. */
internal fun humanizeProviderError(raw: String): String {
    val e = raw.lowercase()
    return when {
        listOf("login", "logowan", "zalog", "hasł", "haslo", "password", "credential", "unauthor", "401", "403", "brak danych")
            .any { it in e } -> "Brak logowania lub odmowa dostępu. Skonfiguruj dane (⚙) w ekranie Dostawcy."
        "timeout" in e -> "Przekroczono czas oczekiwania."
        listOf("host", "resolveurl", "hoster").any { it in e } -> "Błąd hostera: " + raw.lines().first().take(110)
        else -> raw.lines().first().take(140)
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
