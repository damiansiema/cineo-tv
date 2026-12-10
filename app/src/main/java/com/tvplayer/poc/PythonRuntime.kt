package com.tvplayer.poc

import android.app.Application
import android.util.Log
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Starts Chaquopy on demand instead of in `Application.onCreate` (PyApplication did it synchronously on the main
 * thread, before the first frame; after an update it also unpacks ~10 MB of assets). Everything that needs Python goes
 * through [get]; [prewarm] starts it quietly in the background when the user is likely to need it soon.
 */
object PythonRuntime {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var app: Application? = null

    fun init(application: Application) { app = application }

    /** The started interpreter; the first caller starts it, concurrent callers wait for that. */
    suspend fun get(): Python = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!Python.isStarted()) {
                val t0 = System.currentTimeMillis()
                Python.start(AndroidPlatform(checkNotNull(app) { "PythonRuntime.init() was not called" }))
                Log.d(PythonBridge.TAG, "PythonRuntime: started in ${System.currentTimeMillis() - t0}ms")
            }
            Python.getInstance()
        }
    }

    /**
     * Fire and forget, slightly below normal priority. Not the minimum: when the user opens the sources while this is
     * still running, the real call waits for it on the mutex, so a starved prewarm would delay the sources too.
     * Errors surface at the real call.
     */
    fun prewarm() {
        if (Python.isStarted()) return
        scope.launch {
            val t = Thread.currentThread()
            val old = t.priority
            t.priority = Thread.NORM_PRIORITY - 1
            try { get() } catch (e: Throwable) { Log.w(PythonBridge.TAG, "PythonRuntime: prewarm failed", e) } finally { t.priority = old }
        }
    }

    /**
     * Starts Python right now on a background thread at normal priority: as early as the old synchronous start, but
     * the main thread stays free, so the start screen draws and animates at once. Anything that needs Python meanwhile
     * waits for this start on the mutex.
     */
    fun startNow() {
        if (Python.isStarted()) return
        scope.launch {
            try { get() } catch (e: Throwable) { Log.w(PythonBridge.TAG, "PythonRuntime: start failed, retried on first use", e) }
        }
    }
}

/**
 * Starts Python together with the app, like PyApplication did before 1.2 (the source search is ready the moment the
 * user picks a movie, also from "Kontynuuj oglądanie" or the launcher row), but in the background instead of blocking
 * the first frame.
 */
class CineoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PythonRuntime.init(this)
        Net.init(cacheDir)
        // Python is started once the start animation has played (see MainShell / MobileShell): starting it here
        // competed with the logo animation for the CPU and made it stutter on TVs. Anything that needs it earlier
        // (a launcher "Play Next" card) starts it on first use.
    }
}
