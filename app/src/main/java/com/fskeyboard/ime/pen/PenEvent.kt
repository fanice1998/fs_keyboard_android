package com.fskeyboard.ime.pen

/** What kind of tool produced a [PenEvent]. */
internal enum class PenTool { STYLUS, ERASER, FINGER }

/** The phase of a [PenEvent]. HOVER_* happen with the tool in the air above the screen. */
internal enum class PenAction { DOWN, MOVE, UP, CANCEL, HOVER_ENTER, HOVER_MOVE, HOVER_EXIT }

/**
 * One pen sample, the same shape for every source.
 * [pressure] is 0..1 and [tilt] is radians from the screen normal; both are 0 when the
 * hardware reports nothing. [orientation] is radians. [timeMillis] is the event uptime.
 */
internal data class PenEvent(
    val action: PenAction,
    val x: Float,
    val y: Float,
    val timeMillis: Long,
    val pressure: Float = 0f,
    val tilt: Float = 0f,
    val orientation: Float = 0f,
    val tool: PenTool = PenTool.STYLUS,
    /** The barrel button (BUTTON_STYLUS_PRIMARY) is held. */
    val sideButton: Boolean = false,
) {
    val isEraser: Boolean get() = tool == PenTool.ERASER
    val isHover: Boolean
        get() = action == PenAction.HOVER_ENTER || action == PenAction.HOVER_MOVE || action == PenAction.HOVER_EXIT
}
