package com.fskeyboard.ime.handwriting

/** One character laid out by [TextEstimator]: UTF-16 offsets [start, end) in the field and its box. */
internal class EstimatedChar(val start: Int, val end: Int, val box: Box)

/** How to remove a range of text with the input connection. */
internal sealed interface DeletePlan {
    /** `deleteSurroundingText(before, after)`: the range includes the cursor. */
    data class Surrounding(val before: Int, val after: Int) : DeletePlan

    /** Select [start, end) and replace it with nothing: the range does not include the cursor. */
    data class Select(val start: Int, val end: Int) : DeletePlan
}

/** What a scribble over estimated characters deletes: [area] is the union of their boxes (screen). */
internal data class EstimatedDelete(val plan: DeletePlan, val area: Box, val length: Int)

/**
 * Guesses where characters are when the editor reports no boxes: lays the text around the cursor
 * out on one line from the cursor outwards, one character width at a time. Plain Kotlin so it can
 * be unit tested without Android.
 */
internal object TextEstimator {
    /**
     * Boxes for the characters on the cursor's line. [before] and [after] are the text around the
     * cursor (only the part on the same line is used); [widthOf] measures one character (a string
     * holding one code point). Characters wholly outside [limit] (the editor's bounds) end the layout
     * on that side. The result is ordered by offset.
     */
    fun layout(
        cursorX: Float,
        top: Float,
        bottom: Float,
        selectionStart: Int,
        before: String,
        after: String,
        limit: Box?,
        widthOf: (String) -> Float,
    ): List<EstimatedChar> {
        if (selectionStart < 0) return emptyList()
        val left = ArrayList<EstimatedChar>()
        val line = before.substringAfterLast('\n')
        var x = cursorX
        var end = selectionStart
        var i = line.length
        while (i > 0) {
            val cp = line.codePointBefore(i)
            val len = Character.charCount(cp)
            val w = widthOf(String(Character.toChars(cp)))
            val box = Box(x - w, top, x, bottom)
            if (limit != null && box.right <= limit.left) break
            left.add(EstimatedChar(end - len, end, box))
            x -= w
            end -= len
            i -= len
        }
        left.reverse()
        val out = ArrayList<EstimatedChar>(left)
        val lineAfter = after.substringBefore('\n')
        x = cursorX
        var start = selectionStart
        i = 0
        while (i < lineAfter.length) {
            val cp = lineAfter.codePointAt(i)
            val len = Character.charCount(cp)
            val w = widthOf(String(Character.toChars(cp)))
            val box = Box(x, top, x + w, bottom)
            if (limit != null && box.left >= limit.right) break
            out.add(EstimatedChar(start, start + len, box))
            x += w
            start += len
            i += len
        }
        return out
    }

    /**
     * The characters the stroke covers (same rule as [InkGestures.overlapsText]) as one run from the
     * first to the last of them, or null when it covers none.
     */
    fun covered(chars: List<EstimatedChar>, stroke: Box, selectionStart: Int): EstimatedDelete? {
        val picked = InkGestures.selectCovered(stroke, chars.map { it.box })
        if (picked.isEmpty()) return null
        val hit = picked.map { chars[it] }
        val start = hit.minOf { it.start }
        val end = hit.maxOf { it.end }
        val run = chars.filter { it.start >= start && it.end <= end }
        val area = Box(
            run.minOf { it.box.left },
            run.minOf { it.box.top },
            run.maxOf { it.box.right },
            run.maxOf { it.box.bottom },
        )
        return EstimatedDelete(planDelete(selectionStart, start, end), area, end - start)
    }

    fun planDelete(selectionStart: Int, start: Int, end: Int): DeletePlan =
        if (selectionStart in start..end) DeletePlan.Surrounding(selectionStart - start, end - selectionStart)
        else DeletePlan.Select(start, end)
}
