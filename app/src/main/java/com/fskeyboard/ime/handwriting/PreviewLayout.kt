package com.fskeyboard.ime.handwriting

/** Where the preview text is drawn: left edge, baseline and text size, in the ink view's pixels. */
internal data class PreviewSpot(val x: Float, val baseline: Float, val textSize: Float)

/** Pure layout of the preview text next to the cursor. All inputs are already in the ink view's pixels. */
internal object PreviewLayout {
    /**
     * [cursorX] is the cursor's x, [markerTop]/[markerBottom] its vertical extent. [prevChar] is the box
     * of the character before the cursor, when the editor gives it. [fallbackSize] is the editor's text
     * size already scaled to pixels. [ascent] and [descent] are the paint's font metrics at size 1
     * (ascent negative), so they scale with the text size.
     */
    fun compute(
        cursorX: Float,
        markerTop: Float,
        markerBottom: Float,
        prevChar: Box?,
        fallbackSize: Float,
        ascent: Float,
        descent: Float,
        gap: Float,
    ): PreviewSpot {
        val top = prevChar?.top ?: markerTop
        val bottom = prevChar?.bottom ?: markerBottom
        val size = if (prevChar != null && prevChar.height > 0f) prevChar.height else fallbackSize
        val glyphHeight = (descent - ascent) * size
        val center = (top + bottom) / 2f
        val baseline = center - glyphHeight / 2f - ascent * size
        return PreviewSpot(cursorX + gap, baseline, size)
    }
}
