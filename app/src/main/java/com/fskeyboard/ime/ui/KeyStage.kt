package com.fskeyboard.ime.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.fskeyboard.ime.emoji.EmojiKeyboardView
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardView

/**
 * The keyboard decides the height. Overlays are measured to that exact height,
 * so a scrolling candidate list or the voice screen cannot stretch the window.
 * An invisible keyboard still counts. A gone one does not.
 */
internal class KeyStage(context: Context) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val widthSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        // EmojiKeyboardView is added after KeyboardView and stays GONE until
        // emoji mode. Taking the last surface unconditionally keeps that gone
        // view, skips measuring it, and reports its unmeasured height of 0,
        // so the letter keys disappear under the candidate bar. A gone surface
        // must not replace one that is showing. INVISIBLE still counts: the
        // voice screen is laid out at the keyboard's height.
        var keyboard: View? = null
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child !is KeyboardView && child !is EmojiKeyboardView) continue
            if (keyboard == null || child.visibility != GONE) keyboard = child
        }
        val surface = keyboard
        var height = 0
        if (surface != null && surface.visibility != GONE) {
            surface.measure(widthSpec, unspecified)
            height = surface.measuredHeight
            if (height <= 0) {
                height = KeyboardHeight.keyAreaHeightPx(
                    rowCount = 0,
                    rowDp = KeyboardHeight.DEFAULT_ROW_DP,
                    density = resources.displayMetrics.density,
                )
            }
        }
        val exact = MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child === keyboard || child.visibility == GONE) continue
            child.measure(widthSpec, exact)
        }
        setMeasuredDimension(width, height.coerceAtLeast(0))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            child.layout(0, 0, width, height)
        }
    }
}
