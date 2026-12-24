package com.fskeyboard.ime.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.view.View
import com.fskeyboard.ime.ui.ThemeBackdropDrawable
import com.fskeyboard.ime.ui.ThemeSpec
import java.io.File
import java.util.concurrent.Executors

/**
 * Small pictures of themes, drawn by the same [ThemePreview] (and so the same keyboard view) the
 * editor shows. One view is built and reused. A picture is drawn again only when the theme, the
 * side or the photo folder is not one that was drawn before, so scrolling the list costs nothing.
 */
internal class ThemeThumbnails(private val context: Context) {
    private val preview = ThemePreview(context).apply {
        // The bubble is a window of its own. A picture does not need it.
        setActive(false)
        backdrop.loadsItself = false
    }
    private val main = Handler(Looper.getMainLooper())
    private var released = false

    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > MAX_PICTURES
    }

    private fun keyOf(spec: ThemeSpec, night: Boolean, dir: File): String =
        spec.encode() + "|" + night + "|" + dir.path

    /** The picture if it was drawn before. */
    fun cached(spec: ThemeSpec, night: Boolean, dir: File): Bitmap? = cache[keyOf(spec, night, dir)]

    /**
     * Gives [done] the picture of [spec], drawn now, or after the background photo is read on
     * another thread. [dir] is where the theme's own photo is. Null when it cannot be drawn.
     * Call on the main thread; [done] comes there too, and not after [release].
     */
    fun request(spec: ThemeSpec, night: Boolean, dir: File, done: (Bitmap?) -> Unit) {
        if (released) return
        val key = keyOf(spec, night, dir)
        val ready = cache[key]
        if (ready != null) {
            done(ready)
            return
        }
        val height = prepare(spec, night, dir)
        val params = preview.backdrop.current
        val source = params?.source
        if (height <= 0 || params == null || source == null) {
            done(if (height > 0) draw(key, height, null) else null)
            return
        }
        // The backdrop only gets its bounds when it is drawn, so the size comes from the view it fills.
        val w = preview.virtualWidth()
        val h = preview.virtualHeight()
        if (w <= 0 || h <= 0) {
            done(draw(key, height, null))
            return
        }
        READER.execute {
            val photo = try {
                ThemeBackdropDrawable.render(context.applicationContext, params, source, w, h)
            } catch (error: Exception) {
                null
            } catch (error: OutOfMemoryError) {
                null
            }
            main.post {
                // Another theme may have used the view since, so it is set up again.
                if (!released) done(draw(key, prepare(spec, night, dir), photo))
                photo?.recycle()
            }
        }
    }

    /** Sets the view up for [spec] and lays it out. Gives the picture's height, or 0. */
    private fun prepare(spec: ThemeSpec, night: Boolean, dir: File): Int = try {
        val metrics = context.resources.displayMetrics
        // The keyboard is laid out as wide as a phone held upright, then shrunk to the picture.
        preview.virtualWidthPx = minOf(metrics.widthPixels, metrics.heightPixels)
        preview.bind(spec, night, false, PreviewPanel.ZHUYIN, false, dir)
        preview.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        preview.layout(0, 0, widthPx(), preview.measuredHeight)
        preview.measuredHeight
    } catch (error: RuntimeException) {
        0
    }

    private fun widthPx(): Int = (WIDTH_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun draw(key: String, height: Int, photo: Bitmap?): Bitmap? {
        if (height <= 0) return null
        return try {
            preview.backdrop.showStill(photo)
            val bitmap = Bitmap.createBitmap(widthPx(), height, Bitmap.Config.ARGB_8888)
            preview.draw(Canvas(bitmap))
            cache[key] = bitmap
            bitmap
        } catch (error: OutOfMemoryError) {
            null
        } catch (error: RuntimeException) {
            null
        } finally {
            preview.backdrop.showStill(null)
        }
    }

    fun release() {
        if (released) return
        released = true
        preview.release()
        cache.clear()
    }

    companion object {
        const val WIDTH_DP = 160
        private const val MAX_PICTURES = 72
        private val READER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "fskeyboard-thumbnails").apply { isDaemon = true }
        }
    }
}
