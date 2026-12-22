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
        reportedBaseline: Float = Float.NaN,
    ): PreviewSpot {
        val lineHeight = markerBottom - markerTop
        // At the start of a line the previous char sits on the line above: only trust it when it
        // overlaps the cursor's line by more than half of the smaller of the two heights.
        val usable = prevChar != null && prevChar.height > 0f && run {
            val overlap = minOf(prevChar.bottom, markerBottom) - maxOf(prevChar.top, markerTop)
            val smaller = minOf(prevChar.height, lineHeight)
            smaller > 0f && overlap > smaller / 2f
        }
        val prev = if (usable) prevChar else null
        val top = prev?.top ?: markerTop
        val bottom = prev?.bottom ?: markerBottom
        val hasPrev = prev != null
        var size = if (hasPrev) prev!!.height else fallbackSize
        val em = descent - ascent
        // Without a char box the size is a guess: only shrink it when the glyph would overflow the line.
        if (!hasPrev && lineHeight > 0f && em > 0f && em * size > lineHeight) size = lineHeight / em
        val glyphHeight = em * size
        val center = (top + bottom) / 2f
        val centered = center - glyphHeight / 2f - ascent * size
        // Keep the editor's own baseline when it is sane, so apps that were already right don't move.
        val useReported = !reportedBaseline.isNaN() && lineHeight > 0f &&
            reportedBaseline >= markerTop && reportedBaseline < markerBottom &&
            Math.abs(reportedBaseline - centered) < 0.15f * lineHeight
        return PreviewSpot(cursorX + gap, if (useReported) reportedBaseline else centered, size)
    }
}
