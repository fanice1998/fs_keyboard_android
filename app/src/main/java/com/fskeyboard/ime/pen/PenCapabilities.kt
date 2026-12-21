package com.fskeyboard.ime.pen

import android.os.Build

/**
 * What the pen in use can do. Nothing is assumed: [hasPen] turns true on the first stylus event
 * and each ability turns true the first time it is seen. UI for an ability that is still false
 * stays hidden. Fingers never count as a pen.
 */
internal class PenCapabilities(val sdkInt: Int = Build.VERSION.SDK_INT) {
    var hasPen = false
        private set
    var hasPressure = false
        private set
    var hasTilt = false
        private set
    var hasHover = false
        private set
    var hasSideButton = false
        private set
    var hasEraser = false
        private set

    fun observe(event: PenEvent) {
        if (event.tool == PenTool.FINGER) return
        hasPen = true
        if (event.isHover) hasHover = true
        if (event.tool == PenTool.ERASER) hasEraser = true
        if (event.sideButton) hasSideButton = true
        // A pressure of exactly 0 or 1 on every sample is a pen without a pressure sensor.
        if (!event.isHover && event.pressure > 0f && event.pressure < 1f) hasPressure = true
        if (event.tilt > 0f) hasTilt = true
    }
}
