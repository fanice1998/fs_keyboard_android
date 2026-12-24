package com.fskeyboard.ime.emoji

import android.app.Activity
import android.graphics.Rect
import android.graphics.RectF
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyRepeat
import com.fskeyboard.ime.keyboard.KeyboardMode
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

    private fun key(view: EmojiKeyboardView, action: KeyAction): RectF =
        view.keys.placed.orEmpty().first { it.spec.action == action }.cell

    private fun hold(view: EmojiKeyboardView, action: KeyAction, ms: Long) {
        val cell = key(view, action)
        touch(view, MotionEvent.ACTION_DOWN, cell.centerX(), cell.centerY())
        pass(ms)
        touch(view, MotionEvent.ACTION_UP, cell.centerX(), cell.centerY())
        pass(2000)
    }

    @Test
    fun theKeysUnderTheEmojiSendWhatTheyShow() {
        val view = open()
        val sent = ArrayList<String>()
        view.onKey = { sent += it.toString() }
        view.onExit = { sent += "back" }
        view.keys.onDeletePress = { sent += "press" }
        view.keys.onDeleteRelease = { sent += "release" }
        hold(view, KeyAction.Space, 60)
        hold(view, KeyAction.Enter, 60)
        hold(view, KeyAction.SetMode(KeyboardMode.ZHUYIN), 60)
        assertEquals(listOf("Space", "Enter", "back"), sent)
        sent.clear()
        hold(view, KeyAction.Backspace, 60)
        assertEquals(listOf("press", "Backspace", "release"), sent)
        assertEquals(emptyList<String>(), typed)
    }

    @Test
    fun holdingDeleteRepeatsLikeOnTheOtherKeyboards() {
        val view = open()
        var deletes = 0
        view.onKey = { deletes += 1 }
        hold(view, KeyAction.Backspace, KeyRepeat.DELAY_MS + 5 * KeyRepeat.DELETE_MS)
        // One on the touch, one when the hold starts, and one for each interval.
        assertEquals(7, deletes)
    }

    @Test
    fun aCategoryOpensOnATapAndIsNamed() {
        val view = open("🍎", "🍊")
        val names = EmojiCatalog.withHistory(activity, emptyList()).map { activity.getString(emojiTabName(it.id)) }
        fun tabs(at: View): List<View> = when {
            at.contentDescription in names -> listOf(at)
            at is ViewGroup -> (0 until at.childCount).flatMap { tabs(at.getChildAt(it)) }
            else -> emptyList()
        }
        assertEquals(names, tabs(view).map { it.contentDescription })
        assertEquals(listOf(names[0]), tabs(view).filter { it.isSelected }.map { it.contentDescription })
        val tab = Rect().also { box ->
            val second = tabs(view)[1]
            second.getDrawingRect(box)
            view.offsetDescendantRectToMyCoords(second, box)
        }
        touch(view, MotionEvent.ACTION_DOWN, tab.exactCenterX(), tab.exactCenterY())
        touch(view, MotionEvent.ACTION_UP, tab.exactCenterX(), tab.exactCenterY())
        pass(1000)
        assertEquals(listOf(names[1]), tabs(view).filter { it.isSelected }.map { it.contentDescription })
        press(view, column = 0, holdMs = 60)
        assertEquals(listOf(EmojiCatalog.load(activity).first().items.first()), typed)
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
        /** The middle of the first row of emoji, under the 40 dp of categories. */
        const val ROW_ONE = 80f + 45f
    }
}
