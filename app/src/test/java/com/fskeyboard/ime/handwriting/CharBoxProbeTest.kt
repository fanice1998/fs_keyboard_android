package com.fskeyboard.ime.handwriting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CharBoxProbeTest {

    private class FakeScheduler : InkScheduler {
        val tasks = ArrayList<Runnable>()
        override fun postDelayed(task: Runnable, delayMillis: Long) { tasks.add(task) }
        override fun cancel(task: Runnable) { tasks.remove(task) }
        fun fire() { tasks.toList().forEach { tasks.remove(it); it.run() } }
    }

    private class FakeOps(val log: MutableList<String>) : ComposingOps {
        override fun setComposingRegion(start: Int, end: Int) { log.add("region $start..$end") }
        override fun requestCursorUpdate() { log.add("update") }
        override fun finishComposingText() { log.add("finish") }
    }

    private class FakeHost(val answer: Map<Int, Box>, val log: MutableList<String>) : SystemHandwritingHost {
        override fun commit(text: String) = Unit
        override fun textBefore(): String = ""
        override fun monitorCursor(on: Boolean) = Unit
        override fun textAround(count: Int): Pair<String, String> = "ab\ncde" to "fg\nh"
        override fun probeCharBoxes(start: Int, end: Int, result: (Map<Int, Box>) -> Unit) {
            log.add("probe $start..$end")
            result(answer)
        }
    }

    private val box = Box(0f, 0f, 10f, 10f)
    private val est = listOf(EstimatedChar(5, 6, box))

    @Test
    fun rangeStopsAtLineBreaks() {
        assertEquals(7 to 12, CharBoxProbe.range("ab\ncde", "fg\nh", 10))
        assertNull(CharBoxProbe.range("", "", 3))
        assertNull(CharBoxProbe.range("a", "b", -1))
    }

    @Test
    fun rangeIsCappedAt32EachSide() {
        assertEquals(68 to 132, CharBoxProbe.range("x".repeat(50), "y".repeat(50), 100))
    }

    @Test
    fun probesFirstAndSkipsEstimateWhenBoxesCome() {
        val log = ArrayList<String>()
        var estimated = 0
        var outcome: ProbeOutcome? = null
        CharBoxProbe.resolve(FakeHost(mapOf(8 to box, 7 to box), log), 10, { true }, { estimated++; est }) { outcome = it }
        assertEquals(listOf("probe 7..12"), log)
        assertEquals(0, estimated)
        assertEquals(CharBoxProbe.SOURCE_PROBE, outcome!!.source)
        assertEquals(listOf(7, 8), outcome!!.chars.map { it.start })
    }

    @Test
    fun estimatesOnlyWhenProbeIsEmpty() {
        val log = ArrayList<String>()
        var estimated = 0
        var outcome: ProbeOutcome? = null
        CharBoxProbe.resolve(FakeHost(emptyMap(), log), 10, { true }, { estimated++; est }) { outcome = it }
        assertEquals(listOf("probe 7..12"), log)
        assertEquals(1, estimated)
        assertEquals(CharBoxProbe.SOURCE_ESTIMATE, outcome!!.source)
    }

    @Test
    fun staleProbeDoesNothing() {
        var called = false
        CharBoxProbe.resolve(FakeHost(mapOf(8 to box), ArrayList()), 10, { false }, { est }) { called = true }
        assertTrue(!called)
    }

    @Test
    fun finishesComposingBeforeResultWhenBoxesArrive() {
        val log = ArrayList<String>()
        val probe = ComposingProbe(FakeOps(log), FakeScheduler())
        probe.probe(3, 5) { log.add("result ${it.size}") }
        probe.onComposing(9, 2, mapOf(9 to box)) // some other range: ignored
        probe.onComposing(3, 2, mapOf(3 to box, 4 to box))
        assertEquals(listOf("region 3..5", "update", "finish", "result 2"), log)
    }

    @Test
    fun finishesComposingOnTimeoutWithEmptyResult() {
        val log = ArrayList<String>()
        val scheduler = FakeScheduler()
        val probe = ComposingProbe(FakeOps(log), scheduler)
        probe.probe(3, 5) { log.add("result ${it.size}") }
        scheduler.fire()
        probe.onComposing(3, 2, mapOf(3 to box)) // too late: nothing more happens
        assertEquals(listOf("region 3..5", "update", "finish", "result 0"), log)
    }
}
