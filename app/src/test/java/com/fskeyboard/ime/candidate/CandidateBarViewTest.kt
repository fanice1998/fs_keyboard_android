package com.fskeyboard.ime.candidate

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import org.robolectric.RuntimeEnvironment
import com.fskeyboard.ime.ui.CandidateChrome
import com.fskeyboard.ime.ui.IdleTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CandidateBarViewTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val chrome = CandidateChrome(
        bar = 0xFFFFFFFF.toInt(),
        selected = 0xFF3366FF.toInt(),
        unselected = 0xFFEEEEEE.toInt(),
        text = 0xFF000000.toInt(),
        prediction = 0xFF888888.toInt(),
        pressed = 0xFFCCCCCC.toInt(),
        hint = 0xFF666666.toInt(),
    )
    private val words = (0 until 40).map { Candidate(text = "字詞測試$it", engineIndex = it) }

    private fun bar(picked: MutableList<Candidate> = mutableListOf()): CandidateBarView {
        val bar = CandidateBarView(context)
        bar.onCandidate = { picked += it }
        bar.render(CandidateUiState(candidates = words), chrome)
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
        )
        bar.layout(0, 0, 400, 120)
        return bar
    }

    private fun scrollOf(bar: CandidateBarView): HorizontalScrollView {
        for (i in 0 until bar.childCount) {
            val child = bar.getChildAt(i)
            if (child is HorizontalScrollView) return child
        }
        error("no scroll view")
    }

    private fun send(bar: View, action: Int, x: Float, time: Long) {
        val event = MotionEvent.obtain(0L, time, action, x, 60f, 0)
        bar.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun drag(bar: View, from: Float, to: Float) {
        val t = SystemClock.uptimeMillis()
        send(bar, MotionEvent.ACTION_DOWN, from, t)
        val steps = 10
        for (i in 1..steps) {
            send(bar, MotionEvent.ACTION_MOVE, from + (to - from) * i / steps, t + i * 10L)
        }
        send(bar, MotionEvent.ACTION_UP, to, t + 200L)
    }

    private fun tap(bar: View, x: Float) {
        val t = SystemClock.uptimeMillis()
        send(bar, MotionEvent.ACTION_DOWN, x, t)
        send(bar, MotionEvent.ACTION_UP, x, t + 20L)
    }

    @Test
    fun collapsedBarScrollsSideways() {
        val bar = bar()
        val scroll = scrollOf(bar)
        assertEquals(0, scroll.scrollX)
        drag(bar, 300f, 50f)
        assertTrue(scroll.scrollX > 0)
    }

    @Test
    fun expandingResetsAndLocksTheRow() {
        val bar = bar()
        val scroll = scrollOf(bar)
        scroll.scrollTo(500, 0)
        assertTrue(scroll.scrollX > 0)
        bar.expanded = true
        assertEquals(0, scroll.scrollX)
        drag(bar, 300f, 50f)
        assertEquals(0, scroll.scrollX)
    }

    @Test
    fun lockedRowIgnoresAccessibilityScroll() {
        val bar = bar()
        val scroll = scrollOf(bar)
        bar.expanded = true
        scroll.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)
        assertEquals(0, scroll.scrollX)
    }

    @Test
    fun lockedRowStillTakesTaps() {
        val picked = mutableListOf<Candidate>()
        val bar = bar(picked)
        bar.expanded = true
        tap(bar, 30f)
        assertEquals(listOf(words[0]), picked)
    }

    @Test
    fun collapsingScrollsAgain() {
        val bar = bar()
        val scroll = scrollOf(bar)
        bar.expanded = true
        bar.expanded = false
        assertEquals(0, scroll.scrollX)
        drag(bar, 300f, 50f)
        assertTrue(scroll.scrollX > 0)
    }

    private fun measured(mic: Boolean, candidates: List<Candidate>, idle: List<IdleTool> = emptyList()): Int {
        val bar = CandidateBarView(context)
        bar.render(CandidateUiState(candidates = candidates), chrome, idle = idle, mic = mic)
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST),
        )
        return bar.measuredHeight
    }

    @Test
    fun microphoneDoesNotChangeBarHeight() {
        assertEquals(measured(false, emptyList()), measured(true, emptyList()))
        assertEquals(measured(false, words.take(3)), measured(true, words.take(3)))
        val voiceOnly = listOf(IdleTool.VOICE)
        assertEquals(measured(false, words.take(3), voiceOnly), measured(true, emptyList(), voiceOnly))
    }

    private fun micBar(shown: Boolean, onMic: () -> Unit): CandidateBarView {
        val bar = CandidateBarView(context)
        bar.clock = { 1000L }
        bar.onMic = onMic
        bar.render(CandidateUiState(), chrome, mic = shown)
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
        )
        bar.layout(0, 0, 400, 120)
        return bar
    }

    private fun press(bar: View, downAt: Long, upAt: Long) {
        val down = MotionEvent.obtain(downAt, downAt, MotionEvent.ACTION_DOWN, 372f, 60f, 0)
        bar.dispatchTouchEvent(down)
        down.recycle()
        val up = MotionEvent.obtain(downAt, upAt, MotionEvent.ACTION_UP, 372f, 60f, 0)
        bar.dispatchTouchEvent(up)
        up.recycle()
    }

    @Test
    fun microphoneTapCallsOnMicOnce() {
        var calls = 0
        val bar = micBar(true) { calls++ }
        press(bar, downAt = 1400L, upAt = 1420L)
        assertEquals(1, calls)
    }

    @Test
    fun microphonePressedTooSoonIsIgnored() {
        var calls = 0
        val bar = micBar(true) { calls++ }
        // Down at 1100 is inside the guard, even though the finger lifts after it.
        press(bar, downAt = 1100L, upAt = 1500L)
        assertEquals(0, calls)
    }

    @Test
    fun microphoneIsGoneWhileTyping() {
        var calls = 0
        val bar = micBar(false) { calls++ }
        press(bar, downAt = 1400L, upAt = 1420L)
        assertEquals(0, calls)
    }

    @Test
    fun screenReaderClickIsNotGuarded() {
        var calls = 0
        val bar = micBar(true) { calls++ }
        val mic = (0 until bar.childCount).map { bar.getChildAt(it) }.last()
        mic.performClick()
        assertEquals(1, calls)
    }
}
