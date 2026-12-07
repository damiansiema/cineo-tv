package com.tvplayer.poc

import android.util.Log
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A TMDb list loaded page by page (20 items each) as the user scrolls towards its end, instead of everything
 * up front. Only the metadata grows: rows and grids are lazy, so posters are fetched just for the tiles on screen.
 */
@Stable
class PagedList(
    val endpoint: String,
    private val maxPages: Int = 500,
    /** Instead of a TMDb list endpoint: any page source (e.g. "Polecane dla Ciebie", merged from several lists). */
    private val source: (suspend (page: Int) -> Tmdb.Page)? = null,
) {
    var items by mutableStateOf<List<Movie>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var loadedPages = 0
    private var totalPages = Int.MAX_VALUE
    private val mutex = Mutex()

    val endReached get() = loadedPages >= minOf(totalPages, maxPages)

    /** Loads the next page; a call made while another is running waits and then loads the one after. */
    suspend fun loadNext(): Boolean = mutex.withLock {
        if (endReached) return true
        loading = true
        error = null
        try {
            val p = source?.invoke(loadedPages + 1) ?: Tmdb.page(endpoint, loadedPages + 1)
            totalPages = p.totalPages
            loadedPages++
            items = (items + p.items).distinctBy { it.mediaType to it.id }
            true
        } catch (e: CancellationException) {
            throw e // the tab / category was left mid-request: the next visit simply asks again
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "PagedList: page ${loadedPages + 1} of $endpoint failed", t)
            error = t.message ?: t.toString()
            false
        } finally {
            loading = false
        }
    }
}

/** How close to the end (in items) a row / grid has to be scrolled before the next page is requested. */
private const val PREFETCH_ITEMS = 8

/** Loads the next page of [list] whenever the last visible item of the row gets near the end. */
@Composable
fun LoadMoreEffect(state: LazyListState, list: PagedList, extraItems: Int = 0) {
    LaunchedEffect(state, list) {
        // the item count is part of the key: when a page arrives and we are still near the end, ask for another
        snapshotFlow {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            Pair(info.totalItemsCount > 0 && last >= info.totalItemsCount - extraItems - PREFETCH_ITEMS, info.totalItemsCount)
        }.filter { it.first && !list.endReached && list.error == null }.collect { list.loadNext() }
    }
}

@Composable
fun LoadMoreEffect(state: LazyGridState, list: PagedList, extraItems: Int = 0) {
    LaunchedEffect(state, list) {
        snapshotFlow {
            val info = state.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            Pair(info.totalItemsCount > 0 && last >= info.totalItemsCount - extraItems - 2 * PREFETCH_ITEMS, info.totalItemsCount)
        }.filter { it.first && !list.endReached && list.error == null }.collect { list.loadNext() }
    }
}
