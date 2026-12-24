package com.fskeyboard.ime.decoder

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelRunnerTest {
    /** Jobs for the editor's thread, which is the one the test runs on. */
    private val editor = LinkedBlockingQueue<Runnable>()

    /** Answers with the number of the run once it is let go. */
    private class SlowModel : SentenceModel<String> {
        val started = LinkedBlockingQueue<Int>()
        val go = LinkedBlockingQueue<Boolean>()
        val closed = CountDownLatch(1)

        @Volatile
        var closedWhileRunning = false

        @Volatile
        private var running = false
        private var runs = -1

        override fun score(input: String): FloatArray {
            // The first run is the warm-up.
            if (++runs == 0) return FloatArray(1)
            running = true
            started += runs
            val finished = go.take()
            running = false
            check(finished) { "stopped" }
            return floatArrayOf(runs.toFloat())
        }

        override fun interrupt() {
            if (running) go += false
        }

        override fun close() {
            closedWhileRunning = running
            closed.countDown()
        }
    }

    private val runs = LinkedBlockingQueue<Long>()

    private fun runner(open: () -> SentenceModel<String>, onFailure: (Throwable) -> Unit = {}) =
        ModelRunner("test-model", open, "warm-up", { editor += it }, onFailure = onFailure, onRun = { runs += it })

    private val model = SlowModel()
    private val runner = runner({ model })
    private val arrived = ArrayList<Float>()

    @After
    fun stop() {
        runner.close()
        assertTrue("the thread must come to its end", model.closed.await(5, TimeUnit.SECONDS))
        assertEquals(false, model.closedWhileRunning)
    }

    private fun ask(deadlineNs: Long? = 0, delayMs: Long = 0): ModelRunner.Answer? =
        runner.score("input", deadlineNs, delayMs) { arrived += requireNotNull(it.scores)[0] }

    private fun started(): Int? = model.started.poll(5, TimeUnit.SECONDS)

    private fun nextJob() = requireNotNull(editor.poll(5, TimeUnit.SECONDS)) { "nothing was posted" }

    @Test
    fun withoutADeadlineItWaits() {
        model.go += true
        assertArrayEquals(floatArrayOf(1f), ask(Long.MAX_VALUE)?.scores, 0f)
        assertTrue(editor.isEmpty())
    }

    @Test
    fun theTimeOfEveryFinishedRunIsReported() {
        model.go += true
        ask(Long.MAX_VALUE)
        assertEquals("the warm-up is not a run", 1, runs.size)
        assertTrue(runs.single() > 0)
    }

    @Test
    fun withoutAnyDeadlineItIsNotWaitedFor() {
        while (!runner.isOpen) Thread.sleep(1)
        assertNull(ask(deadlineNs = null))
        model.go += true
        nextJob().run()
        assertEquals(listOf(1f), arrived)
    }

    @Test
    fun afterTheDeadlineTheAnswerComesLater() {
        assertNull(ask())
        assertEquals(1, started())
        model.go += true
        val job = nextJob()
        assertEquals("only on the editor's thread", emptyList<Float>(), arrived)
        job.run()
        assertEquals(listOf(1f), arrived)
    }

    @Test
    fun anAnswerAlreadyPostedIsDroppedWhenSomethingNewerIsAsked() {
        ask()
        model.go += true
        val old = nextJob()
        ask()
        old.run()
        assertEquals(emptyList<Float>(), arrived)
        model.go += true
        nextJob().run()
        assertEquals(1, arrived.size)
    }

    @Test
    fun cancelStopsTheRunningModelAndDropsItsAnswer() {
        ask()
        started()
        runner.cancel()
        // The stopped run is over, so the next one starts without anybody letting it go.
        ask()
        assertEquals(2, started())
        model.go += true
        nextJob().run()
        assertEquals(listOf(2f), arrived)
        assertTrue(editor.isEmpty())
    }

    @Test
    fun aDelayedRunIsNotStartedWhenTypingGoesOn() {
        assertNull(ask(delayMs = 60_000))
        assertNull(ask(delayMs = 1))
        assertEquals("the first one never ran", 1, started())
        model.go += true
        nextJob().run()
        assertEquals(listOf(1f), arrived)
    }

    @Test
    fun afterCloseNothingIsAnswered() {
        ask()
        started()
        runner.close()
        assertNull(requireNotNull(ask(Long.MAX_VALUE)).scores)
        assertTrue(model.closed.await(5, TimeUnit.SECONDS))
        assertTrue(editor.isEmpty())
    }

    @Test
    fun aModelStillOpeningDoesNotHoldUpTheKeys() {
        val opened = CountDownLatch(1)
        val late = SlowModel()
        val opening = runner({ opened.await(); late })
        val start = System.nanoTime()
        assertNull(opening.score("input", start + TimeUnit.SECONDS.toNanos(60)) { arrived += requireNotNull(it.scores)[0] })
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(30))
        late.go += true
        opened.countDown()
        nextJob().run()
        assertEquals(listOf(1f), arrived)
        opening.close()
    }

    @Test
    fun aModelThatFailsItsFirstRunIsClosed() {
        val closed = CountDownLatch(1)
        val failing = object : SentenceModel<String> {
            override fun score(input: String): FloatArray = error("broken")
            override fun interrupt() = Unit
            override fun close() = closed.countDown()
        }
        val broken = runner({ failing })
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        broken.close()
    }

    @Test
    fun aModelThatDoesNotOpenIsReportedAndAnswersNothing() {
        val failures = LinkedBlockingQueue<Throwable>()
        val broken = runner({ throw OutOfMemoryError() }, { failures += it })
        assertNull(requireNotNull(broken.score("input", Long.MAX_VALUE) { error("answered at once") }).scores)
        assertTrue(failures.poll(5, TimeUnit.SECONDS) is OutOfMemoryError)
        broken.close()
    }
}
