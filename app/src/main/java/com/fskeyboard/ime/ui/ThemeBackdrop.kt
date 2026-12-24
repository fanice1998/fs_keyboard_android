package com.fskeyboard.ime.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.util.concurrent.Executors

/** Where a picture comes from. [Disk] carries the modified time so a new photo is picked up. */
internal sealed class BackdropSource {
    data class Asset(val path: String) : BackdropSource()
    data class Disk(val file: File, val modified: Long) : BackdropSource()
}

/** Everything that decides how the backdrop looks, except the window alpha. */
internal data class BackdropParams(
    val kind: BackgroundKind,
    val night: Boolean,
    val landscape: Boolean,
    /** Height of the system-bar strip at the bottom, in pixels. */
    val bottomPx: Int,
    val background: Int,
    val backgroundEnd: Int,
    val dimPercent: Int,
    val blur: Int,
    val source: BackdropSource?,
    val position: ImagePosition,
    /** Radius of the two top corners in pixels. 0 keeps the square edge. */
    val cornerPx: Float = 0f,
    val gradientAngle: GradientAngle = GradientAngle.VERTICAL,
    /** A pattern over the base and the picture, under the keys. */
    val pattern: PatternSpec = PatternSpec.NONE,
)

/**
 * The one background behind the whole keyboard: candidate bar, keys, side padding and the
 * system-bar strip. It is set on the outermost container, so everything above it can be clear.
 *
 * A picture is cropped, scaled, blurred and washed on a worker thread into a bitmap the size of
 * the container. [draw] only blits that bitmap. Until a new one is ready the old bitmap, or the
 * plain color, is drawn. Only the newest bitmap is kept.
 */
internal class ThemeBackdropDrawable(context: Context) : Drawable() {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint()
    private val dst = Rect()
    private val saveBounds = RectF()
    private val clip = Path()

    private var params: BackdropParams? = null
    private var bitmap: Bitmap? = null
    private var requested: Pair<BackdropParams, Long>? = null
    @Volatile
    private var ticket = 0L
    private var queued = false
    private var gradient: LinearGradient? = null
    private var gradientKey = 0L
    private var tile: Bitmap? = null
    private var tileSpec: PatternSpec? = null
    private val tilePaint = Paint()
    private var windowAlpha = 255
    private var liveOn = false
    private var liveScaleX = 1f
    private var liveOffsetX = 0f
    private var liveScaleY = 1f
    private var liveOffsetY = 0f

    private val refresh = Runnable {
        queued = false
        submit()
    }

    /** False for a still picture: nothing loads by itself, and [showStill] gives the bitmap. */
    var loadsItself: Boolean = true

    /** What is drawn now, for a caller that makes the bitmap with [render]. */
    val current: BackdropParams? get() = params

    /** Draws [made] from now on, or no picture for null. The caller keeps the bitmap. */
    fun showStill(made: Bitmap?) {
        bitmap = made
        invalidateSelf()
    }

    /** Applies new settings. Cheap when nothing changed. */
    fun configure(next: BackdropParams) {
        if (next == params) return
        params = next
        rebuildTile(next.pattern)
        rebuildClip()
        invalidateSelf()
        queue()
    }

    /**
     * Moves and scales the picture that is already drawn, for a drag in progress. Nothing is
     * decoded or blurred. It lasts until the next finished bitmap replaces the picture.
     */
    fun setLiveTransform(scaleX: Float, offsetX: Float, scaleY: Float, offsetY: Float) {
        liveOn = true
        liveScaleX = scaleX
        liveOffsetX = offsetX
        liveScaleY = scaleY
        liveOffsetY = offsetY
        invalidateSelf()
    }

    fun clearLiveTransform() {
        if (!liveOn) return
        liveOn = false
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        gradient = null
        rebuildClip()
        queue()
    }

    /** Drops the bitmap. The drawable is not used after this. */
    fun release() {
        main.removeCallbacks(refresh)
        queued = false
        ticket += 1
        val old = bitmap
        bitmap = null
        params = null
        requested = null
        liveOn = false
        if (old != null) retire(old)
        tilePaint.shader = null
        tileSpec = null
        tile?.let { retire(it) }
        tile = null
    }

