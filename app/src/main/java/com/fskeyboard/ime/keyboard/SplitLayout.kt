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

    const val ROW_DP = 36f
    const val MIN_ROW_DP = 28f
    const val HEIGHT_SHARE = 0.5f

    /** Candidates sit in the middle blank, so the bar above is gone and the rows grow. */
    const val CENTERED_ROW_DP = 40f
    const val CENTERED_HEIGHT_SHARE = 0.55f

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
    ): Metrics {
        val widthDp = widthPx / density
        val screenDp = screenHeightPx / density
        val cellDp = ((widthDp - 2f * EDGE_DP) * CELL_SHARE).coerceIn(MIN_CELL_DP, MAX_CELL_DP)
        val rowDp = rowDp(screenDp, rows, centered)
        return Metrics(widthPx, EDGE_DP * density, cellDp * density, rowDp * density)
    }

    /** Pitch of one row in dp. [centered] is the layout whose candidates sit in the middle. */
    fun rowDp(screenDp: Float, rows: Int, centered: Boolean): Float {
        val base = if (centered) CENTERED_ROW_DP else ROW_DP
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
}
