package com.fskeyboard.ime.handwriting

import android.view.MotionEvent

/**
 * Decides whether a pen gesture during system handwriting is writing or a tap on the keyboard.
 * Only where the gesture starts (ACTION_DOWN) counts: a stroke that starts in the editor and
 * moves over the keyboard is still writing. Free of views, so it can be unit tested.
 */
internal class PenRouter {
    enum class Target { INK, KEYBOARD }

    /**
     * [target] says who gets this event; [flushInk] means send the pending ink first;
     * [finish] means the gesture ended on the keyboard and handwriting should be finished.
     */
    data class Decision(val target: Target, val flushInk: Boolean = false, val finish: Boolean = false)

    private var toKeyboard = false

    /** [x], [y] are screen coordinates; [keyboard] is the keyboard window's screen box, if known. */
    fun onEvent(action: Int, x: Float, y: Float, keyboard: Box?, hasPendingInk: Boolean): Decision {
        if (action == MotionEvent.ACTION_DOWN) {
            toKeyboard = keyboard != null && x >= keyboard.left && x < keyboard.right &&
                y >= keyboard.top && y < keyboard.bottom
            if (toKeyboard) return Decision(Target.KEYBOARD, flushInk = hasPendingInk)
        }
        if (!toKeyboard) return Decision(Target.INK)
        val end = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL
        if (end) toKeyboard = false
        return Decision(Target.KEYBOARD, finish = end)
    }
}
