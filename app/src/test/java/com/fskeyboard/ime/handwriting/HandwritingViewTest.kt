package com.fskeyboard.ime.handwriting

import android.app.Activity
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.KeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class HandwritingViewTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val pressed = ArrayList<KeyAction>()
    private val keys = KeyboardView(activity).apply {
        vibrationEnabled = false
        keyPreviewEnabled = false
        setMode(KeyboardMode.HANDWRITING, KeyboardMode.ZHUYIN)
        onKey = { pressed += it }
    }
    private val pad = HandwritingView(activity, keys)
    private val stage = FrameLayout(activity).apply {
        addView(keys, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        addView(pad, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    private fun lay(width: Int = 720) {
        stage.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        stage.layout(0, 0, width, stage.measuredHeight)
    }

    private fun touch(action: Int, x: Float, y: Float, tool: Int = MotionEvent.TOOL_TYPE_FINGER) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(
            now, now, action, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = tool }),
            arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.5f; size = 1f }),
            0, 0, 1f, 1f, 0, 0, 0, 0,
        )
        stage.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun stroke(tool: Int) {
        touch(MotionEvent.ACTION_DOWN, 100f, 100f, tool)
        touch(MotionEvent.ACTION_MOVE, 200f, 150f, tool)
        touch(MotionEvent.ACTION_UP, 200f, 150f, tool)
    }

    @Test
    fun theStageIsAsTallAsZhuyin() {
        lay()
        val height = stage.height
        keys.setMode(KeyboardMode.ZHUYIN)
        lay()
        assertEquals(stage.height, height)
        assertTrue(height > 0)
    }

    @Test
    fun aFingerStillWritesAfterAPen() {
        lay()
        var strokes: List<InkStroke> = emptyList()
        pad.onIdle = { list, _, _ -> strokes = list }
        stroke(MotionEvent.TOOL_TYPE_STYLUS)
        stroke(MotionEvent.TOOL_TYPE_FINGER)
        pad.flush()
        assertEquals(2, strokes.size)
        assertTrue(pressed.isEmpty())
        pad.clearInk()
        assertFalse(pad.hasInk)
    }

    @Test
    fun touchesOutsideTheWritingAreaReachTheKeys() {
        lay()
        val area = checkNotNull(keys.writingArea(stage.width, stage.height))
        assertTrue(area.left < 20f && area.right > stage.width * 0.7f && area.right < stage.width * 0.85f)
        val globe = checkNotNull(keys.globeFace())
        touch(MotionEvent.ACTION_DOWN, globe.centerX(), globe.centerY())
        touch(MotionEvent.ACTION_UP, globe.centerX(), globe.centerY())
        val mark = stage.width - 20f
        touch(MotionEvent.ACTION_DOWN, mark, 30f)
        touch(MotionEvent.ACTION_UP, mark, 30f)
        assertEquals(listOf(KeyAction.NextKeyboard, KeyAction.Character('。')), pressed)
        assertFalse(pad.hasInk)
    }

    @Test
    fun aHandOnTheKeysWhileWritingTypesNothing() {
        lay()
        keys.writing = { pad.drawing }
        touch(MotionEvent.ACTION_DOWN, 100f, 100f)
        assertTrue(pad.drawing)
        val now = SystemClock.uptimeMillis()
        val palm = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 300f, stage.height - 20f, 0)
        assertFalse(keys.dispatchTouchEvent(palm))
        palm.recycle()
        assertTrue(pressed.isEmpty())
    }
}
