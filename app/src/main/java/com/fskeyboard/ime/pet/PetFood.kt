package com.fskeyboard.ime.pet

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.os.SystemClock
import android.view.ViewGroup
import kotlin.math.PI
import kotlin.math.sin

/**
 * The characters that were just typed, on their way from the candidate row to the pet. They are drawn
 * over the whole keyboard and kept nowhere.
 */
internal class PetFood(private val root: ViewGroup) {
    private class Bite(val text: String, val x: Float, val y: Float, val start: Long, val tilt: Int)

    private val flying = ArrayList<Bite>()
    private var ink = 0
    private var to: () -> PointF? = { null }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val density get() = root.resources.displayMetrics.density

    /**
     * Sends [bites] off from [x], [y] in pixels of the keyboard. [to] is asked for the way at every
     * step, as the pet moves. [onArrive] is called when the last of them is there, also when nobody
     * saw them on the way. False when they do not fly, as on a phone set to no animations.
     */
    fun send(bites: List<String>, x: Float, y: Float, ink: Int, to: () -> PointF?, onArrive: () -> Unit): Boolean {
        if (bites.isEmpty() || !ValueAnimator.areAnimatorsEnabled() || to() == null) return false
        // Fast typing sends one word after the other. Those still flying are enough to look at.
        if (flying.size > MOST) return false
        this.ink = ink
        this.to = to
        val now = SystemClock.uptimeMillis()
        val some = bites.take(MOST)
        some.forEachIndexed { i, text ->
            val beside = (i - (some.size - 1) / 2f) * SPREAD_DP * density
            flying += Bite(text, maxOf(DISC_DP * density, x + beside), y, now + i * GAP_MS, i)
        }
        root.postInvalidateOnAnimation()
        root.postDelayed(onArrive, FLIGHT_MS + some.lastIndex * GAP_MS)
        return true
    }

    fun clear() = flying.clear()

    fun draw(canvas: Canvas) {
        if (flying.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val goal = to()
        if (goal == null) {
            // Another panel lies over the pet by now.
            flying.clear()
            return
        }
        val each = flying.iterator()
        while (each.hasNext()) {
            val bite = each.next()
            val t = (now - bite.start).toFloat() / FLIGHT_MS
            if (t < 0f) continue
            if (t >= 1f) {
                each.remove()
                continue
            }
            val x = bite.x + (goal.x - bite.x) * t * t * (3f - 2f * t)
            val y = bite.y + (goal.y - bite.y) * t * t - sin(t * PI.toFloat()) * 8f * density
            val size = (1f - t / 2f) * density
            val saved = canvas.save()
            canvas.translate(x, y)
            canvas.rotate(sin(t * 6f + bite.tilt) * 14f)
            canvas.scale(size, size)
            disc.color = WHITE
            disc.style = Paint.Style.FILL
            canvas.drawCircle(0f, 0f, DISC_DP, disc)
            disc.color = ink
            disc.style = Paint.Style.STROKE
            disc.strokeWidth = 1.4f
            canvas.drawCircle(0f, 0f, DISC_DP, disc)
            letter.color = ink
            letter.textSize = 15f
            canvas.drawText(bite.text, 0f, 5.4f, letter)
            canvas.restoreToCount(saved)
        }
        if (flying.isNotEmpty()) root.postInvalidateOnAnimation()
    }

    private companion object {
        const val FLIGHT_MS = 560L
        const val GAP_MS = 70L
        const val MOST = 8
        const val DISC_DP = 12f
        const val SPREAD_DP = 19f
        const val WHITE = 0xFFFFFFFF.toInt()
    }
}
