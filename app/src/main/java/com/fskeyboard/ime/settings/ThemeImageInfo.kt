package com.fskeyboard.ime.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.fskeyboard.ime.ui.BackdropSource
import java.io.InputStream
import java.util.concurrent.Executors

/**
 * Small reads of a picture for the editor: its size, a thumbnail, and the brightness samples the
 * clarity check needs. The samples are worked out on a worker thread, once per picture.
 */
internal object ThemeImageInfo {
    private const val TAG = "FsKeyboard"
    private const val SAMPLE_EDGE = 64
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "fskeyboard-theme-thumb").apply { isDaemon = true }
    }

    /** Touched on the main thread only. */
    private val samples = HashMap<String, List<Int>>()
    private val asked = HashSet<String>()

    /** Same key for the same picture. A new photo has a new modified time, so it gets a new key. */
    fun key(source: BackdropSource): String = when (source) {
        is BackdropSource.Asset -> "asset:${source.path}"
        is BackdropSource.Disk -> "disk:${source.file.absolutePath}:${source.modified}"
    }

    fun cachedSamples(source: BackdropSource): List<Int>? = samples[key(source)]

    /** Works the samples out in the background. [done] runs on the main thread when they are ready. */
    fun requestSamples(context: Context, source: BackdropSource, done: () -> Unit) {
        val key = key(source)
        if (samples.containsKey(key) || !asked.add(key)) return
        val app = context.applicationContext
        worker.execute {
            val made = try {
                val thumb = thumbnail(app, source, SAMPLE_EDGE)
                if (thumb == null) {
                    emptyList<Int>()
                } else {
                    val pixels = IntArray(thumb.width * thumb.height)
                    thumb.getPixels(pixels, 0, thumb.width, 0, 0, thumb.width, thumb.height)
                    thumb.recycle()
                    ThemeSamples.percentiles(pixels)
                }
            } catch (error: Exception) {
                Log.i(TAG, error.javaClass.simpleName)
                emptyList<Int>()
            } catch (error: OutOfMemoryError) {
                Log.i(TAG, "thumbnail out of memory")
                emptyList<Int>()
            }
            main.post {
                samples[key] = made
                done()
            }
        }
    }

    private fun open(context: Context, source: BackdropSource): InputStream? = when (source) {
        is BackdropSource.Asset -> context.assets.open(source.path)
        is BackdropSource.Disk -> if (source.file.isFile) source.file.inputStream() else null
    }

    /** Width and height of the picture, or null when it cannot be read. */
    fun size(context: Context, source: BackdropSource): Pair<Int, Int>? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open(context, source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth > 0 && bounds.outHeight > 0) bounds.outWidth to bounds.outHeight else null
        } catch (error: Exception) {
            Log.i(TAG, error.javaClass.simpleName)
            null
        }
    }

    /** A bitmap no longer than [maxEdge] on its long side. Call off the main thread. */
    fun thumbnail(context: Context, source: BackdropSource, maxEdge: Int): Bitmap? {
        val (width, height) = size(context, source) ?: return null
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= maxEdge) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = open(context, source)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        val edge = maxOf(decoded.width, decoded.height)
        if (edge <= maxEdge) return decoded
        val scale = maxEdge.toFloat() / edge
        val scaled = Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== decoded) decoded.recycle()
        return scaled
    }

    /** Reads a thumbnail in the background and hands it to [done] on the main thread. */
    fun loadThumbnail(context: Context, source: BackdropSource, maxEdge: Int, done: (Bitmap?) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            val made = try {
                thumbnail(app, source, maxEdge)
            } catch (error: Exception) {
                null
            } catch (error: OutOfMemoryError) {
                null
            }
            main.post { done(made) }
        }
    }
}
