package com.tvplayer.poc

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

/** "Moja lista": movies and series saved from the details screen (`<filesDir>/my_list.json`), newest first. */
object MyList {
    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor()

    var items by mutableStateOf<List<Movie>>(emptyList())
        private set

    @Synchronized
    fun init(filesDir: File) {
        if (file != null) return
        val f = File(filesDir, "my_list.json").also { file = it }
        items = try {
            if (f.isFile) JSONArray(f.readText()).let { a -> List(a.length()) { TmdbParse.movieFromJson(a.getJSONObject(it)) } } else emptyList()
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "MyList: unreadable ${f.name}, starting empty", t)
            emptyList()
        }
    }

    fun contains(m: Movie) = items.any { it.id == m.id && it.mediaType == m.mediaType }

    @Synchronized
    fun toggle(m: Movie) {
        items = if (contains(m)) items.filterNot { it.id == m.id && it.mediaType == m.mediaType }
        else listOf(m.copy(seasons = emptyList())) + items
        val json = JSONArray().also { a -> items.forEach { a.put(TmdbParse.movieToJson(it)) } }.toString()
        val f = file ?: return
        io.execute {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "MyList: write failed", t)
            }
        }
    }
}
