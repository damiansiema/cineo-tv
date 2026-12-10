package com.tvplayer.poc

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.concurrent.Executors

/**
 * The user's taste (`<filesDir>/taste.json`): thumbs up / down and notes per title, and the last title watched to the
 * end (the "Bo obejrzałeś…" row). Observable Compose state; writes happen on a background thread.
 */
object Taste {
    private var file: File? = null
    private val io = Executors.newSingleThreadExecutor()

    var ratings by mutableStateOf<List<Rating>>(emptyList())
        private set
    var lastFinished by mutableStateOf<Movie?>(null)
        private set

    @Synchronized
    fun init(filesDir: File) {
        if (file != null) return
        val f = File(filesDir, "taste.json").also { file = it }
        try {
            if (f.isFile) TasteLogic.fromJson(f.readText()).let { ratings = it.ratings; lastFinished = it.lastFinished }
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "Taste: unreadable ${f.name}, starting empty", t)
        }
    }

    fun of(m: Movie): Rating? = ratings.firstOrNull { it.key == TasteLogic.key(m) }
    fun isDisliked(m: Movie) = of(m)?.disliked == true
    val liked get() = TasteLogic.liked(ratings)
    val disliked get() = TasteLogic.disliked(ratings)

    @Synchronized
    fun rate(m: Movie, value: Int) { ratings = TasteLogic.rate(ratings, m, value, System.currentTimeMillis()); persist() }

    /** Called when a movie / episode is watched to the end (or marked as watched). */
    @Synchronized
    fun noteFinished(m: Movie) {
        if (lastFinished?.let { TasteLogic.key(it) } == TasteLogic.key(m)) return
        lastFinished = m.copy(seasons = emptyList())
        persist()
    }

    private fun persist() {
        val f = file ?: return
        val json = TasteLogic.toJson(ratings, lastFinished)
        io.execute {
            try {
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(json)
                if (!tmp.renameTo(f)) { f.writeText(json); tmp.delete() }
            } catch (t: Throwable) {
                Log.w(PythonBridge.TAG, "Taste: write failed", t)
            }
        }
    }
}

/** Small settings: the home screen's genre rows and banner, recent searches, the picture mode (SharedPreferences, observable). */
object Prefs {
    private const val WEAK_DEVICE_BYTES = 2_500L * 1024 * 1024
    private var prefs: SharedPreferences? = null

    var homeGenres by mutableStateOf(HomeGenres.DEFAULT)
        private set
    var recentSearches by mutableStateOf<List<String>>(emptyList())
        private set
    /** The player's picture mode (remembered for all videos). */
    var aspect by mutableStateOf(AspectMode.DEFAULT)
        private set
    /** The big "Polecane" banner on top of Home (off by default: more rows visible at once). */
    var showHero by mutableStateOf(false)
        private set
    /** Slow movement of the background still on the details screen (can be switched off on weaker TVs). */
    var motion by mutableStateOf(true)
        private set
    /** The short Cineo chime when the app starts. */
    var startupSound by mutableStateOf(true)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("cineo_prefs", Context.MODE_PRIVATE).also { prefs = it }
        homeGenres = HomeGenres.parse(p.getString("home_genres", null))
        recentSearches = RecentSearches.parse(p.getString("recent_searches", null))
        aspect = AspectMode.parse(p.getString("aspect_mode", null))
        showHero = p.getBoolean("home_hero", false)
        motion = p.getBoolean("bg_motion", !weakDevice(context))
        startupSound = p.getBoolean("startup_sound", true)
    }

    /** Low-RAM TVs (or under ~2.5 GB of memory) start with the background movement off; the button can turn it on. */
    private fun weakDevice(context: Context): Boolean = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val mem = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        am.isLowRamDevice || mem.totalMem < WEAK_DEVICE_BYTES
    }.getOrDefault(false)

    fun toggleGenre(key: String) {
        homeGenres = HomeGenres.toggle(homeGenres, key)
        prefs?.edit()?.putString("home_genres", HomeGenres.serialize(homeGenres))?.apply()
    }

    fun addSearch(query: String) {
        recentSearches = RecentSearches.add(recentSearches, query)
        prefs?.edit()?.putString("recent_searches", RecentSearches.serialize(recentSearches))?.apply()
    }

    fun chooseAspect(mode: AspectMode) {
        aspect = mode
        prefs?.edit()?.putString("aspect_mode", mode.name)?.apply()
    }

    fun toggleHero() {
        showHero = !showHero
        prefs?.edit()?.putBoolean("home_hero", showHero)?.apply()
    }

    fun toggleStartupSound() {
        startupSound = !startupSound
        prefs?.edit()?.putBoolean("startup_sound", startupSound)?.apply()
    }

    fun toggleMotion() {
        motion = !motion
        prefs?.edit()?.putBoolean("bg_motion", motion)?.apply()
    }

    fun clearSearches() {
        recentSearches = emptyList()
        prefs?.edit()?.remove("recent_searches")?.apply()
    }
}
