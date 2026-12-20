package com.fskeyboard.ime.keyboard

/** What lifting the finger sends, before the hold timer's own deliveries are taken off. */
internal object ReleaseAction {
    /**
     * [direction] is the swipe the finger made, null while it stayed inside the slop.
     * Backspace and letters still type themselves when the finger slid toward a direction nothing is set on,
     * or lifted off the key before the slop. Any other key types nothing in those cases.
     */
    fun resolve(spec: KeySpec, direction: SwipeDirection?, stillOnKey: Boolean): KeyAction? {
        val plain = spec.action == KeyAction.Backspace || spec.action is KeyAction.Character
        if (direction != null) return spec.swipeAction(direction) ?: if (plain) spec.action else null
        if (!stillOnKey && !plain) return null
        return spec.action
    }
}
