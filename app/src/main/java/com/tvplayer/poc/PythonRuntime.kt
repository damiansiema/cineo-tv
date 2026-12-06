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

    /** Fire and forget, low thread priority so it does not compete with rendering. Errors surface at the real call. */
    fun prewarm() {
        if (Python.isStarted()) return
        scope.launch {
            val t = Thread.currentThread()
            val old = t.priority
            t.priority = Thread.MIN_PRIORITY
            try { get() } catch (e: Throwable) { Log.w(PythonBridge.TAG, "PythonRuntime: prewarm failed", e) } finally { t.priority = old }
        }
    }
}

/** Replaces PyApplication: the app starts without touching Python. */
class CineoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PythonRuntime.init(this)
        Net.init(cacheDir)
    }
}
