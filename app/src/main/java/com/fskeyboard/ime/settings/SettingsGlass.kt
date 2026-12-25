package com.fskeyboard.ime.settings

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import com.fskeyboard.ime.ui.BackdropParams
import com.fskeyboard.ime.ui.BackdropSource
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.ImagePosition
import com.fskeyboard.ime.ui.ThemeBackdropDrawable
import com.fskeyboard.ime.ui.boxBlur
import com.fskeyboard.ime.ui.dp
import java.util.concurrent.Executors

/**
 * The snow mountain behind the settings, and the blurred copy the cards show. The photo is read and
 * blurred once, on a worker thread. After that a card only draws the part of the copy it stands in
 * front of, so scrolling blurs nothing. It works the same on every Android version.
 */
internal class SettingsGlass(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private val panes = LinkedHashSet<View>()
    private var asked: Triple<Int, Int, Boolean>? = null
    private var released = false
    private var tone = SettingsTone.of(activity)
    private var shownAt = 0L

    var sharp: Bitmap? = null
        private set
    var soft: Bitmap? = null
        private set
    var width = 0
        private set
    var height = 0
        private set

    /** Draws the photo in the theme's colors. Changing it needs no new bitmap. */
    var filter: ColorFilter = filterOf(tone)
        private set

    val backdrop: Drawable = Backdrop()

    /** How much of the photo shows. It comes in softly the first time. */
    val shown: Float
        get() = if (shownAt == 0L) 0f else ((SystemClock.uptimeMillis() - shownAt) / FADE_MS).coerceIn(0f, 1f)

    fun wear(next: SettingsTone) {
        tone = next
        filter = filterOf(next)
        backdrop.invalidateSelf()
        moved()
    }

    fun add(pane: View) {
        panes += pane
    }

    fun remove(pane: View) {
        panes -= pane
    }

    /** Something scrolled or was laid out, so the cards stand in front of another part of the photo. */
    fun moved() {
        for (pane in panes) if (pane.isShown) pane.invalidate()
    }

    fun release() {
        released = true
        panes.clear()
        sharp = null
        soft = null
    }

    private fun ask(w: Int, h: Int) {
        val wanted = Triple(w, h, tone.night)
        if (released || w <= 0 || h <= 0 || wanted == asked) return
        asked = wanted
        val context = activity.applicationContext
        READER.execute {
            val made = try {
                read(context, w, h, wanted.third)
            } catch (error: OutOfMemoryError) {
                // The pages are complete without the photo.
                null
            }
            main.post {
                if (released || made == null || asked != wanted) return@post
                width = w
                height = h
                sharp = made.first
                soft = made.second
                if (shownAt == 0L) shownAt = SystemClock.uptimeMillis()
                backdrop.invalidateSelf()
                moved()
            }
        }
    }

    private inner class Backdrop : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val box = RectF()

        override fun draw(canvas: Canvas) {
            canvas.drawColor(tone.page)
            ask(bounds.width(), bounds.height())
            val photo = sharp ?: return
            val share = shown
            box.set(bounds)
            paint.colorFilter = filter
            paint.alpha = (share * 255).toInt()
            canvas.drawBitmap(photo, null, box, paint)
            if (share < 1f) {
                invalidateSelf()
                main.post { moved() }
            }
        }

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Suppress("OVERRIDE_DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    companion object {
        private const val FADE_MS = 180f

        /** The photo is this much smaller than the window. It is no larger itself. */
        private const val PHOTO_SHRINK = 2
        private const val SOFT_SHRINK = 6
        private const val SOFT_RADIUS = 3

        /** Keeps the peak in view on an upright phone. */
        private val PLACE = ImagePosition(x = 36)

        private val READER = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "fskeyboard-glass").apply { isDaemon = true }
        }

        private fun read(context: Context, w: Int, h: Int, night: Boolean): Pair<Bitmap, Bitmap>? {
            val source = BackdropSource.Asset(if (night) "themes/snow-night.webp" else "themes/snow-day.webp")
            val params = BackdropParams(
                kind = BackgroundKind.IMAGE,
                night = night,
                landscape = w > h,
                bottomPx = 0,
                background = 0,
                backgroundEnd = 0,
                dimPercent = 0,
                blur = 0,
                source = source,
                position = PLACE,
            )
            val sharp = ThemeBackdropDrawable.render(context, params, source, (w / PHOTO_SHRINK).coerceAtLeast(1), (h / PHOTO_SHRINK).coerceAtLeast(1))
                ?: return null
            val sw = (sharp.width / SOFT_SHRINK).coerceAtLeast(1)
            val sh = (sharp.height / SOFT_SHRINK).coerceAtLeast(1)
            val pixels = IntArray(sw * sh)
            Bitmap.createScaledBitmap(sharp, sw, sh, true).getPixels(pixels, 0, sw, 0, 0, sw, sh)
            boxBlur(pixels, sw, sh, SOFT_RADIUS)
            boxBlur(pixels, sw, sh, SOFT_RADIUS)
            return sharp to Bitmap.createBitmap(pixels, sw, sh, Bitmap.Config.ARGB_8888)
        }

        /** See [SettingsTone.redrawn]. */
        private fun filterOf(tone: SettingsTone): ColorFilter {
            val k = SettingsTone.DUOTONE
            fun row(shift: Int, own: Int): FloatArray {
                val low = ((tone.photoDark ushr shift) and 0xFF).toFloat()
                val span = ((tone.photoLight ushr shift) and 0xFF) - low
                val row = floatArrayOf(SettingsTone.LUMA_R, SettingsTone.LUMA_G, SettingsTone.LUMA_B, 0f, 0f)
                for (i in 0..2) row[i] = row[i] * span / 255f * k
                row[own] += 1f - k
                row[4] = low * k
                return row
            }
            return ColorMatrixColorFilter(ColorMatrix(row(16, 0) + row(8, 1) + row(0, 2) + floatArrayOf(0f, 0f, 0f, 1f, 0f)))
        }

        /** Makes [view] a pane of glass, and keeps it one when the theme changes. */
        fun pane(view: View, radiusDp: Int = SettingsKit.CARD_RADIUS_DP) {
            view.background = GlassPane(view, view.context.dp(radiusDp).toFloat())
            view.toned(TonePart.BACK) { background?.invalidateSelf() }
            val glass = (view.context as? ImeSettingsActivity)?.glass ?: return
            if (view.isAttachedToWindow) glass.add(view)
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = glass.add(v)

                override fun onViewDetachedFromWindow(v: View) = glass.remove(v)
            })
        }
    }
}

