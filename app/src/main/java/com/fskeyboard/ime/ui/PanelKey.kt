package com.fskeyboard.ime.ui

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup

private const val PANEL_KEY_GAP_DP = 2f

/**
 * What a panel beside the keys draws with. [keys] is the same look the keys have, for the keys on
 * the panel. It is null while nothing of the theme was changed: panels then keep the keys they had
 * before themes.
 */
internal data class PanelLook(val colors: PanelColors, val keys: ResolvedKeyboard?, val night: Boolean)

/**
 * A panel that takes the place of the keys. The keyboard hands the theme to every one of these on
 * its stage, so a new panel only has to implement this to follow the theme.
 */
internal interface ThemedPanel {
    fun applyLook(look: PanelLook)
}

/** Hands [look] to every panel directly inside this view. */
internal fun ViewGroup.applyLookToPanels(look: PanelLook) {
    for (index in 0 until childCount) (getChildAt(index) as? ThemedPanel)?.applyLook(look)
}

/**
 * Fills a small button that is not a key, like the retry button of the handwriting page. The stock
 * look keeps its square fill. A theme rounds it like the main keys. The view keeps its padding, so
 * its size does not change. Real keys on a panel go through [com.fskeyboard.ime.keyboard.KeyboardView.placed] instead.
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
