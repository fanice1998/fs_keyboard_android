package com.fskeyboard.ime.pen

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PenSourceTest {

    private fun event(
        action: Int,
        tool: Int,
        x: Float = 10f,
        y: Float = 20f,
        pressure: Float = 0.5f,
        tilt: Float = 0f,
        buttons: Int = 0,
        time: Long = 100L,
    ): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool })
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                setAxisValue(MotionEvent.AXIS_TILT, tilt)
            },
        )
        return MotionEvent.obtain(0L, time, action, 1, props, coords, 0, buttons, 1f, 1f, 0, 0, 0, 0)
    }

    @Test
    fun stylusDownBecomesPenEvent() {
        val out = StandardStylusSource().normalize(
            event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_STYLUS, tilt = 0.4f),
        )
        assertEquals(1, out.size)
        val e = out[0]
        assertEquals(PenAction.DOWN, e.action)
        assertEquals(PenTool.STYLUS, e.tool)
        assertEquals(10f, e.x, 0f)
        assertEquals(20f, e.y, 0f)
        assertEquals(0.5f, e.pressure, 0.001f)
        assertEquals(0.4f, e.tilt, 0.001f)
        assertEquals(100L, e.timeMillis)
    }

    @Test
    fun eraserEndIsReportedAsEraser() {
        val out = StandardStylusSource().normalize(event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_ERASER))
        assertEquals(PenTool.ERASER, out.single().tool)
        assertTrue(out.single().isEraser)
    }

    @Test
    fun hoverAndSideButtonAreRead() {
        val out = StandardStylusSource().normalize(
            event(
                MotionEvent.ACTION_HOVER_MOVE,
                MotionEvent.TOOL_TYPE_STYLUS,
                buttons = MotionEvent.BUTTON_STYLUS_PRIMARY,
            ),
        )
        val e = out.single()
        assertEquals(PenAction.HOVER_MOVE, e.action)
        assertTrue(e.isHover)
        assertTrue(e.sideButton)
    }

    @Test
    fun stylusSourceIgnoresFingers() {
        assertTrue(StandardStylusSource().normalize(event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_FINGER)).isEmpty())
    }

    @Test
    fun fingerSourceTakesFingersOnly() {
        val finger = FingerSource().normalize(event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_FINGER))
        assertEquals(PenTool.FINGER, finger.single().tool)
        assertTrue(FingerSource().normalize(event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_STYLUS)).isEmpty())
        assertTrue(FingerSource().normalize(event(MotionEvent.ACTION_HOVER_MOVE, MotionEvent.TOOL_TYPE_FINGER)).isEmpty())
    }

    @Test
    fun unrelatedActionsAreDropped() {
        assertTrue(
            StandardStylusSource().normalize(event(MotionEvent.ACTION_SCROLL, MotionEvent.TOOL_TYPE_STYLUS)).isEmpty(),
        )
    }

    @Test
    fun noPenUntilTheFirstStylusEvent() {
        val sources = PenSources()
        assertFalse(sources.detected.hasPen)
        sources.normalize(event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_FINGER))
        assertFalse(sources.detected.hasPen)
        sources.normalize(event(MotionEvent.ACTION_DOWN, MotionEvent.TOOL_TYPE_STYLUS))
        assertTrue(sources.detected.hasPen)
    }

    @Test
    fun capabilitiesAreLearnedOneByOne() {
        val caps = PenCapabilities(sdkInt = 34)
        assertEquals(34, caps.sdkInt)
        caps.observe(PenEvent(PenAction.DOWN, 0f, 0f, 0L, pressure = 0.4f))
        assertTrue(caps.hasPen)
        assertTrue(caps.hasPressure)
        assertFalse(caps.hasTilt)
        assertFalse(caps.hasHover)
        assertFalse(caps.hasSideButton)
        assertFalse(caps.hasEraser)
        caps.observe(PenEvent(PenAction.HOVER_MOVE, 0f, 0f, 0L, tilt = 0.2f, sideButton = true))
        assertTrue(caps.hasHover)
        assertTrue(caps.hasTilt)
        assertTrue(caps.hasSideButton)
        caps.observe(PenEvent(PenAction.DOWN, 0f, 0f, 0L, tool = PenTool.ERASER))
        assertTrue(caps.hasEraser)
    }

    @Test
    fun pressureThatIsAlwaysOneIsNotPressure() {
        val caps = PenCapabilities(sdkInt = 34)
        caps.observe(PenEvent(PenAction.DOWN, 0f, 0f, 0L, pressure = 1f))
        assertTrue(caps.hasPen)
        assertFalse(caps.hasPressure)
    }

    @Test
    fun fingerNeverCountsAsAPen() {
        val caps = PenCapabilities(sdkInt = 26)
        caps.observe(PenEvent(PenAction.DOWN, 0f, 0f, 0L, pressure = 0.3f, tool = PenTool.FINGER))
        assertFalse(caps.hasPen)
        assertFalse(caps.hasPressure)
    }
}
