package com.fskeyboard.ime.keyboard

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.MotionEvent.PointerCoords
import android.view.MotionEvent.PointerProperties
import android.view.View
import java.time.Duration
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Two thumbs in a hurry: the next key goes down before the last one is up, and a finger slides while it types. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW-w360dp-h780dp-xhdpi")
class FastTypingTouchTest {
    private val keys = ArrayList<KeyAction>()
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val view = KeyboardView(activity).apply {
        vibrationEnabled = false
        keyPreviewEnabled = false
        trackpadAllowed = { true }
        onKey = { keys += it }
    }

    init {
        activity.setContentView(view)
        view.setMode(KeyboardMode.LATIN)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    private class Finger(val id: Int, var x: Float, var y: Float)

    private fun touch(action: Int, fingers: List<Finger>, index: Int = 0) {
        val now = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(
            now, now, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), fingers.size,
            fingers.map { finger -> PointerProperties().also { it.id = finger.id } }.toTypedArray(),
            fingers.map { finger -> PointerCoords().also { it.x = finger.x; it.y = finger.y; it.pressure = 1f; it.size = 1f } }.toTypedArray(),
            0, 0, 1f, 1f, 0, 0, 0, 0,
        )
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun pass(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** The middle of every letter and of the space bar. */
    private val places: Map<KeyAction, Pair<Float, Float>> = run {
        val found = HashMap<KeyAction, ArrayList<Pair<Float, Float>>>()
        for (y in 10 until view.height step 24) for (x in 10 until view.width step 24) {
            keys.clear()
            val finger = listOf(Finger(0, x.toFloat(), y.toFloat()))
            touch(MotionEvent.ACTION_DOWN, finger)
            touch(MotionEvent.ACTION_UP, finger)
            view.clearShiftLock()
            val typed = keys.singleOrNull() ?: continue
            if (typed == KeyAction.Space || typed is KeyAction.Character && typed.value in 'a'..'z') {
                found.getOrPut(typed) { ArrayList() } += finger[0].x to finger[0].y
            }
        }
        keys.clear()
        found.mapValues { (_, all) -> all.map { it.first }.average().toFloat() to all.map { it.second }.average().toFloat() }
    }

    @Test
    fun everyKeyOfAQuickHandArrivesInOrder() {
        val random = Random(7)
        val text = List(600) { if (it % 6 == 5) KeyAction.Space else places.keys.filter { key -> key != KeyAction.Space }.random(random) }
        val down = ArrayList<Finger>()
        for ((at, key) in text.withIndex()) {
            val (x, y) = places.getValue(key)
            val finger = Finger(if (down.any { it.id == 0 }) 1 else 0, x, y)
            down += finger
            val first = down.size == 1
            touch(if (first) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, down, down.size - 1)
            pass(random.nextLong(5, 25))
            // The finger before this one goes up now, after this one came down.
            if (!first) lift(down, 0)
            if (key != KeyAction.Space) {
                finger.x += random.nextInt(-50, 50)
                touch(MotionEvent.ACTION_MOVE, down)
            }
            // Sometimes it is up before the next one, sometimes not.
            if (at == text.lastIndex || random.nextBoolean()) lift(down, 0)
            pass(random.nextLong(5, 25))
        }
        assertEquals(text, keys)
    }

    private fun lift(down: ArrayList<Finger>, index: Int) {
        touch(if (down.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP, down, index)
        down.removeAt(index)
    }

    /** In a field where a slide has nothing to move, the space bar still types its space. */
    @Test
    fun aSlideThatMovesNothingIsASpace() {
        view.onTrackpadStart = { false }
        val (x, y) = places.getValue(KeyAction.Space)
        val finger = Finger(0, x, y)
        touch(MotionEvent.ACTION_DOWN, listOf(finger))
        repeat(4) {
            pass(8)
            finger.x += 12
            touch(MotionEvent.ACTION_MOVE, listOf(finger))
        }
        touch(MotionEvent.ACTION_UP, listOf(finger))
        assertEquals(listOf<KeyAction>(KeyAction.Space), keys)
    }
}
