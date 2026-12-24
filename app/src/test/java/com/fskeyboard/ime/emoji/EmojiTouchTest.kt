package com.fskeyboard.ime.emoji

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What a finger on an emoji does to the text and to the history, wired the way the keyboard wires it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class EmojiTouchTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val history = EmojiHistory(activity)
    private val typed = ArrayList<String>()

    private fun open(vararg used: String): EmojiKeyboardView {
        // Recorded last is shown first.
        for (emoji in used.reversed()) history.record(emoji)
        val view = EmojiKeyboardView(activity)
        view.visibility = View.GONE
        view.setHistory(history.all())
        view.onPick = { emoji ->
            typed += emoji
            history.record(emoji)
            view.setHistory(history.all())
        }
        view.onLongPressRemove = { emoji ->
            history.remove(emoji)
            view.setHistory(history.all())
        }
        activity.setContentView(view)
        view.visibility = View.VISIBLE
        lay(view)
        return view
    }

    private fun lay(view: View) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private var downAt = 0L

    private fun touch(view: View, action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downAt = now
        val event = MotionEvent.obtain(downAt, now, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun press(view: EmojiKeyboardView, column: Int, holdMs: Long, dx: Float = 0f, dy: Float = 0f) {
        lay(view)
        val x = (column + 0.5f) * WIDTH / 8f
        touch(view, MotionEvent.ACTION_DOWN, x, ROW_ONE)
        pass(holdMs / 2)
        if (dx != 0f || dy != 0f) for (step in 1..4) touch(view, MotionEvent.ACTION_MOVE, x + dx * step / 4, ROW_ONE + dy * step / 4)
        pass(holdMs - holdMs / 2)
        touch(view, MotionEvent.ACTION_UP, x + dx, ROW_ONE + dy)
        pass(2000)
    }

    @Test
    fun aTapStaysInTheHistory() {
        val view = open()
        lay(view)
        touch(view, MotionEvent.ACTION_DOWN, 45f, ROW_ONE)
        pass(60)
        touch(view, MotionEvent.ACTION_UP, 45f, ROW_ONE)
        pass(2000)
        assertEquals(1, typed.size)
        assertEquals(typed, history.all())
    }

    @Test
    fun aTapThatMovesALittleStillTypes() {
        val view = open("🍎", "🍊")
        val slop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        press(view, column = 1, holdMs = 100, dx = slop * 0.9f, dy = -slop * 0.9f)
        press(view, column = 0, holdMs = 100, dx = slop * 1.5f)
        assertEquals(2, typed.size)
    }

    @Test
    fun theHistoryPageStaysStillWhileItIsUsed() {
        val view = open("🍎", "🍊", "🍇")
        repeat(3) { press(view, column = 2, holdMs = 60) }
        assertEquals(listOf("🍇", "🍇", "🍇"), typed)
        assertEquals(listOf("🍇", "🍎", "🍊"), history.all())
        // Opened again, the last one used is first.
        view.visibility = View.GONE
        view.visibility = View.VISIBLE
        press(view, column = 0, holdMs = 60)
        assertEquals("🍇", typed.last())
    }

    @Test
    fun holdingOnTheHistoryPageRemovesAndTypesNothing() {
        val view = open("🍎", "🍊", "🍇")
        press(view, column = 1, holdMs = 1000)
        assertEquals(emptyList<String>(), typed)
        assertEquals(listOf("🍎", "🍇"), history.all())
        press(view, column = 1, holdMs = 60)
        assertEquals(listOf("🍇"), typed)
    }

    @Test
    fun aLongTapOnAnotherPageStillTypes() {
        val view = open()
        press(view, column = 0, holdMs = 1000)
        assertEquals(1, typed.size)
        assertEquals(typed, history.all())
    }

    @Test
    fun scrollingNeitherTypesNorRemoves() {
        val many = (0 until 90).map { String(Character.toChars(0x1F400 + it)) }
        val view = open(*many.toTypedArray())
        for (rest in listOf(0L, 1500L)) {
            lay(view)
            touch(view, MotionEvent.ACTION_DOWN, 300f, ROW_ONE)
            pass(50)
            for (step in 1..6) touch(view, MotionEvent.ACTION_MOVE, 300f, ROW_ONE - 15f * step)
            pass(rest)
            touch(view, MotionEvent.ACTION_UP, 300f, ROW_ONE - 90f)
            pass(2000)
        }
        assertEquals(emptyList<String>(), typed)
        assertEquals(many, history.all())
    }

    private companion object {
        const val WIDTH = 720
        const val ROW_ONE = 45f
    }
}
