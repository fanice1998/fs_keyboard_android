package com.fskeyboard.ime.pet

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/** Puts a pet and its home together. The canvas is in dp of a key that is [KeyboardPet.KEY_HEIGHT] high. */
internal class PetPicture(private val pet: KeyboardPet) {
    private val painter = pet.painter()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val spark = Path()
    private val box = RectF()

    private val homePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var home: Bitmap? = null
    private var homeLook: Any? = null

    /**
     * The home moves slowly, so it is drawn only a few times a second and kept in between.
     * [pixels] is how many there are to one dp of the key.
     */
    private fun drawHome(canvas: Canvas, width: Float, height: Float, pose: PetPose, pixels: Float) {
        val wide = ceil(width * pixels).toInt()
        val high = ceil(height * pixels).toInt()
        val at = floor(pose.seconds * HOMES_PER_SECOND) / HOMES_PER_SECOND
        val look = listOf(wide, high, pose.night, pose.coat, pose.look, at)
        val old = home?.takeIf { it.width == wide && it.height == high }
        val now = old ?: Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888)
        if (old == null || look != homeLook) {
            val into = Canvas(now)
            into.scale(pixels, pixels)
            painter.drawHome(into, width, height, pose.copy(seconds = at))
            home = now
            homeLook = look
        }
        box.set(0f, 0f, wide / pixels, high / pixels)
        canvas.drawBitmap(now, null, box, homePaint)
    }

    /** The space key as the home of the pet, [width] wide, clipped to [face]. */
    fun drawKey(canvas: Canvas, face: Path, width: Float, shot: PetMotion.Shot, progress: Float, pixels: Float) {
        val height = KeyboardPet.KEY_HEIGHT
        val saved = canvas.save()
        canvas.clipPath(face)
        drawHome(canvas, width, height, shot.pose, pixels)
        paint.color = LINE_BACK
        canvas.drawRect(0f, height - LINE, width, height, paint)
        paint.color = LINE_INK
        canvas.drawRect(0f, height - LINE, width * progress, height, paint)
        if (pet.swims) drawPet(canvas, shot)
        canvas.restoreToCount(saved)
        if (!pet.swims) drawPet(canvas, shot)
        if (shot.sparks < 1f) drawSparks(canvas, shot)
    }

    private fun drawPet(canvas: Canvas, shot: PetMotion.Shot) {
        val saved = canvas.save()
        canvas.translate(shot.x, shot.y)
        canvas.scale(shot.swell * shot.stretch, shot.swell / shot.stretch)
        if (shot.white > 0.02f) {
            val left = 1f - shot.white
            val add = shot.white * 255f
            val white = ColorMatrix(floatArrayOf(left, 0f, 0f, 0f, add, 0f, left, 0f, 0f, add, 0f, 0f, left, 0f, add, 0f, 0f, 0f, 1f, 0f))
            box.set(-ROOM_X, -ROOM_Y, ROOM_X, ROOM_BELOW)
            canvas.saveLayer(box, Paint().apply { colorFilter = ColorMatrixColorFilter(white) })
        }
        painter.draw(canvas, shot.stage, shot.pose)
        canvas.restoreToCount(saved)
    }

    private fun drawSparks(canvas: Canvas, shot: PetMotion.Shot) {
        val out = 1f - (1f - shot.sparks) * (1f - shot.sparks) * (1f - shot.sparks)
        val height = pet.heights[shot.stage]
        for (i in 0 until SPARKS) {
            val angle = i * 2f * PI.toFloat() / SPARKS + 0.2f
            val far = out * (height * 0.75f + 16f)
            val x = shot.x + cos(angle) * far
            val y = shot.y - height * 0.5f + sin(angle) * far * 0.8f
            val size = 3f + i % 3
            spark.rewind()
            spark.moveTo(x, y - size)
            spark.quadTo(x, y, x + size, y)
            spark.quadTo(x, y, x, y + size)
            spark.quadTo(x, y, x - size, y)
            spark.quadTo(x, y, x, y - size)
            paint.color = if (i % 2 == 0) WHITE else LINE_INK
            paint.alpha = ((1f - shot.sparks) * 255f).toInt().coerceIn(0, 255)
            canvas.drawPath(spark, paint)
        }
    }

    /** [stage] of the pet as large as it fits into [width] by [height], in front of its home. */
    fun drawPortrait(canvas: Canvas, width: Float, height: Float, stage: Int, coat: Int, night: Boolean, look: Int = 0, share: Float = 0.86f) {
        val pose = PetPose(seconds = 1.3f, night = night, coat = coat, look = if (stage >= PetGrowth.LOOK_STAGE) look else 0)
        painter.drawHome(canvas, width, height, pose.copy(seconds = 1f))
        val size = min(width * share / (pet.halfWidths[stage] * 2f), height * share / pet.heights[stage])
        val saved = canvas.save()
        canvas.translate(width / 2f, if (pet.swims) height / 2f + pet.heights[stage] * size / 2f else height * 0.95f)
        canvas.scale(size, size)
        painter.draw(canvas, stage, pose)
        canvas.restoreToCount(saved)
    }

    fun release() {
        home = null
        painter.release()
    }

    companion object {
        private const val HOMES_PER_SECOND = 8f
        private const val LINE = 2.4f
        private const val LINE_BACK = 0x38000000
        private const val LINE_INK = 0xFFFFD257.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val SPARKS = 12

        /** What the largest pet takes to each side, above and below its feet. */
        private const val ROOM_X = 90f
        private const val ROOM_Y = 76f
        private const val ROOM_BELOW = 16f

        /**
         * All pets are drawn on this one thread, and never on the main one: a key must not wait for a
         * picture. It ends by itself when no pet has moved for a while. A test draws at once.
         */
        var thread: Executor = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { job ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND / 2)
                job.run()
            }, "fskeyboard-pet").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }
    }
}