    /** One small repeating tile, made when the pattern changes and never while drawing. */
    private fun rebuildTile(spec: PatternSpec) {
        if (spec == tileSpec) return
        tileSpec = spec
        tilePaint.shader = null
        val old = tile
        tile = null
        if (old != null) retire(old)
        if (!spec.active) return
        val pixels = BackgroundPatterns.tile(spec)
        val made = Bitmap.createBitmap(spec.edgePx, spec.edgePx, Bitmap.Config.ARGB_8888)
        made.setPixels(pixels, 0, spec.edgePx, 0, 0, spec.edgePx, spec.edgePx)
        tile = made
        tilePaint.shader = BitmapShader(made, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
    }

    /** Built when the size or the corner changes, never while drawing. */
    private fun rebuildClip() {
        ThemeFrame.clipPath(clip, bounds.width(), bounds.height(), params?.cornerPx ?: 0f)
    }

    private fun queue() {
        if (queued || !loadsItself) return
        queued = true
        main.post(refresh)
    }

    private fun submit() {
        val now = params ?: return
        val w = bounds.width()
        val h = bounds.height()
        if (now.kind != BackgroundKind.IMAGE || now.source == null || w <= 0 || h <= 0) {
            // No picture to make. The old one is not needed any more.
            ticket += 1
            requested = null
            val old = bitmap
            if (old != null) {
                bitmap = null
                retire(old)
                invalidateSelf()
            }
            return
        }
        val key = (w.toLong() shl 32) or h.toLong()
        if (requested == now to key) return
        requested = now to key
        ticket += 1
        val mine = ticket
        val source = now.source ?: return
        WORKER.execute {
            if (mine != ticket) return@execute
            val made = try {
                render(appContext, now, source, w, h)
            } catch (error: Exception) {
                Log.i(TAG, error.javaClass.simpleName)
                null
            } catch (error: OutOfMemoryError) {
                Log.i(TAG, "backdrop out of memory")
                null
            }
            main.post {
                if (mine != ticket) {
                    made?.recycle()
                    return@post
                }
                val old = bitmap
                bitmap = made
                liveOn = false
                if (old != null) retire(old)
                invalidateSelf()
            }
        }
    }

    /** The hardware renderer may still read the old bitmap for a frame or two. */
    private fun retire(old: Bitmap) {
        main.postDelayed({ if (!old.isRecycled) old.recycle() }, RECYCLE_DELAY_MS)
    }

    override fun draw(canvas: Canvas) {
        val now = params ?: return
        if (bounds.isEmpty) return
        val layered = windowAlpha < 255
        val rounded = now.cornerPx > 0f && !clip.isEmpty
        val clipSave = if (rounded) canvas.save() else 0
        if (rounded) {
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.clipPath(clip)
            canvas.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
        }
        if (layered) {
            saveBounds.set(bounds)
            canvas.saveLayerAlpha(saveBounds, windowAlpha)
        }
        drawBase(canvas, now)
        val shown = bitmap?.takeUnless { it.isRecycled }
        if (shown != null && now.kind == BackgroundKind.IMAGE) {
            if (liveOn) {
                val live = canvas.save()
                canvas.clipRect(bounds)
                canvas.translate(bounds.left + liveOffsetX, bounds.top + liveOffsetY)
                canvas.scale(liveScaleX, liveScaleY)
                dst.set(0, 0, bounds.width(), bounds.height())
                canvas.drawBitmap(shown, null, dst, paint)
                canvas.restoreToCount(live)
            } else {
                dst.set(bounds)
                canvas.drawBitmap(shown, null, dst, paint)
            }
        }
        drawPattern(canvas)
        if (layered) canvas.restore()
        if (rounded) canvas.restoreToCount(clipSave)
    }

    /** The tile repeats from the corner of the whole keyboard, so no seam shows between its parts. */
    private fun drawPattern(canvas: Canvas) {
        if (tile == null || tilePaint.shader == null) return
        val save = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.drawRect(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat(), tilePaint)
        canvas.restoreToCount(save)
    }

    private fun drawBase(canvas: Canvas, now: BackdropParams) {
        val top = now.background or OPAQUE
        if (now.kind == BackgroundKind.SOLID) {
            canvas.drawColor(top)
            return
        }
        val bottom = now.backgroundEnd or OPAQUE
        val key = (bounds.height().toLong() shl 40) xor (bounds.width().toLong() shl 20) xor
            (top.toLong() shl 8) xor bottom.toLong() xor (now.gradientAngle.ordinal.toLong() shl 60)
        var shader = gradient
        if (shader == null || gradientKey != key) {
            val line = GradientGeometry.line(
                now.gradientAngle,
                bounds.left.toFloat(),
                bounds.top.toFloat(),
                bounds.width().toFloat(),
                bounds.height().toFloat(),
            )
            shader = LinearGradient(
                line.x0,
                line.y0,
                line.x1,
                line.y1,
                top,
                bottom,
                Shader.TileMode.CLAMP,
            )
            gradient = shader
            gradientKey = key
        }
        fillPaint.shader = shader
        canvas.drawRect(bounds, fillPaint)
        fillPaint.shader = null
    }

    override fun setAlpha(alpha: Int) {
        val next = alpha.coerceIn(0, 255)
        if (next == windowAlpha) return
        windowAlpha = next
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private const val TAG = "FsKeyboard"
        private const val OPAQUE = 0xFF000000.toInt()
        private const val RECYCLE_DELAY_MS = 600L
        private val WORKER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "fskeyboard-backdrop").apply { isDaemon = true }
        }

