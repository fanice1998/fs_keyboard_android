package com.fskeyboard.ime.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Draws the pieces of [ParticleMotion]. The shapes are built once, and a frame allocates nothing. */
internal class KeyParticles {
    private val piece = Particle()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    /** The shades of [shadedFrom], in the order of [ParticleTint]. No alpha in them. */
    private val shades = IntArray(ParticleTint.values().size)
    private var shadedFrom = 0
    private var shadedKey = 0
    private var shaded = false

    /**
     * One group of [kind] at [t] (0..1) around ([cx], [cy]). [unit] is the key's height in px, [ink]
     * the animation color and [key] the color of a key face. [strength] under 1 is a group on its way out.
     */
    fun draw(
        canvas: Canvas, kind: KeyAnimation, t: Float, cx: Float, cy: Float,
        unit: Float, density: Float, ink: Int, key: Int, strength: Float,
    ) {
        shade(ink, key)
        for (i in 0 until ParticleMotion.count(kind)) {
            if (!ParticleMotion.place(kind, i, t, piece)) continue
            val alpha = (255f * piece.alpha * strength).toInt().coerceIn(0, 255)
            if (alpha == 0) continue
            val color = shades[piece.tint.ordinal]
            fill.color = color or (alpha shl 24)
            stroke.color = fill.color
            val x = cx + piece.x * unit
            val y = cy + piece.y * unit
            when (piece.form) {
                ParticleForm.STREAK -> {
                    stroke.strokeWidth = piece.line * density
                    canvas.drawLine(cx + piece.x2 * unit, cy + piece.y2 * unit, x, y, stroke)
                }
                ParticleForm.RING -> {
                    stroke.strokeWidth = piece.line * density
                    val w = piece.width * unit
                    val h = piece.height * unit
                    canvas.drawOval(x - w, y - h, x + w, y + h, stroke)
                }
                ParticleForm.BUBBLE -> bubble(canvas, x, y, density, color, alpha)
                ParticleForm.BURST -> burst(canvas, x, y, density)
                else -> shape(canvas, x, y, density, key, alpha)
            }
        }
    }

    private fun bubble(canvas: Canvas, x: Float, y: Float, density: Float, color: Int, alpha: Int) {
        val r = piece.width * density
        fill.color = color or ((alpha * 0.16f).toInt() shl 24)
        canvas.drawCircle(x, y, r, fill)
        stroke.strokeWidth = piece.line * density
        canvas.drawCircle(x, y, r, stroke)
        // The light on its upper left.
        val inner = r * 0.58f
        canvas.drawArc(x - inner, y - inner, x + inner, y + inner, 205f, 52f, false, stroke)
    }

    private fun burst(canvas: Canvas, x: Float, y: Float, density: Float) {
        val r = piece.width * density
        val from = r * (1f + 0.35f * piece.burst)
        val to = r * (1.2f + 0.75f * piece.burst)
        stroke.strokeWidth = piece.line * density
        for (i in 0 until BURST_LINES) {
            val dx = BURST_X[i]
            val dy = BURST_Y[i]
            canvas.drawLine(x + dx * from, y + dy * from, x + dx * to, y + dy * to, stroke)
        }
    }

    /** The forms that are a path one unit in size. */
    private fun shape(canvas: Canvas, x: Float, y: Float, density: Float, key: Int, alpha: Int) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(piece.turn)
        canvas.scale(piece.width * density, piece.height * density)
        when (piece.form) {
            ParticleForm.PETAL -> canvas.drawPath(PETAL, fill)
            ParticleForm.DROP -> canvas.drawPath(DROP, fill)
            ParticleForm.STAR -> canvas.drawPath(STAR, fill)
            ParticleForm.PAPER -> canvas.drawRect(-1f, -1f, 1f, 1f, fill)
            ParticleForm.LEAF -> {
                canvas.drawPath(LEAF, fill)
                stroke.strokeWidth = 0.13f
                canvas.drawLine(0f, 0.7f, 0f, 1.25f, stroke)
                stroke.strokeWidth = 0.1f
                stroke.color = (key and 0x00FFFFFF) or (alpha shl 24)
                canvas.drawPath(VEINS, stroke)
            }
            ParticleForm.SEED -> {
                stroke.strokeWidth = 0.1f
                canvas.drawPath(SEED, stroke)
                canvas.drawOval(-0.13f, 0.75f, 0.13f, 1.35f, fill)
            }
            else -> Unit
        }
        canvas.restore()
    }

    private fun shade(ink: Int, key: Int) {
        if (shaded && ink == shadedFrom && key == shadedKey) return
        shaded = true
        shadedFrom = ink
        shadedKey = key
        for (tint in ParticleTint.values()) shades[tint.ordinal] = ParticleShades.of(ink, key, tint) and 0x00FFFFFF
    }

    private companion object {
        const val BURST_LINES = 6
        val BURST_X = FloatArray(BURST_LINES) { cos(it * PI / 3 + 0.4).toFloat() }
        val BURST_Y = FloatArray(BURST_LINES) { sin(it * PI / 3 + 0.4).toFloat() }

        val PETAL = Path().apply {
            moveTo(0f, 1f)
            cubicTo(-0.95f, 0.35f, -0.8f, -0.75f, -0.22f, -1f)
            lineTo(0f, -0.72f)
            lineTo(0.22f, -1f)
            cubicTo(0.8f, -0.75f, 0.95f, 0.35f, 0f, 1f)
            close()
        }
        val LEAF = Path().apply {
            moveTo(0f, -1f)
            cubicTo(0.72f, -0.45f, 0.62f, 0.4f, 0f, 0.8f)
            cubicTo(-0.62f, 0.4f, -0.72f, -0.45f, 0f, -1f)
            close()
        }
        val VEINS = Path().apply {
            moveTo(0f, -0.65f)
            lineTo(0f, 0.75f)
            for (side in intArrayOf(-1, 1)) {
                for (y in floatArrayOf(-0.15f, 0.25f)) {
                    moveTo(0f, y + 0.12f)
                    lineTo(side * 0.32f, y - 0.16f)
                }
            }
        }
        val SEED = Path().apply {
            moveTo(0f, 0.95f)
            lineTo(0f, -0.2f)
            for (a in floatArrayOf(-1.15f, -0.7f, -0.24f, 0.24f, 0.7f, 1.15f)) {
                moveTo(0f, -0.2f)
                lineTo(sin(a) * 0.85f, -0.2f - cos(a) * 0.75f)
            }
        }
        val DROP = Path().apply {
            moveTo(0f, 1.5f)
            cubicTo(0.5f, 0.7f, 1f, 0.3f, 1f, -0.2f)
            arcTo(-1f, -1.2f, 1f, 0.8f, 0f, -180f, false)
            cubicTo(-1f, 0.3f, -0.5f, 0.7f, 0f, 1.5f)
            close()
        }
        val STAR = Path().apply {
            moveTo(0f, -1f)
            quadTo(0f, 0f, 1f, 0f)
            quadTo(0f, 0f, 0f, 1f)
            quadTo(0f, 0f, -1f, 0f)
            quadTo(0f, 0f, 0f, -1f)
            close()
        }
    }
}
