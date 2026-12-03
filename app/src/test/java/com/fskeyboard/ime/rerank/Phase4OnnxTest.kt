package com.fskeyboard.ime.rerank

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.CandidatePresenter
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.rerank.onnx.OnnxSessionSpec
import com.fskeyboard.ime.rerank.onnx.RerankModelFiles
import com.fskeyboard.ime.rerank.onnx.RerankSession
import com.fskeyboard.ime.rerank.onnx.RerankSessionFactory
import com.fskeyboard.ime.rerank.onnx.OnnxRerankModel
import com.fskeyboard.ime.rerank.onnx.installModelFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Phase 4. No `model.onnx` is committed. Hot update uses a fake session.
 * The production spec is INT8 weights and one intra-op / inter-op thread.
 */
class Phase4OnnxTest {
    @Test
    fun sessionSpecIsInt8AndOneThread() {
        val spec = OnnxSessionSpec.RERANK
        assertEquals(1, spec.intraOpThreads)
        assertEquals(1, spec.interOpThreads)
        assertTrue(spec.int8Weights)
        assertFalse(spec.nnapi)
    }

    @Test
    fun installReplacesTheModelFileWithoutATempLeftover() {
        val dir = File.createTempFile("rerank-dir", "").apply {
            delete()
            mkdirs()
        }
        val first = installModelFile(dir, byteArrayOf(1, 2, 3))
        assertEquals("model.onnx", first.name)
        assertTrue(first.readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        val second = installModelFile(dir, byteArrayOf(9))
        assertEquals(first.absolutePath, second.absolutePath)
        assertTrue(second.readBytes().contentEquals(byteArrayOf(9)))
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }

    @Test
    fun absentModelDoesNotOpenAndKeepsRuleOrder() {
        val opens = AtomicInteger()
        val model = model(files(null), factory { _, _ ->
            opens.incrementAndGet()
            error("opened")
        })
        model.load()
        model.reload()
        assertFalse(model.available)
        assertEquals(0, opens.get())

        val ranker = ranker(model)
        val items = row()
        assertFalse(ranker.willScore(items.size))
        assertEquals(items, ranker.rerank(request(items)))
        assertEquals(RerankFallback.UNAVAILABLE, ranker.lastTrace?.fallback)
        assertRuleOrder(ranker, items)
        ranker.close()
    }

    @Test
    fun replaceModelRunsOffTheCallerThenServesTheNewSession() {
        val opened = CountDownLatch(1)
        val release = CountDownLatch(1)
        val threads = java.util.Collections.synchronizedList(mutableListOf<String>())
        val specSeen = AtomicReference<OnnxSessionSpec>()
        val model = model(files(null)) { _, spec ->
            threads += Thread.currentThread().name
            specSeen.set(spec)
            opened.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            FakeSession(floatArrayOf(0f, 4f))
        }
        val ranker = ranker(model)
        val file = tempModel("first")
        val caller = Thread.currentThread().name
        try {
            val start = System.nanoTime()
            ranker.replaceModel(file)
            val returned = (System.nanoTime() - start) / 1_000_000L
            assertTrue("replaceModel blocked the caller for ${returned}ms", returned < 500)
            assertTrue(opened.await(5, TimeUnit.SECONDS))
            assertEquals(listOf("fskeyboard-rerank"), threads.toList())
            assertTrue(threads.single() != caller)
            assertEquals(OnnxSessionSpec.RERANK, specSeen.get())
            assertFalse(model.available)

            val items = row()
            assertFalse(ranker.willScore(items.size))
            assertEquals(items, ranker.rerank(request(items)))
            assertEquals(RerankFallback.UNAVAILABLE, ranker.lastTrace?.fallback)
            assertRuleOrder(ranker, items)

            release.countDown()
            assertTrue(waitUntil { model.available })
            val ranked = ranker.rerank(request(items))
            assertEquals(listOf(1, 0), ranked.map { it.engineIndex })
            assertSame(items[1], ranked[0])
            assertSame(items[0], ranked[1])
        } finally {
            release.countDown()
            ranker.close()
        }
    }

    @Test
    fun failedUpdateClosesTheOldSessionAndKeepsRuleOrder() {
        val firstClosed = CountDownLatch(1)
        val secondOpened = CountDownLatch(1)
        var failNext = false
        val model = model(files(null)) { _, spec ->
            assertEquals(1, spec.intraOpThreads)
            assertEquals(1, spec.interOpThreads)
            assertTrue(spec.int8Weights)
            assertFalse(spec.nnapi)
            if (failNext) {
                secondOpened.countDown()
                error("bad model")
            }
            FakeSession(floatArrayOf(1f, 0f), onClose = { firstClosed.countDown() })
        }
        val ranker = ranker(model)
        ranker.replaceModel(tempModel("good"))
        assertTrue(waitUntil { model.available })
        val items = row()
        assertEquals(listOf(0, 1), ranker.rerank(request(items)).map { it.engineIndex })

        failNext = true
        ranker.replaceModel(tempModel("bad"))
        assertTrue(secondOpened.await(5, TimeUnit.SECONDS))
        assertTrue(firstClosed.await(5, TimeUnit.SECONDS))
        assertTrue(waitUntil { !model.available })
        assertFalse(ranker.willScore(items.size))
        assertEquals(items, ranker.rerank(request(items)))
        assertEquals(RerankFallback.UNAVAILABLE, ranker.lastTrace?.fallback)
        assertRuleOrder(ranker, items)

        val empty = tempModel("empty")
        empty.writeBytes(ByteArray(0))
        var threw = false
        try {
            model.update(empty)
        } catch (error: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertFalse(model.available)
        ranker.close()
    }

    @Test
    fun inFlightScoreFinishesBeforeTheOldSessionCloses() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first = FakeSession(floatArrayOf(1f, 0f)) {
            entered.countDown()
            check(release.await(5, TimeUnit.SECONDS))
        }
        val published = CountDownLatch(1)
        var opens = 0
        val model = model(files(null)) { _, _ ->
            opens += 1
            if (opens == 1) {
                first
            } else {
                FakeSession(floatArrayOf(0f, 9f)).also { published.countDown() }
            }
        }
        model.update(tempModel("old"))
        val input = NeuralRerankInput(
            contextBefore = "",
            preedit = "",
            candidates = listOf(Candidate("甲", engineIndex = 0), Candidate("乙", engineIndex = 1)),
        )
        val scored = AtomicReference<FloatArray>()
        val scoring = Thread { scored.set(model.score(input)) }
        scoring.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val swapping = Thread { model.update(tempModel("new")) }
            swapping.start()
            assertTrue(published.await(5, TimeUnit.SECONDS))
            assertTrue(waitUntil { model.available })
            assertFalse(first.closed.get())
            release.countDown()
            scoring.join(5_000)
            swapping.join(5_000)
            assertArrayEquals(floatArrayOf(1f, 0f), scored.get(), 0f)
            assertTrue(first.closed.get())
            assertArrayEquals(floatArrayOf(0f, 9f), model.score(input), 0f)
        } finally {
            release.countDown()
            model.close()
        }
    }

