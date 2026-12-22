package com.fskeyboard.ime.candidate

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.HorizontalScrollView
import androidx.test.core.app.ApplicationProvider
import com.fskeyboard.ime.ui.CandidateChrome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CandidateBarViewTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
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
}