        /** Builds the finished bitmap. Runs on the worker thread. Null when the picture cannot be read. */
        fun render(context: Context, p: BackdropParams, source: BackdropSource, w: Int, h: Int): Bitmap? {
            val decoded = decode(context, source, p, w, h) ?: return null
            var out: Bitmap? = null
            try {
                val crop = coverCrop(decoded.width, decoded.height, w, h, p.position) ?: return null
                out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(out)
                val from = Rect(
                    crop.left.toInt(),
                    crop.top.toInt(),
                    (crop.left + crop.width).toInt().coerceAtLeast(crop.left.toInt() + 1),
                    (crop.top + crop.height).toInt().coerceAtLeast(crop.top.toInt() + 1),
                )
                canvas.drawBitmap(decoded, from, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
                decoded.recycle()
                if (p.blur > 0) out = blurred(out, p.blur)
                val finished = Canvas(out)
                if (p.dimPercent > 0) {
                    val wash = if (p.night) Color.BLACK else Color.WHITE
                    finished.drawColor((dimAlpha(p.dimPercent) shl 24) or (wash and 0xFFFFFF))
                }
                drawSystemBarWash(finished, p, w, h)
                val result = out
                out = null
                return result
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
                out?.recycle()
            }
        }

        /** Blurs at a quarter of the size, then scales back up. Returns a bitmap of the same size. */
        private fun blurred(src: Bitmap, blur: Int): Bitmap {
            val sw = (src.width / BLUR_SHRINK).coerceAtLeast(1)
            val sh = (src.height / BLUR_SHRINK).coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(src, sw, sh, true)
            val pixels = IntArray(sw * sh)
            small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
            boxBlur(pixels, sw, sh, blur)
            boxBlur(pixels, sw, sh, blur)
            small.setPixels(pixels, 0, sw, 0, 0, sw, sh)
            val back = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
            Canvas(back).drawBitmap(small, null, Rect(0, 0, src.width, src.height), Paint(Paint.FILTER_BITMAP_FLAG))
            small.recycle()
            src.recycle()
            return back
        }

        private fun drawSystemBarWash(canvas: Canvas, p: BackdropParams, w: Int, h: Int) {
            val strip = p.bottomPx.coerceIn(0, h)
            if (strip <= 0) return
            val color = if (p.night) Color.BLACK else Color.WHITE
            val rgb = color and 0xFFFFFF
            val shader = LinearGradient(
                0f,
                (h - strip).toFloat(),
                0f,
                h.toFloat(),
                rgb,
                (systemBarWashAlpha(p.night) shl 24) or rgb,
                Shader.TileMode.CLAMP,
            )
            val paint = Paint().apply { this.shader = shader }
            canvas.drawRect(0f, (h - strip).toFloat(), w.toFloat(), h.toFloat(), paint)
        }

        private fun decode(context: Context, source: BackdropSource, p: BackdropParams, w: Int, h: Int): Bitmap? {
            fun open(): java.io.InputStream? = when (source) {
                is BackdropSource.Asset -> context.assets.open(source.path)
                is BackdropSource.Disk -> if (source.file.isFile) source.file.inputStream() else null
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // Reading only the size gives no bitmap, so the answer is in bounds and not in the result.
            open()?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val crop = coverCrop(bounds.outWidth, bounds.outHeight, w, h, p.position) ?: return null
            var sample = 1
            while (crop.width / (sample * 2) >= w && crop.height / (sample * 2) >= h) sample *= 2
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return open()?.use { BitmapFactory.decodeStream(it, null, options) }
        }

        private const val BLUR_SHRINK = 4
    }
}
