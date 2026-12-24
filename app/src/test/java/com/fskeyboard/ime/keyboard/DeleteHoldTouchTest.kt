package com.fskeyboard.ime.keyboard

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The delete key tells the controller when a press starts, repeats and ends. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class DeleteHoldTouchTest {
    private val events = ArrayList<String>()
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val view = KeyboardView(activity).apply {
        vibrationEnabled = false
        keyPreviewEnabled = false
        onDeletePress = { events += "press" }
        onDeleteHold = { events += "hold" }
        onDeleteRelease = { events += "release" }
        onKey = { events += if (it == KeyAction.Backspace) "delete" else "key" }
    }

    init {
        activity.setContentView(view)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun touch(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(now, now, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** A point on the delete key, found by pressing until one deletes. */
    private val delete: Pair<Float, Float> = run {
        var found: Pair<Float, Float>? = null
        var y = 10f
        while (found == null && y < view.height) {
            var x = view.width - 10f
            while (found == null && x > 0f) {
                events.clear()
                touch(MotionEvent.ACTION_DOWN, x, y)
                if ("press" in events) found = x to y
                touch(MotionEvent.ACTION_CANCEL, x, y)
                x -= 20f
            }
            y += 20f
        }
        events.clear()
        checkNotNull(found) { "no delete key" }
    }

    @Test
    fun aTapIsAPressADeleteAndARelease() {
        touch(MotionEvent.ACTION_DOWN, delete.first, delete.second)
        pass(100)
        touch(MotionEvent.ACTION_UP, delete.first, delete.second)
        pass(1000)
        assertEquals(listOf("press", "delete", "release"), events)
    }

    @Test
    fun everyRepeatIsAnnouncedBeforeItDeletesAndTheReleaseComesOnce() {
        touch(MotionEvent.ACTION_DOWN, delete.first, delete.second)
        pass(KeyRepeat.DELAY_MS + 2 * KeyRepeat.DELETE_MS)
        touch(MotionEvent.ACTION_UP, delete.first, delete.second)
        pass(1000)
        assertEquals(
            listOf("press", "delete", "hold", "delete", "hold", "delete", "hold", "delete", "release"),
            events,
        )
    }

    @Test
    fun aCancelledTouchReleasesToo() {
        touch(MotionEvent.ACTION_DOWN, delete.first, delete.second)
        pass(KeyRepeat.DELAY_MS)
        touch(MotionEvent.ACTION_CANCEL, delete.first, delete.second)
        pass(1000)
        assertEquals(listOf("press", "delete", "hold", "delete", "release"), events)
    }

    @Test
    fun aKeyboardTakenOffTheScreenReleases() {
        touch(MotionEvent.ACTION_DOWN, delete.first, delete.second)
        pass(KeyRepeat.DELAY_MS)
        activity.setContentView(View(activity))
        pass(1000)
        assertEquals("release", events.last())
        assertEquals(1, events.count { it == "release" })
    }
}
