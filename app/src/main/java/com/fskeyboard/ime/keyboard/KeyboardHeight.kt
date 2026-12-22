package com.fskeyboard.ime.keyboard

import kotlin.math.roundToInt

/** Row height of the key area, in dp. The candidate bar is separate. */
internal object KeyboardHeight {
    const val STANDARD_ROW_DP = 46
    const val DEFAULT_ROW_DP = 42
    const val MIN_ROW_DP = 36
    const val MAX_ROW_DP = 64

    fun clamp(rowDp: Int): Int = rowDp.coerceIn(MIN_ROW_DP, MAX_ROW_DP)

    /** Landscape row height in dp. 40 dp is 100%. */
    const val DEFAULT_LANDSCAPE_ROW_DP = 40
    const val MIN_LANDSCAPE_ROW_DP = 32
    const val MAX_LANDSCAPE_ROW_DP = 48

    fun clampLandscape(rowDp: Int): Int =
        rowDp.coerceIn(MIN_LANDSCAPE_ROW_DP, MAX_LANDSCAPE_ROW_DP)

    fun landscapePercent(rowDp: Int): Int =
        (clampLandscape(rowDp) * 100f / DEFAULT_LANDSCAPE_ROW_DP).roundToInt()

    /** Percentage relative to the standard 46 dp row height (42 dp is 91%). */
    fun percentOfDefault(rowDp: Int): Int =
        (clamp(rowDp) * 100f / STANDARD_ROW_DP).roundToInt()

    /**
     * Zhuyin is four phonetic rows plus the bottom row. Used when no rows
     * have been built yet, so the key area does not measure to nothing.
     */
    const val FALLBACK_ROW_COUNT = 5

    /** A non-positive value keeps [DEFAULT_ROW_DP]. Zero must not collapse the keys. */
    fun rowDpOrDefault(rowDp: Int): Int = if (rowDp > 0) clamp(rowDp) else DEFAULT_ROW_DP

    /**
     * Pixel height of the key area: `rows * dp(rowDp) + dp(6)`.
     * An empty row list still reserves [FALLBACK_ROW_COUNT].
     */
    fun keyAreaHeightPx(rowCount: Int, rowDp: Int, density: Float): Int {
        val rows = if (rowCount > 0) rowCount else FALLBACK_ROW_COUNT
        val rowPx = (rowDpOrDefault(rowDp) * density).toInt()
        val padPx = (6f * density).toInt()
        return (rows * rowPx + padPx).coerceAtLeast(1)
    }
}
