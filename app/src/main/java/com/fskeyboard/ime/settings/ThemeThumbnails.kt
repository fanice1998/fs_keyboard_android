package com.fskeyboard.ime.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import com.fskeyboard.ime.ui.ThemeSpec
import java.io.File

/**
 * Small pictures of themes, drawn by the same [ThemePreview] (and so the same keyboard view) the
 * editor shows. One view is built and reused. A picture is drawn again only when the theme, the
 * side or the photo folder is not one that was drawn before, so scrolling the list costs nothing.
 */
internal class ThemeThumbnails(private val context: Context) {
    private val preview = ThemePreview(context).apply {
        // The bubble is a window of its own. A picture does not need it.
        setActive(false)
    }
    private var released = false

    private val cache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > MAX_PICTURES
    }

    private fun keyOf(spec: ThemeSpec, night: Boolean, dir: File): String =
        spec.encode() + "|" + night + "|" + dir.path

    /** The picture if it was drawn before. */
    fun cached(spec: ThemeSpec, night: Boolean, dir: File): Bitmap? = cache[keyOf(spec, night, dir)]

    /**
     * The picture of [spec], drawn now if it is new. [dir] is where the theme's own photo is.
     * Null when it cannot be drawn. Call on the main thread.
     */
    fun picture(spec: ThemeSpec, night: Boolean, dir: File): Bitmap? {
        if (released) return null
        val key = keyOf(spec, night, dir)
        cache[key]?.let { return it }
        val metrics = context.resources.displayMetrics
        val width = (WIDTH_DP * metrics.density).toInt().coerceAtLeast(1)
        return try {
            // The keyboard is laid out as wide as a phone held upright, then shrunk to the picture.
            preview.virtualWidthPx = minOf(metrics.widthPixels, metrics.heightPixels)
            preview.bind(spec, night, false, PreviewPanel.ZHUYIN, false, dir)
            preview.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            val height = preview.measuredHeight
            if (height <= 0) return null
            preview.layout(0, 0, width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            preview.draw(Canvas(bitmap))
            cache[key] = bitmap
            bitmap
        } catch (error: OutOfMemoryError) {
            null
        } catch (error: RuntimeException) {
            null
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
        private const val MAX_PICTURES = 48
    }
}
