package com.fskeyboard.ime.settings

import android.content.Context
import android.text.TextPaint
import android.util.TypedValue
import android.widget.TextView

/**
 * A text for a narrow place. When its longest word is wider than the room, the whole text gets
 * smaller, so the word is not broken in two. Words are longer in some languages than in others.
 */
internal class WordFitTextView(context: Context) : TextView(context) {
    private var fullSize = textSize
    private var fitting = false

    override fun setTextSize(unit: Int, size: Float) {
        super.setTextSize(unit, size)
        if (!fitting) fullSize = textSize
    }

    /** The size changes while the text is measured, and that must not ask for another layout. */
    override fun requestLayout() {
        if (!fitting) super.requestLayout()
    }

    /** A TextView of a fixed width may keep its height for a new text, but the new text can have another size. */
    override fun onTextChanged(text: CharSequence?, start: Int, lengthBefore: Int, lengthAfter: Int) {
        super.onTextChanged(text, start, lengthBefore, lengthAfter)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val room = MeasureSpec.getSize(widthMeasureSpec) - compoundPaddingLeft - compoundPaddingRight
        val fits = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED || room <= 0) fullSize else sizeFor(room)
        if (fits != textSize) {
            fitting = true
            setTextSize(TypedValue.COMPLEX_UNIT_PX, fits)
            fitting = false
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun sizeFor(room: Int): Float {
        val measure = TextPaint(paint).apply { textSize = fullSize }
        val longest = text.split(' ', '\n').maxOf { measure.measureText(it) }
        // Chinese can break anywhere, so a line of it is not one word.
        if (longest <= room || text.any { Character.isIdeographic(it.code) }) return fullSize
        return (fullSize * room / longest * 0.98f).coerceAtLeast(fullSize * SMALLEST)
    }

    private companion object {
        const val SMALLEST = 0.5f
    }
}
