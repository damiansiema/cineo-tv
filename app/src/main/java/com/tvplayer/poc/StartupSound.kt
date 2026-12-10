package com.tvplayer.poc

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * The Cineo sound on start (res/raw/cineo_intro.wav): a dark hit with a low drone that holds while the logo is on
 * screen. [prepare] decodes it in the background as the app starts (nothing on the main thread before the first
 * frame), [play] starts it together with the logo animation, [fadeOut] ends it softly when the logo goes away.
 */
object StartupSound {
    private const val VOLUME = 0.8f
    private var pool: SoundPool? = null
    private var soundId = 0
    @Volatile private var loaded = false
    @Volatile private var wanted = false
    private var streamId = 0
    private var finished = false
    private val main = Handler(Looper.getMainLooper())

    fun prepare(context: Context) {
        if (pool != null) return
        runCatching {
            val p = SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .build()
            pool = p
            // decoded on SoundPool's own thread; a play() asked for before that starts as soon as it is ready
            p.setOnLoadCompleteListener { _, _, status ->
                main.post {
                    loaded = status == 0
                    if (loaded && wanted && !finished) start()
                }
            }
            soundId = p.load(context, R.raw.cineo_intro, 1)
        }.onFailure { Log.w(PythonBridge.TAG, "StartupSound", it) }
    }

    /** Starts with the logo (main thread). Once per app start. */
    fun play() {
        if (finished || wanted) return
        wanted = true
        if (loaded) start()
    }

    private fun start() {
        val p = pool ?: return
        if (streamId != 0) return
        streamId = p.play(soundId, VOLUME, VOLUME, 1, 0, 1f)
    }

    /** Fades out over [ms] and frees the sound (also when it never started). */
    fun fadeOut(ms: Long = 450) {
        if (finished) return
        finished = true
        val p = pool ?: return
        val id = streamId
        val steps = 15
        for (i in 1..steps) {
            main.postDelayed({
                runCatching {
                    if (i < steps) { val v = VOLUME * (1f - i.toFloat() / steps); if (id != 0) p.setVolume(id, v, v) }
                    else { if (id != 0) p.stop(id); p.release(); pool = null }
                }
            }, ms * i / steps)
        }
    }
}
