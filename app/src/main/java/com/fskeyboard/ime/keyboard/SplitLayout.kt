package com.fskeyboard.ime.keyboard

import kotlin.math.min

/**
 * Landscape geometry. Each half of a row is a run of cells. A zhuyin cell is
 * [Metrics.zhuyinCell] wide and a letter or symbol cell is [LATIN_SCALE] times
 * that, so five letter cells are as wide as six zhuyin cells. A [KeyRow] stores
 * where each key starts, and how many cells it takes, inside its own half. The
 * left half starts at the outer edge and the right half ends at the other one.
 */
internal object SplitLayout {
    /** Blank between the screen side and the outer cells, in dp. */
    const val EDGE_DP = 4f

    /** Cells in one half of a zhuyin row, and in one half of a letter row. */
    const val ZHUYIN_SPAN = 6f
    const val LATIN_SPAN = 5f

    /** Letter and symbol cells are this much wider than zhuyin cells. */
    const val LATIN_SCALE = 1.2f

    const val CELL_SHARE = 0.0585f
    const val MIN_CELL_DP = 34f
    const val MAX_CELL_DP = 52f

    const val MIN_ROW_DP = 28f

    /** The number pad rows are this much lower than the landscape setting, in dp. */
    const val NUMBER_TRIM_DP = 4f
    const val HEIGHT_SHARE = 0.5f

    /** Candidates sit in the middle blank, so the bar above is gone and the rows grow. */
    const val CENTERED_ROW_DP = 40f
    const val CENTERED_HEIGHT_SHARE = 0.62f

    /** The candidate bar above the key area, in dp. Panels give it back. */
    const val CANDIDATE_BAR_DP = 40f
    const val MIN_PANEL_DP = 140f

    /** Height taken back from the bottom spacer, in dp. */
    const val GROWTH_DP = 28

    /** Sizes in px. [rowHeight] is the pitch of one row. */
    data class Metrics(
        val width: Float,
        val edge: Float,
        val zhuyinCell: Float,
        val rowHeight: Float,
    ) {
        val latinCell: Float get() = zhuyinCell * LATIN_SCALE
    }

    /** Pure sizing from the view width, the screen height, the row count and density. */
    fun metrics(
        widthPx: Float,
        screenHeightPx: Float,
        rows: Int,
        density: Float,
        centered: Boolean = false,
        settingDp: Float = CENTERED_ROW_DP,
    ): Metrics {
        val widthDp = widthPx / density
        val screenDp = screenHeightPx / density
        val cellDp = ((widthDp - 2f * EDGE_DP) * CELL_SHARE).coerceIn(MIN_CELL_DP, MAX_CELL_DP)
        val rowDp = rowDp(screenDp, rows, centered, settingDp)
        return Metrics(widthPx, EDGE_DP * density, cellDp * density, rowDp * density)
    }

    /**
     * Pitch of one row in dp. [centered] is the layout whose candidates sit in the middle.
     * [settingDp] is the landscape row height setting. The number pad uses it minus [NUMBER_TRIM_DP].
     */
    fun rowDp(screenDp: Float, rows: Int, centered: Boolean, settingDp: Float = CENTERED_ROW_DP): Float {
        val base = if (centered) settingDp else settingDp - NUMBER_TRIM_DP
        val share = if (centered) CENTERED_HEIGHT_SHARE else HEIGHT_SHARE
        return if (rows > 0) min(base, screenDp * share / rows).coerceAtLeast(MIN_ROW_DP) else base
    }

    private fun cell(row: KeyRow, m: Metrics): Float = m.zhuyinCell * row.splitScale

    fun left(row: KeyRow, index: Int, m: Metrics): Float {
        val cell = cell(row, m)
        val base = if (index < row.splitAt) m.edge else m.width - m.edge - row.splitSpan * cell
        return base + row.splitX[index] * cell
    }

    fun right(row: KeyRow, index: Int, m: Metrics): Float =
        left(row, index, m) + row.splitW[index] * cell(row, m)

    /**
     * Delete sits left of Enter, and a slip onto Enter can send the message. The border
     * between them moves this many cells toward Enter, in cells of the row.
     */
    const val DELETE_REACH = 0.2f

    private fun deleteBeforeEnter(row: KeyRow, index: Int): Boolean =
        index + 1 < row.keys.size && index + 1 != row.splitAt &&
            row.keys[index].action == KeyAction.Backspace &&
            row.keys[index + 1].action == KeyAction.Enter

    /** Left edge of the touch area. Draws as [left] unless the key is Enter right of Delete. */
    fun hitLeft(row: KeyRow, index: Int, m: Metrics): Float {
        val shift = if (index > 0 && deleteBeforeEnter(row, index - 1)) DELETE_REACH else 0f
        return left(row, index, m) + shift * cell(row, m)
    }

    /** Right edge of the touch area. Draws as [right] unless the key is Delete left of Enter. */
    fun hitRight(row: KeyRow, index: Int, m: Metrics): Float {
        val shift = if (deleteBeforeEnter(row, index)) DELETE_REACH else 0f
        return right(row, index, m) + shift * cell(row, m)
    }

    /**
     * The blank between the two halves, as (left bound, right bound) in px.
     * The left bound is the right edge of the left half, the right bound is the
     * left edge of the right half, both taken over every row.
     */
    fun blank(rows: List<KeyRow>, m: Metrics): Pair<Float, Float>? {
        var leftBound = Float.NEGATIVE_INFINITY
        var rightBound = Float.POSITIVE_INFINITY
        for (row in rows) {
            if (row.splitX.isEmpty() || row.splitAt <= 0 || row.splitAt >= row.keys.size) continue
            for (index in row.keys.indices) {
                if (index < row.splitAt) {
                    leftBound = maxOf(leftBound, right(row, index, m))
                } else {
                    rightBound = min(rightBound, left(row, index, m))
                }
            }
        }
        if (leftBound == Float.NEGATIVE_INFINITY || rightBound == Float.POSITIVE_INFINITY) return null
        return leftBound to rightBound
    }

    /**
     * Height in dp of the emoji panel and the handwriting keys in landscape. The panel plus the
     * [CANDIDATE_BAR_DP] bar is as tall as the zhuyin key area, so switching does not jump.
     */
    fun panelDp(screenDp: Float, settingDp: Float): Float {
        val keyArea = rowDp(screenDp, KeyboardHeight.FALLBACK_ROW_COUNT, true, settingDp) *
            KeyboardHeight.FALLBACK_ROW_COUNT
        return (keyArea - CANDIDATE_BAR_DP).coerceAtLeast(MIN_PANEL_DP)
    }
}