    @Test
    fun reloadSkipsAnUnchangedStamp() {
        val opens = AtomicInteger()
        val first = tempModel("stamp-a")
        val second = tempModel("stamp-b")
        assertTrue(first.setLastModified(1_700_000_000_000))
        assertTrue(second.setLastModified(1_700_000_010_000))
        assertTrue(first.lastModified() != second.lastModified())
        var current = first
        val files = object : RerankModelFiles {
            override fun hasModel() = true
            override fun stamp() = current.lastModified()
            override fun resolve() = current
        }
        val model = model(files) { _, spec ->
            assertEquals(OnnxSessionSpec.RERANK, spec)
            opens.incrementAndGet()
            FakeSession(floatArrayOf(1f, 0f))
        }
        model.reload()
        assertEquals(1, opens.get())
        model.reload()
        assertEquals(1, opens.get())
        current = second
        model.reload()
        assertEquals(2, opens.get())
        model.reload()
        assertEquals(2, opens.get())
        model.close()
    }

    private fun assertRuleOrder(ranker: OnnxCandidateRanker, items: List<Candidate>) {
        val presented = ArrayList<List<Candidate>>()
        val presenter = CandidatePresenter(
            pipeline = CandidatePipeline(ranker),
            preference = CandidatePreference(),
            post = { error("rerank posted") },
            closed = { false },
            contextBefore = { error("editor") },
            dropUnusedHabits = { false },
            savePreference = {},
            onPresented = { presented += it },
        )
        presenter.publish(snapshot(items), KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
        val rule = RuleBasedRanker(CandidatePreference()).order(items, syllables = 2)
        assertEquals(listOf(rule.map { it.engineIndex }), presented.map { row -> row.map { it.engineIndex } })
        assertEquals(listOf(1, 0), presenter.presented.map { it.engineIndex })
        assertSame(items[1], presenter.presented[0])
        assertSame(items[0], presenter.presented[1])
    }

    private fun snapshot(items: List<Candidate>): EngineSnapshot {
        return EngineSnapshot(
            preedit = "ㄘˋㄕˋ",
            composingPreview = "ㄘˋㄕˋ",
            candidates = items,
            readingSyllables = 2,
        )
    }

    private fun row(): List<Candidate> {
        return listOf(
            Candidate("字", engineIndex = 0, span = 1),
            Candidate("詞語", engineIndex = 1, span = 2),
        )
    }

    private fun request(items: List<Candidate>): RerankRequest {
        return RerankRequest(preedit = "", preview = "", candidates = items)
    }

    private fun ranker(model: OnnxRerankModel): OnnxCandidateRanker {
        return OnnxCandidateRanker(
            model = model,
            clock = NanoClock { 0L },
            executor = newRerankExecutor(),
        )
    }

    private fun model(files: RerankModelFiles, open: RerankSessionFactory): OnnxRerankModel {
        return OnnxRerankModel(store = files, sessions = open)
    }

    private fun files(file: File?): RerankModelFiles {
        return object : RerankModelFiles {
            override fun hasModel() = file != null && file.isFile && file.length() > 0L
            override fun stamp() = if (hasModel()) file!!.lastModified() else 0L
            override fun resolve() = if (hasModel()) file else null
        }
    }

    private fun tempModel(name: String): File {
        return File.createTempFile(name, ".onnx").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    }

    private fun waitUntil(ready: () -> Boolean): Boolean {
        val deadline = System.nanoTime() + 5_000_000_000L
        while (System.nanoTime() < deadline) {
            if (ready()) return true
            Thread.yield()
        }
        return ready()
    }

    private class FakeSession(
        private val scores: FloatArray,
        private val onClose: () -> Unit = {},
        private val onScore: () -> Unit = {},
    ) : RerankSession {
        val closed = java.util.concurrent.atomic.AtomicBoolean(false)

        override fun score(
            encoder: RerankEncoder,
            input: NeuralRerankInput,
            outputName: String,
        ): FloatArray {
            check(!closed.get()) { "closed" }
            onScore()
            return scores.copyOf(input.candidates.size)
        }

        override fun close() {
            check(closed.compareAndSet(false, true)) { "closed twice" }
            onClose()
        }
    }
}
