package com.fskeyboard.ime.handwriting

import com.fskeyboard.ime.ink.InkStroke
import com.fskeyboard.ime.pen.PenAction
import com.fskeyboard.ime.pen.PenEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InkFlowTest {

    private class FakeScheduler : InkScheduler {
        var now = 0L
        private val tasks = ArrayList<Pair<Long, Runnable>>()
        override fun postDelayed(task: Runnable, delayMillis: Long) {
            tasks.add(now + delayMillis to task)
        }
        override fun cancel(task: Runnable) {
            tasks.removeAll { it.second === task }
        }
        fun advance(millis: Long) {
            val end = now + millis
            while (true) {
                val next = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
                tasks.remove(next)
                now = next.first
                next.second.run()
            }
            now = end
        }
    }

    private val scheduler = FakeScheduler()
    private val collector = StrokeCollector()
    private val commits = ArrayList<Pair<String?, Int>>()
    private val previews = ArrayList<String?>()
    private var pendingResult: ((String?) -> Unit)? = null
    private var holdResult = false
    private var counter = 0
    private val liveSeen = ArrayList<Int>()

    private var gestureShape = false

    private val flow = InkFlow(
        scheduler,
        collector,
        recognize = { strokes, done ->
            val text = "字${strokes.size}"
            if (holdResult) pendingResult = { done(text) } else done(text)
        },
        looksLikeGesture = { gestureShape },
        listener = object : InkFlow.Listener {
            override fun onInkChanged() {
                liveSeen.add(collector.currentPoints.size)
            }
            override fun onCommit(text: String?, sent: List<InkStroke>) {
                commits.add(text to sent.size)
            }
            override fun onPreview(text: String?) {
                previews.add(text)
            }
        },
    )

    private fun pen(action: PenAction) {
        collector.accept(PenEvent(action, counter.toFloat(), 0f, counter++.toLong()))
        flow.onPenEvent()
    }

    @Test
    fun liveStrokeIsAvailableToTheViewBeforePenUp() {
        pen(PenAction.DOWN)
        assertEquals(1, liveSeen.last())
        pen(PenAction.MOVE)
        pen(PenAction.MOVE)
        assertEquals(3, liveSeen.last())
        assertTrue(collector.isDrawing)
        pen(PenAction.UP)
        assertEquals(0, liveSeen.last())
    }

    private fun stroke() {
        pen(PenAction.DOWN)
        pen(PenAction.MOVE)
        pen(PenAction.UP)
    }

    @Test
    fun hoverDoesNotDelayCommit() {
        flow.start()
        stroke()
        scheduler.advance(500)
        repeat(10) { pen(PenAction.HOVER_MOVE); scheduler.advance(50) }
        // 500 + 10 * 50 = 1000 ms after the pen lifted; commit is due at 800 ms.
        assertEquals(listOf<Pair<String?, Int>>("字1" to 1), commits)
    }

    @Test
    fun commitWaitsForIdleTime() {
        flow.start()
        stroke()
        scheduler.advance(InkFlow.IDLE_MILLIS - 1)
        assertTrue(commits.isEmpty())
        scheduler.advance(1)
        assertEquals(1, commits.size)
    }

    @Test
    fun penDownCancelsTimer() {
        flow.start()
        stroke()
        scheduler.advance(700)
        pen(PenAction.DOWN)
        scheduler.advance(5000)
        assertTrue(commits.isEmpty())
        pen(PenAction.UP)
        scheduler.advance(InkFlow.IDLE_MILLIS)
        assertEquals(listOf<Pair<String?, Int>>("字2" to 2), commits)
    }

    @Test
    fun strokesWrittenWhileRecognizingStay() {
        flow.start()
        holdResult = true
        stroke()
        scheduler.advance(InkFlow.IDLE_MILLIS)
        stroke() // written while the first commit is being recognized
        holdResult = false
        pendingResult?.invoke(null)
        // The result of the first request still applies to the first stroke only.
        assertEquals(listOf<Pair<String?, Int>>("字1" to 1), commits)
        assertEquals(1, collector.strokes.size)
        scheduler.advance(InkFlow.IDLE_MILLIS)
        assertEquals(2, commits.size)
        assertTrue(collector.strokes.isEmpty())
    }

    @Test
    fun previewUpdatesAfterEachStroke() {
        flow.start()
        stroke()
        scheduler.advance(InkFlow.PREVIEW_MILLIS)
        stroke()
        scheduler.advance(InkFlow.PREVIEW_MILLIS)
        assertEquals(listOf<String?>("字1", "字2"), previews)
    }

    @Test
    fun previewIsClearedAfterCommit() {
        flow.start()
        stroke()
        scheduler.advance(InkFlow.IDLE_MILLIS)
        assertNull(previews.last())
    }

    @Test
    fun whenSettledRunsRightAwayWithoutInk() {
        flow.start()
        var ran = false
        flow.whenSettled(1000) { ran = true }
        assertTrue(ran)
    }

    @Test
    fun whenSettledWaitsForLateRecognitionThenRuns() {
        flow.start()
        stroke()
        holdResult = true
        flow.flush() // tap on the keyboard: DOWN flushes
        val order = ArrayList<String>()
        flow.whenSettled(1000) { order.add("finish:${commits.size}") } // UP
        scheduler.advance(300) // recognition is slower than the tap
        assertTrue(order.isEmpty())
        pendingResult?.invoke(null)
        assertEquals(listOf<Pair<String?, Int>>("字1" to 1), commits)
        assertEquals(listOf("finish:1"), order)
    }

    @Test
    fun whenSettledGivesUpAfterTimeout() {
        flow.start()
        stroke()
        holdResult = true
        flow.flush()
        var ran = false
        flow.whenSettled(1000) { ran = true }
        scheduler.advance(999)
        assertTrue(!ran)
        scheduler.advance(1)
        assertTrue(ran)
    }

    @Test
    fun gestureShapedStrokeGetsNoPreview() {
        flow.start()
        gestureShape = true
        stroke()
        scheduler.advance(InkFlow.PREVIEW_MILLIS)
        assertEquals(listOf<String?>(null), previews) // hidden, nothing recognized
    }

    @Test
    fun stopDropsPendingCommit() {
        flow.start()
        stroke()
        flow.stop()
        scheduler.advance(5000)
        assertTrue(commits.isEmpty())
    }
}
