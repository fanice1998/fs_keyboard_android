package com.fskeyboard.ime.glide

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * The line behind a gliding finger, thin at its end, with a dot wherever the glide was told apart. It lies in
 * the overlay of the keyboard, so the keys are not drawn again for every step of the finger.
 */
internal class GlideTrail : Drawable() {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private var track: GlideTracker? = null
    private var unit = 0f
    private var strength = 1f
    private var fade: ValueAnimator? = null

    /** Follows [track] from now on. [unit] is the width of a key. */
    fun follow(track: GlideTracker, unit: Float, color: Int) {
        fade?.cancel()
        this.track = track
        this.unit = unit
        strength = 1f
        line.color = color
        dot.color = color
        invalidateSelf()
    }

    fun moved() = invalidateSelf()

    /** The finger lifted. [gone] runs when nothing is left to see. */
    fun fadeOut(gone: () -> Unit) {
        if (track == null) return
        fade?.cancel()
        fade = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = FADE_MS
            addUpdateListener {
                strength = it.animatedValue as Float
                invalidateSelf()
                if (strength == 0f) {
                    track = null
                    gone()
                }
            }
            start()
        }
    }

    fun clear() {
        fade?.cancel()
        track = null
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val track = track ?: return
        val last = track.count - 1
        // As much of the way as fits the length, from the finger backwards.
        var first = last
        var way = 0f
        while (first > 0 && way < LENGTH * unit) {
            way += kotlin.math.hypot(track.x(first) - track.x(first - 1), track.y(first) - track.y(first - 1))
            first--
        }
        // Drawn solid and made see-through as a whole, or every step would show as a bead where two overlap.
        val whole = canvas.saveLayerAlpha(null, (OPACITY * strength).toInt())
        var gone = 0f
        for (at in first + 1..last) {
            gone += kotlin.math.hypot(track.x(at) - track.x(at - 1), track.y(at) - track.y(at - 1))
            line.strokeWidth = unit * (THIN + (THICK - THIN) * (gone / way))
            canvas.drawLine(track.x(at - 1), track.y(at - 1), track.x(at), track.y(at), line)
        }
        canvas.restoreToCount(whole)
        dot.alpha = (255 * strength).toInt()
        for (mark in track.marks) if (mark >= first) canvas.drawCircle(track.x(mark), track.y(mark), unit * DOT, dot)
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    /** Lengths are in key widths. */
    private companion object {
        const val LENGTH = 9f
        const val THIN = 0.07f
        const val THICK = 0.27f
        const val DOT = 0.2f
        const val OPACITY = 150
        const val FADE_MS = 160L
    }
}
