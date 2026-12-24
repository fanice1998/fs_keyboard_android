package com.fskeyboard.ime.ui

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View

private const val PANEL_KEY_GAP_DP = 2f

/**
 * Fills a key of the emoji or handwriting panel. Stock panels keep their square fill. A theme
 * rounds it like the main keys, with a small gap so neighbors do not touch. The view keeps its
 * padding, so its size does not change.
 */
internal fun View.setPanelKeyFill(colors: PanelColors) {
    if (colors.keyCornerDp <= 0) {
        setBackgroundColor(colors.key)
        return
    }
    val density = resources.displayMetrics.density
    val corner = colors.keyCornerDp * density
    val shape = GradientDrawable().apply {
        when (colors.cornerKind) {
            CornerKind.ROUND -> cornerRadius = corner
            // A cut is drawn as a small round here. Only the main keys have true cut corners.
            CornerKind.CUT -> cornerRadius = corner * 0.4f
            CornerKind.LEAF -> {
                val big = corner * 1.5f
                val small = minOf(corner, KeyLook.LEAF_SMALL_MAX_DP * density)
                // Top left, top right, bottom right, bottom left; each is an x and y radius.
                cornerRadii = floatArrayOf(big, big, small, small, big, big, small, small)
            }
        }
        setColor(colors.key)
    }
    // An inset drawable replaces the view's padding when it is set, so put the padding back.
    val left = paddingLeft
    val top = paddingTop
    val right = paddingRight
    val bottom = paddingBottom
    background = InsetDrawable(shape, (PANEL_KEY_GAP_DP * density).toInt())
    setPadding(left, top, right, bottom)
}
