package com.fskeyboard.ime.candidate

import android.graphics.Canvas
import android.graphics.Paint
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ReplacementSpan

/** Draws the reading, and the caret while the user moved it inside. */
internal object ReadingCaret {
    /** Of the text size. */
    private const val LINE = 0.11f
    private const val GAP = 0.3f

    /** How far into the visible part the caret stands when the reading is too long for it. */
    private const val KEEP_AT = 0.6f

    /**
     * How far a reading of [textWidth] moves left, so a caret at [caretX] stays inside [available].
     * Neither end leaves a blank.
     */
    fun shift(textWidth: Float, available: Float, caretX: Float): Float {
        val hidden = textWidth - available
        if (hidden <= 0f) return 0f
        return (caretX - available * KEEP_AT).coerceIn(0f, hidden)
    }

    /**
     * [text] from [left], at most [available] wide. Without a [caret] the end of a long one is cut off.
     * With one, the part around the caret is shown.
     */
    fun draw(canvas: Canvas, text: String, caret: Int?, left: Float, available: Float, baseline: Float, paint: TextPaint) {
        if (caret == null) {
            val shown = TextUtils.ellipsize(text, paint, available, TextUtils.TruncateAt.END)
            canvas.drawText(shown, 0, shown.length, left, baseline, paint)
            return
        }
        val at = caret.coerceIn(0, text.length)
        val caretX = paint.measureText(text, 0, at)
        val x = left - shift(paint.measureText(text), available, caretX)
        val half = lineWidth(paint) / 2f
        canvas.save()
        // The line may stand at the very edge of the text.
        canvas.clipRect(left - half * 2f, baseline + paint.ascent(), left + available + half * 2f, baseline + paint.descent())
        canvas.drawText(text, x, baseline, paint)
        line(canvas, x + caretX, baseline, paint)
        canvas.restore()
    }

    /** [text] with the caret in it, for a text view. */
    fun mark(text: String, caret: Int?): CharSequence {
        if (caret == null) return text
        val at = caret.coerceIn(0, text.length)
        return SpannableStringBuilder(text).insert(at, "|").apply {
            setSpan(Line(), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun lineWidth(paint: Paint): Float = paint.textSize * LINE

    private fun line(canvas: Canvas, x: Float, baseline: Float, paint: Paint) {
        val half = lineWidth(paint) / 2f
        canvas.drawRect(x - half, baseline + paint.ascent() * 0.95f, x + half, baseline + paint.descent(), paint)
    }

    private class Line : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, metrics: Paint.FontMetricsInt?): Int =
            (paint.textSize * GAP).toInt()

        override fun draw(
            canvas: Canvas, text: CharSequence?, start: Int, end: Int,
            x: Float, top: Int, y: Int, bottom: Int, paint: Paint,
        ) = line(canvas, x + paint.textSize * GAP / 2f, y.toFloat(), paint)
    }
}
