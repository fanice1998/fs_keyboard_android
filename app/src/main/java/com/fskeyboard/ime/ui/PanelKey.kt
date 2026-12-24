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
    val shape = GradientDrawable().apply {
        cornerRadius = colors.keyCornerDp * density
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
