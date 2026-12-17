package com.fskeyboard.ime.keyboard

/**
 * On the English keyboard a row can start or end with a blank (asdf row).
 * The first key's hit target reaches over the leading blank and the last key's over the
 * trailing blank. The drawn key does not change.
 */
internal object LatinEdgeReach {
    /** Returns the hit [left, right] of the key at [index] in a row of [count] keys. */
    fun hit(
        index: Int,
        count: Int,
        left: Float,
        right: Float,
        leadingBlank: Float,
        trailingBlank: Float,
    ): Pair<Float, Float> {
        val hitLeft = if (index == 0 && leadingBlank > 0f) left - leadingBlank else left
        val hitRight = if (index == count - 1 && trailingBlank > 0f) right + trailingBlank else right
        return hitLeft to hitRight
    }
}
