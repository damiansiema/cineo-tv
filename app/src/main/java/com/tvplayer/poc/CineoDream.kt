package com.tvplayer.poc

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.service.dreams.DreamService
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.ImageLoader
import coil3.asDrawable
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * The Android TV screensaver "Cineo" (Settings > Device > Screen saver): backdrops of this week's popular movies and
 * series with title, year and score, crossfading every [SLIDE_MS]. Plain views (a DreamService has no Compose host).
 */
class CineoDream : DreamService() {
    private var scope: CoroutineScope? = null
    private lateinit var images: Array<ImageView>
    private lateinit var title: TextView
    private lateinit var meta: TextView
    private lateinit var overview: TextView
    private lateinit var clock: TextView
    private var front = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        isScreenBright = false // dimmed: it is a screensaver
        setContentView(buildLayout())
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main).also { scope = it }
        s.launch { while (isActive) { clock.text = PlayerLogic.clock(LocalTime.now()); delay(10_000) } }
        s.launch { slideshow() }
    }

    override fun onDreamingStopped() {
        scope?.cancel()
        scope = null
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        scope = null
        super.onDetachedFromWindow()
    }

    private suspend fun slideshow() {
        val items = try {
            Tmdb.list("trending/all/week?language=pl-PL", pages = 2).filter { it.backdropPath != null }.shuffled()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.w(PythonBridge.TAG, "CineoDream: catalog failed", t)
            emptyList()
        }
        if (items.isEmpty()) { title.text = "Cineo"; meta.text = "Brak połączenia z katalogiem"; return }
        val loader = ImageLoader.Builder(this)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { Net.client })) }
            .build()
        var i = 0
        while (scope?.isActive == true) {
            val m = items[i % items.size]
            i++
            val result = loader.execute(ImageRequest.Builder(this).data("https://image.tmdb.org/t/p/w1280${m.backdropPath}").build())
            val drawable = (result as? SuccessResult)?.image?.asDrawable(resources)
            if (drawable == null) { delay(3_000); continue } // offline / missing picture: try the next one, calmly
            show(m, drawable)
            delay(SLIDE_MS)
        }
    }

    private fun show(m: Movie, drawable: android.graphics.drawable.Drawable) {
        val next = images[1 - front]
        val cur = images[front]
        next.setImageDrawable(drawable)
        next.alpha = 0f
        next.animate().alpha(1f).setDuration(FADE_MS).start()
        cur.animate().alpha(0f).setDuration(FADE_MS).start()
        front = 1 - front
        title.text = m.title
        meta.text = listOfNotNull(
            m.year.takeIf { it.isNotBlank() },
            if (m.rating > 0) "★ %.1f".format(m.rating) else null,
            if (m.isTv) "Serial" else "Film",
        ).joinToString("  ·  ")
        overview.text = m.overview
    }

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun text(sizeSp: Float, color: Int, maxLines: Int = 1) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        this.maxLines = maxLines
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    private fun buildLayout(): FrameLayout {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val match = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        images = Array(2) {
            ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }.also { root.addView(it, match) }
        }
        // scrim: the text stays legible on bright pictures
        root.addView(
            android.view.View(this).apply {
                background = GradientDrawable(
                    GradientDrawable.Orientation.BOTTOM_TOP,
                    intArrayOf(Color.argb(235, 0, 0, 0), Color.argb(90, 0, 0, 0), Color.TRANSPARENT),
                )
            },
            match,
        )
        title = text(34f, Color.WHITE, maxLines = 2)
        meta = text(16f, Color.rgb(200, 203, 212))
        overview = text(15f, Color.rgb(170, 174, 186), maxLines = 2)
        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(12f, Color.rgb(255, 140, 60)).apply { text = "CINEO  ·  NA CZASIE"; letterSpacing = 0.12f })
            addView(title)
            addView(meta)
            addView(overview)
        }
        root.addView(info, FrameLayout.LayoutParams(dp(640), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = dp(64); bottomMargin = dp(52)
        })
        clock = text(28f, Color.WHITE)
        root.addView(clock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END).apply {
            rightMargin = dp(56); topMargin = dp(40)
        })
        return root
    }

    private companion object {
        const val SLIDE_MS = 12_000L
        const val FADE_MS = 1_500L
    }
}
