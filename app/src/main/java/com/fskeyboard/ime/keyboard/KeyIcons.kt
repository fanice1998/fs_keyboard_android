package com.fskeyboard.ime.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

internal enum class KeyIcon {
    DELETE,
    RETURN,
    CHECK,
    GLOBE,
    SYMBOLS,
    CLIPBOARD,
    UP,
    DOWN,
    TRASH,
    MICROPHONE,
    KEYBOARD,
    SMILE,
    SPACE,
    PEN,
    GEAR,
    HIDE_KEYBOARD,
    PALETTE,
    CLOCK,
    THUMB,
    PERSON,
    PAW,
    FOOD,
    TROPHY,
    BULB,
    HEART,
    CAR,
    FLAG,
    SEARCH,
}

internal object KeyIcons {
    private val path = Path()
    private val oval = RectF()

    fun draw(
        canvas: Canvas,
        icon: KeyIcon,
        bounds: RectF,
        color: Int,
        paint: Paint,
        scale: Float = 0.48f,
        halo: Int? = null,
    ) {
        val size = minOf(bounds.width(), bounds.height()) * scale
        if (size <= 0f) return
        canvas.save()
        canvas.translate(bounds.centerX() - size / 2f, bounds.centerY() - size / 2f)
        canvas.scale(size / 24f, size / 24f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        if (halo != null) {
            paint.color = halo
            paint.strokeWidth = 1.7f + 3f
            strokeIcon(canvas, icon, paint)
        }
        paint.color = color
        paint.strokeWidth = 1.7f
        strokeIcon(canvas, icon, paint)
        canvas.restore()
    }

    private fun strokeIcon(canvas: Canvas, icon: KeyIcon, paint: Paint) {
        when (icon) {
            KeyIcon.DELETE -> drawDelete(canvas, paint)
            KeyIcon.RETURN -> drawReturn(canvas, paint)
            KeyIcon.CHECK -> drawCheck(canvas, paint)
            KeyIcon.GLOBE -> drawGlobe(canvas, paint)
            KeyIcon.SYMBOLS -> drawSymbols(canvas, paint)
            KeyIcon.CLIPBOARD -> drawClipboard(canvas, paint)
            KeyIcon.UP -> drawUp(canvas, paint)
            KeyIcon.DOWN -> drawDown(canvas, paint)
            KeyIcon.TRASH -> drawTrash(canvas, paint)
            KeyIcon.MICROPHONE -> drawMicrophone(canvas, paint)
            KeyIcon.KEYBOARD -> drawKeyboard(canvas, paint)
            KeyIcon.SMILE -> drawSmile(canvas, paint)
            KeyIcon.SPACE -> drawSpace(canvas, paint)
            KeyIcon.PEN -> drawPen(canvas, paint)
            KeyIcon.GEAR -> drawGear(canvas, paint)
            KeyIcon.HIDE_KEYBOARD -> drawHideKeyboard(canvas, paint)
            KeyIcon.PALETTE -> drawPalette(canvas, paint)
            KeyIcon.CLOCK -> drawClock(canvas, paint)
            KeyIcon.THUMB -> drawThumb(canvas, paint)
            KeyIcon.PERSON -> drawPerson(canvas, paint)
            KeyIcon.PAW -> drawPaw(canvas, paint)
            KeyIcon.FOOD -> drawFood(canvas, paint)
            KeyIcon.TROPHY -> drawTrophy(canvas, paint)
            KeyIcon.BULB -> drawBulb(canvas, paint)
            KeyIcon.HEART -> drawHeart(canvas, paint)
            KeyIcon.CAR -> drawCar(canvas, paint)
            KeyIcon.FLAG -> drawFlag(canvas, paint)
            KeyIcon.SEARCH -> drawSearch(canvas, paint)
        }
    }

    private fun drawDelete(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(8f, 5.5f)
        path.lineTo(20.5f, 5.5f)
        path.lineTo(20.5f, 18.5f)
        path.lineTo(8f, 18.5f)
        path.lineTo(3f, 12f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawLine(11.5f, 9f, 17f, 15f, paint)
        canvas.drawLine(17f, 9f, 11.5f, 15f, paint)
    }

    private fun drawCheck(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(5f, 12.5f)
        path.lineTo(10f, 18f)
        path.lineTo(19.5f, 6.5f)
        canvas.drawPath(path, paint)
    }

    private fun drawReturn(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(18f, 6f)
        path.lineTo(18f, 15.5f)
        path.lineTo(7f, 15.5f)
        canvas.drawPath(path, paint)
        canvas.drawLine(7f, 15.5f, 11.5f, 11f, paint)
        canvas.drawLine(7f, 15.5f, 11.5f, 20f, paint)
    }

    private fun drawGlobe(canvas: Canvas, paint: Paint) {
        canvas.drawCircle(12f, 12f, 8f, paint)
        canvas.drawLine(12f, 4f, 12f, 20f, paint)
        canvas.drawLine(4.2f, 12f, 19.8f, 12f, paint)
        oval.set(8f, 4f, 16f, 20f)
        canvas.drawOval(oval, paint)
    }

    private fun drawSymbols(canvas: Canvas, paint: Paint) {
        canvas.drawLine(9f, 5f, 9f, 19f, paint)
        canvas.drawLine(15f, 5f, 15f, 19f, paint)
        canvas.drawLine(5f, 9f, 19f, 9f, paint)
        canvas.drawLine(5f, 15f, 19f, 15f, paint)
    }

    /** A board with a clip, in the same 24-unit stroke as the key icons. */
    private fun drawClipboard(canvas: Canvas, paint: Paint) {
        oval.set(5f, 7f, 19f, 21f)
        canvas.drawRoundRect(oval, 2.2f, 2.2f, paint)
        oval.set(9f, 3f, 15f, 9f)
        canvas.drawRoundRect(oval, 1.6f, 1.6f, paint)
        canvas.drawLine(10.2f, 6f, 13.8f, 6f, paint)
    }

    private fun drawUp(canvas: Canvas, paint: Paint) {
        canvas.drawLine(12f, 19f, 12f, 5.5f, paint)
        canvas.drawLine(12f, 5.5f, 6.5f, 11f, paint)
        canvas.drawLine(12f, 5.5f, 17.5f, 11f, paint)
    }

    private fun drawDown(canvas: Canvas, paint: Paint) {
        canvas.drawLine(12f, 5f, 12f, 18.5f, paint)
        canvas.drawLine(12f, 18.5f, 6.5f, 13f, paint)
        canvas.drawLine(12f, 18.5f, 17.5f, 13f, paint)
    }

    private fun drawTrash(canvas: Canvas, paint: Paint) {
        canvas.drawLine(5f, 7.5f, 19f, 7.5f, paint)
        canvas.drawLine(9f, 7.5f, 10f, 4.5f, paint)
        canvas.drawLine(15f, 7.5f, 14f, 4.5f, paint)
        canvas.drawLine(10f, 4.5f, 14f, 4.5f, paint)
        path.reset()
        path.moveTo(7f, 7.5f)
        path.lineTo(8.2f, 20f)
        path.lineTo(15.8f, 20f)
        path.lineTo(17f, 7.5f)
        canvas.drawPath(path, paint)
        canvas.drawLine(10.2f, 11f, 10.6f, 17f, paint)
        canvas.drawLine(13.8f, 11f, 13.4f, 17f, paint)
    }

    private fun drawMicrophone(canvas: Canvas, paint: Paint) {
        oval.set(9f, 3f, 15f, 12f)
        canvas.drawRoundRect(oval, 3f, 3f, paint)
        path.reset()
        path.moveTo(7f, 10f)
        path.quadTo(7f, 17f, 12f, 17f)
        path.quadTo(17f, 17f, 17f, 10f)
        canvas.drawPath(path, paint)
        canvas.drawLine(12f, 17f, 12f, 20.5f, paint)
        canvas.drawLine(8.5f, 20.5f, 15.5f, 20.5f, paint)
    }

    private fun drawKeyboard(canvas: Canvas, paint: Paint) {
        oval.set(3f, 6f, 21f, 18.5f)
        canvas.drawRoundRect(oval, 2f, 2f, paint)
        canvas.drawLine(6.5f, 10f, 9.5f, 10f, paint)
        canvas.drawLine(11.2f, 10f, 17.5f, 10f, paint)
        canvas.drawLine(8f, 14f, 16f, 14f, paint)
    }

    /** A face as large as the globe, so the two keys beside each other match. */
    private fun drawSmile(canvas: Canvas, paint: Paint) {
        canvas.drawCircle(12f, 12f, 8f, paint)
        canvas.drawLine(9.3f, 9.4f, 9.3f, 10.4f, paint)
        canvas.drawLine(14.7f, 9.4f, 14.7f, 10.4f, paint)
        path.reset()
        path.moveTo(8.2f, 13.8f)
        path.quadTo(12f, 18f, 15.8f, 13.8f)
        canvas.drawPath(path, paint)
    }

    /** The open box, the usual sign for a space. */
    private fun drawSpace(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(3f, 10f)
        path.lineTo(3f, 15f)
        path.lineTo(21f, 15f)
        path.lineTo(21f, 10f)
        canvas.drawPath(path, paint)
    }

    private fun drawPen(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(4.5f, 19.5f)
        path.lineTo(5.6f, 14.9f)
        path.lineTo(16f, 4.5f)
        path.lineTo(19.5f, 8f)
        path.lineTo(9.1f, 18.4f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawLine(13.4f, 7.1f, 16.9f, 10.6f, paint)
    }

    private val gear = Path().apply {
        for (tooth in 0 until GEAR_TEETH) {
            val middle = tooth * 2 * Math.PI / GEAR_TEETH - Math.PI / 2
            for ((turn, radius) in GEAR_TOOTH) {
                val x = 12f + radius * kotlin.math.cos(middle + turn).toFloat()
                val y = 12f + radius * kotlin.math.sin(middle + turn).toFloat()
                if (isEmpty) moveTo(x, y) else lineTo(x, y)
            }
        }
        close()
    }

    private fun drawGear(canvas: Canvas, paint: Paint) {
        canvas.drawPath(gear, paint)
        canvas.drawCircle(12f, 12f, 2.8f, paint)
    }

    /** A keyboard with an arrow under it, pointing down. */
    private fun drawHideKeyboard(canvas: Canvas, paint: Paint) {
        oval.set(3f, 3.5f, 21f, 14.5f)
        canvas.drawRoundRect(oval, 2f, 2f, paint)
        canvas.drawLine(6.5f, 7.2f, 9.5f, 7.2f, paint)
        canvas.drawLine(11.2f, 7.2f, 17.5f, 7.2f, paint)
        canvas.drawLine(8f, 10.9f, 16f, 10.9f, paint)
        path.reset()
        path.moveTo(9f, 18f)
        path.lineTo(12f, 21f)
        path.lineTo(15f, 18f)
        canvas.drawPath(path, paint)
    }

    private fun drawPalette(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(12f, 20.5f)
        path.cubicTo(7.3f, 20.5f, 3.5f, 16.7f, 3.5f, 12f)
        path.cubicTo(3.5f, 7.3f, 7.3f, 3.5f, 12f, 3.5f)
        path.cubicTo(16.7f, 3.5f, 20.5f, 6.9f, 20.5f, 11f)
        path.cubicTo(20.5f, 13.6f, 18.5f, 15.3f, 16f, 15.3f)
        path.lineTo(14.8f, 15.3f)
        path.cubicTo(13.3f, 15.3f, 12.6f, 16.7f, 13.4f, 17.9f)
        path.cubicTo(14.2f, 19.1f, 13.5f, 20.5f, 12f, 20.5f)
        path.close()
        canvas.drawPath(path, paint)
        // Round caps make a dot of a line this short.
        canvas.drawLine(7.8f, 12.2f, 7.9f, 12.2f, paint)
        canvas.drawLine(10.4f, 8.2f, 10.5f, 8.2f, paint)
        canvas.drawLine(15f, 8.4f, 15.1f, 8.4f, paint)
    }

    private fun drawClock(canvas: Canvas, paint: Paint) {
        canvas.drawCircle(12f, 12f, 8f, paint)
        canvas.drawLine(12f, 7.4f, 12f, 12f, paint)
        canvas.drawLine(12f, 12f, 15.2f, 13.8f, paint)
    }

    private fun drawThumb(canvas: Canvas, paint: Paint) {
        oval.set(3.5f, 11f, 6.9f, 20f)
        canvas.drawRoundRect(oval, 0.8f, 0.8f, paint)
        path.reset()
        path.moveTo(6.9f, 11.6f)
        path.lineTo(10.6f, 4f)
        path.quadTo(13.1f, 4f, 13.1f, 6.6f)
        path.lineTo(12.6f, 9.6f)
        path.lineTo(18.3f, 9.6f)
        path.quadTo(20.6f, 9.6f, 20.3f, 11.9f)
        path.lineTo(19.3f, 18f)
        path.quadTo(18.9f, 20f, 16.9f, 20f)
        path.lineTo(6.9f, 20f)
        canvas.drawPath(path, paint)
    }

    private fun drawPerson(canvas: Canvas, paint: Paint) {
        canvas.drawCircle(12f, 7.6f, 3.6f, paint)
        path.reset()
        path.moveTo(4.8f, 20f)
        path.cubicTo(4.8f, 15.8f, 8f, 14f, 12f, 14f)
        path.cubicTo(16f, 14f, 19.2f, 15.8f, 19.2f, 20f)
        canvas.drawPath(path, paint)
    }

    private fun drawPaw(canvas: Canvas, paint: Paint) {
        for (toe in PAW_TOES) {
            oval.set(toe.first - 1.5f, toe.second - 2f, toe.first + 1.5f, toe.second + 2f)
            canvas.drawOval(oval, paint)
        }
        path.reset()
        path.moveTo(12f, 12.4f)
        path.cubicTo(15f, 12.4f, 17.4f, 15.4f, 17.4f, 17.6f)
        path.cubicTo(17.4f, 19.6f, 15.6f, 20f, 14.4f, 19.6f)
        path.cubicTo(12.8f, 19.1f, 11.2f, 19.1f, 9.6f, 19.6f)
        path.cubicTo(8.4f, 20f, 6.6f, 19.6f, 6.6f, 17.6f)
        path.cubicTo(6.6f, 15.4f, 9f, 12.4f, 12f, 12.4f)
        path.close()
        canvas.drawPath(path, paint)
    }

    /** A fork and a knife. */
    private fun drawFood(canvas: Canvas, paint: Paint) {
        canvas.drawLine(8f, 3.5f, 8f, 20.5f, paint)
        path.reset()
        path.moveTo(5f, 3.5f)
        path.lineTo(5f, 7.6f)
        path.quadTo(5f, 10.8f, 8f, 10.8f)
        path.quadTo(11f, 10.8f, 11f, 7.6f)
        path.lineTo(11f, 3.5f)
        path.moveTo(16.2f, 20.5f)
        path.lineTo(16.2f, 3.5f)
        path.quadTo(19.8f, 6f, 19.8f, 11.4f)
        path.quadTo(19.8f, 13.2f, 18f, 13.2f)
        path.lineTo(16.2f, 13.2f)
        canvas.drawPath(path, paint)
    }

    private fun drawTrophy(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(7.5f, 4f)
        path.lineTo(16.5f, 4f)
        path.lineTo(16.5f, 9.5f)
        path.cubicTo(16.5f, 12.4f, 14.6f, 14.4f, 12f, 14.4f)
        path.cubicTo(9.4f, 14.4f, 7.5f, 12.4f, 7.5f, 9.5f)
        path.close()
        path.moveTo(7.5f, 5.8f)
        path.lineTo(4f, 5.8f)
        path.quadTo(4f, 10.4f, 7.8f, 10.8f)
        path.moveTo(16.5f, 5.8f)
        path.lineTo(20f, 5.8f)
        path.quadTo(20f, 10.4f, 16.2f, 10.8f)
        canvas.drawPath(path, paint)
        canvas.drawLine(12f, 14.4f, 12f, 20f, paint)
        canvas.drawLine(8.4f, 20f, 15.6f, 20f, paint)
    }

    private fun drawBulb(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(9.5f, 16.4f)
        path.cubicTo(9.5f, 14f, 6.2f, 13f, 6.2f, 9.2f)
        path.cubicTo(6.2f, 6f, 8.8f, 3.5f, 12f, 3.5f)
        path.cubicTo(15.2f, 3.5f, 17.8f, 6f, 17.8f, 9.2f)
        path.cubicTo(17.8f, 13f, 14.5f, 14f, 14.5f, 16.4f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawLine(10f, 19.8f, 14f, 19.8f, paint)
    }

    private fun drawHeart(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(12f, 20f)
        path.cubicTo(5f, 15f, 3.5f, 11.6f, 3.5f, 9f)
        path.cubicTo(3.5f, 6.3f, 5.6f, 4.5f, 7.9f, 4.5f)
        path.cubicTo(9.7f, 4.5f, 11.2f, 5.4f, 12f, 7f)
        path.cubicTo(12.8f, 5.4f, 14.3f, 4.5f, 16.1f, 4.5f)
        path.cubicTo(18.4f, 4.5f, 20.5f, 6.3f, 20.5f, 9f)
        path.cubicTo(20.5f, 11.6f, 19f, 15f, 12f, 20f)
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun drawCar(canvas: Canvas, paint: Paint) {
        path.reset()
        path.moveTo(4f, 17f)
        path.lineTo(4f, 12.2f)
        path.lineTo(6.1f, 7.2f)
        path.quadTo(6.6f, 6f, 8f, 6f)
        path.lineTo(16f, 6f)
        path.quadTo(17.4f, 6f, 17.9f, 7.2f)
        path.lineTo(20f, 12.2f)
        path.lineTo(20f, 17f)
        path.close()
        canvas.drawPath(path, paint)
        canvas.drawLine(4f, 11.8f, 20f, 11.8f, paint)
        canvas.drawLine(7.2f, 14.5f, 7.8f, 14.5f, paint)
        canvas.drawLine(16.2f, 14.5f, 16.8f, 14.5f, paint)
        canvas.drawLine(6.4f, 17f, 6.4f, 19.4f, paint)
        canvas.drawLine(17.6f, 17f, 17.6f, 19.4f, paint)
    }

    private fun drawFlag(canvas: Canvas, paint: Paint) {
        canvas.drawLine(6f, 3.5f, 6f, 20.5f, paint)
        path.reset()
        path.moveTo(6f, 4.6f)
        path.cubicTo(9.5f, 3f, 13f, 6.6f, 19f, 4.6f)
        path.lineTo(19f, 13.6f)
        path.cubicTo(13f, 15.6f, 9.5f, 12f, 6f, 13.6f)
        canvas.drawPath(path, paint)
    }

    private val PAW_TOES = listOf(5.4f to 11.2f, 9.4f to 6.8f, 14.6f to 6.8f, 18.6f to 11.2f)

    private fun drawSearch(canvas: Canvas, paint: Paint) {
        canvas.drawCircle(10.5f, 10.5f, 6f, paint)
        canvas.drawLine(15f, 15f, 20f, 20f, paint)
    }

    private const val GEAR_TEETH = 8

    /** The corners of one tooth, as an angle from its middle and a distance from the centre. */
    private val GEAR_TOOTH: List<Pair<Double, Float>>
        get() = listOf(-0.26 to 6.6f, -0.17 to 8.8f, 0.17 to 8.8f, 0.26 to 6.6f)
}
