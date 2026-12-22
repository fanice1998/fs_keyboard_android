package com.fskeyboard.ime.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.fskeyboard.ime.candidate.CenterCandidateView
import com.fskeyboard.ime.emoji.EmojiKeyboardView
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.keyboard.KeyboardView

/**
 * The keyboard decides the height. Overlays are measured to that exact height,
 * so a scrolling candidate list or the voice screen cannot stretch the window.
 * An invisible keyboard still counts. A gone one does not.
 */
internal class KeyStage(context: Context) : FrameLayout(context) {
    /** Landscape: the candidates sit in the blank between the key groups. */
    private fun centerSlot(width: Int, keyboard: View?): Pair<Int, Int>? {
        val blank = (keyboard as? KeyboardView)?.splitBlank(width) ?: return null
        return centerSlotOf(blank.first, blank.second, dp(CENTER_INSET_DP))
    }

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
            if (child is CenterCandidateView) {
                val slot = centerSlot(width, keyboard)
                val slotWidth = if (slot == null) 0 else slot.second - slot.first
                child.measure(MeasureSpec.makeMeasureSpec(slotWidth, MeasureSpec.EXACTLY), exact)
                continue
            }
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
            if (child is CenterCandidateView) {
                val slot = centerSlot(width, surfaceKeyboard())
                if (slot != null) child.layout(slot.first, 0, slot.second, height) else child.layout(0, 0, 0, 0)
                continue
            }
            child.layout(0, 0, width, height)
        }
    }

    private fun surfaceKeyboard(): View? {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child is KeyboardView) return child
        }
        return null
    }

    private companion object {
        const val CENTER_INSET_DP = 8
    }
}

/** The span between the key groups, pulled in by [inset] on each side. Null when nothing is left. */
internal fun centerSlotOf(blankLeft: Float, blankRight: Float, inset: Int): Pair<Int, Int>? {
    val left = blankLeft.toInt() + inset
    val right = blankRight.toInt() - inset
    return if (right > left) left to right else null
}
