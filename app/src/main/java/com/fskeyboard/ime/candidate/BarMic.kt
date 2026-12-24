package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.KeyboardMode

/** When the fixed microphone on the candidate bar shows, and which presses count. */
internal object BarMic {
    /** A press this soon after the microphone appeared is ignored. */
    const val GUARD_MS = 300L

    /**
     * Predictions, the clipboard, codes and autofill do not hide it; they give way to the left.
     * Unconfirmed text, a password field, the digit pad and a status message do.
     */
    fun showing(mode: KeyboardMode, composing: Boolean, password: Boolean, message: String): Boolean {
        return !composing && !password && mode != KeyboardMode.NUMBER && message.isEmpty()
    }

    /** [shownAt] is when it went from hidden to shown. [downAt] is when the finger went down, not up. */
    fun accepts(shownAt: Long, downAt: Long): Boolean = downAt - shownAt >= GUARD_MS
}
