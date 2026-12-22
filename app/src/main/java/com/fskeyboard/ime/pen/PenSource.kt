package com.fskeyboard.ime.pen

import android.view.MotionEvent

/** Turns raw [MotionEvent]s into [PenEvent]s. Returns an empty list for events it does not own. */
internal interface PenSource {
    fun normalize(event: MotionEvent): List<PenEvent>
}

/**
 * Reserved for a vendor SDK that reports more than [MotionEvent] does.
 * Nothing implements it yet; S Pen and the other styluses all arrive as standard events.
 */
internal interface VendorSource : PenSource {
    val vendor: String
    fun isAvailable(): Boolean
}

internal fun MotionEvent.isStylusTool(index: Int = 0): Boolean {
    val tool = getToolType(index)
    return tool == MotionEvent.TOOL_TYPE_STYLUS || tool == MotionEvent.TOOL_TYPE_ERASER
}

internal fun MotionEvent.penAction(): PenAction? = when (actionMasked) {
    MotionEvent.ACTION_DOWN -> PenAction.DOWN
    MotionEvent.ACTION_MOVE -> PenAction.MOVE
    MotionEvent.ACTION_UP -> PenAction.UP
    MotionEvent.ACTION_CANCEL -> PenAction.CANCEL
    MotionEvent.ACTION_HOVER_ENTER -> PenAction.HOVER_ENTER
    MotionEvent.ACTION_HOVER_MOVE -> PenAction.HOVER_MOVE
    MotionEvent.ACTION_HOVER_EXIT -> PenAction.HOVER_EXIT
    else -> null
}

/**
 * Samsung S Pen, USI, Xiaomi, Lenovo, OnePlus and the rest: every one of them reports
 * TOOL_TYPE_STYLUS or TOOL_TYPE_ERASER. Batched history samples come out before the current one.
 */
internal class StandardStylusSource : PenSource {
    override fun normalize(event: MotionEvent): List<PenEvent> {
        if (event.pointerCount == 0 || !event.isStylusTool()) return emptyList()
        val action = event.penAction() ?: return emptyList()
        val tool = if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) PenTool.ERASER else PenTool.STYLUS
        val button = event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0
        val out = ArrayList<PenEvent>(event.historySize + 1)
        if (action == PenAction.MOVE || action == PenAction.HOVER_MOVE) {
            for (h in 0 until event.historySize) {
                out.add(
                    PenEvent(
                        action = action,
                        x = event.getHistoricalX(0, h),
                        y = event.getHistoricalY(0, h),
                        timeMillis = event.getHistoricalEventTime(h),
                        pressure = event.getHistoricalPressure(0, h),
                        tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, 0, h),
                        orientation = event.getHistoricalOrientation(0, h),
                        tool = tool,
                        sideButton = button,
                    ),
                )
            }
        }
        out.add(
            PenEvent(
                action = action,
                x = event.getX(0),
                y = event.getY(0),
                timeMillis = event.eventTime,
                pressure = event.getPressure(0),
                tilt = event.getAxisValue(MotionEvent.AXIS_TILT, 0),
                orientation = event.getOrientation(0),
                tool = tool,
                sideButton = button,
            ),
        )
        return out
    }
}

/** Writing with a finger when no pen is around. Hover does not exist for fingers. */
internal class FingerSource : PenSource {
    override fun normalize(event: MotionEvent): List<PenEvent> {
        if (event.pointerCount == 0 || event.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER) return emptyList()
        val action = event.penAction() ?: return emptyList()
        if (action == PenAction.HOVER_ENTER || action == PenAction.HOVER_MOVE || action == PenAction.HOVER_EXIT) {
            return emptyList()
        }
        return listOf(
            PenEvent(
                action = action,
                x = event.getX(0),
                y = event.getY(0),
                timeMillis = event.eventTime,
                pressure = event.getPressure(0),
                tool = PenTool.FINGER,
            ),
        )
    }
}

/** Asks the stylus source first, then the finger. */
internal class PenSources(
    private val sources: List<PenSource> = listOf(StandardStylusSource(), FingerSource()),
    private val capabilities: PenCapabilities = PenCapabilities(),
) {
    val detected: PenCapabilities get() = capabilities

    fun normalize(event: MotionEvent): List<PenEvent> {
        for (source in sources) {
            val events = source.normalize(event)
            if (events.isNotEmpty()) {
                events.forEach(capabilities::observe)
                return events
            }
        }
        return emptyList()
    }
}