/** A card: the blurred photo behind [host], the glass over it, and a light edge. */
private class GlassPane(private val host: View, private val radius: Float) : Drawable() {
    private val glass = (host.context as? ImeSettingsActivity)?.glass
    private val photo = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = host.context.dp(1).toFloat()
    }
    private val place = Matrix()
    private val box = RectF()
    private var seen: Bitmap? = null
    private var shader: BitmapShader? = null
    private var edgeTone: SettingsTone? = null
    private var edgeHeight = 0

    override fun draw(canvas: Canvas) {
        val tone = SettingsTone.of(host.context)
        box.set(bounds)
        val soft = glass?.soft
        if (glass != null && soft != null) {
            if (soft !== seen) {
                seen = soft
                shader = BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                photo.shader = shader
            }
            place.setScale(glass.width.toFloat() / soft.width, glass.height.toFloat() / soft.height)
            place.postTranslate(-leftInWindow(), -topInWindow())
            shader?.setLocalMatrix(place)
            photo.colorFilter = glass.filter
            photo.alpha = (glass.shown * 255).toInt()
            canvas.drawRoundRect(box, radius, radius, photo)
        }
        fill.color = tone.glass
        canvas.drawRoundRect(box, radius, radius, fill)
        val half = rim.strokeWidth / 2f
        if (edgeTone != tone || edgeHeight != bounds.height()) {
            edgeTone = tone
            edgeHeight = bounds.height()
            rim.shader = LinearGradient(0f, box.top, 0f, box.bottom, tone.rimTop, tone.rimBottom, Shader.TileMode.CLAMP)
        }
        box.inset(half, half)
        canvas.drawRoundRect(box, radius - half, radius - half, rim)
    }

    // A page that slides in is drawn where it will come to rest, as it is not drawn again on arrival.
    private fun leftInWindow(): Float = sum { view, parent -> view.left - (parent?.scrollX ?: 0) }

    private fun topInWindow(): Float = sum { view, parent -> view.top - (parent?.scrollY ?: 0) }

    private inline fun sum(step: (View, ViewGroup?) -> Int): Float {
        var total = 0
        var view: View? = host
        while (view != null) {
            val parent = view.parent as? ViewGroup
            total += step(view, parent)
            view = parent
        }
        return total.toFloat()
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(colorFilter: ColorFilter?) = Unit

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
