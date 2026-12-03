package com.fskeyboard.ime.rerank

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.CandidatePresenter
import com.fskeyboard.ime.candidate.CandidateSource
import com.fskeyboard.ime.candidate.LengthBand
import com.fskeyboard.ime.candidate.SelectionPolicy
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.engine.ZhuyinEngine
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.lexicon.Lexicon
import com.fskeyboard.ime.selection.SelectionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Phase 3. The rule ranker is what runs when `model.onnx` is absent.
 * Its default order is the phase 2 preference-then-length pass.
 * A model that outlives its budget leaves that order on screen and does not
 * hold the caller. Reordering does not rewrite [Candidate.engineIndex].
 */
class RankerPhase3Test {
    @Test
    fun defaultRuleOrderMatchesPhase2AndDoesNotReadBigrams() {
        val preference = CandidatePreference()
        preference.load(
            listOf(
                "ㄘˋㄕˋ\t詞語\t1\t0",
                "ㄗˋ\t字\t0\t1",
            ),
        )
        val items = listOf(
            Candidate("字", engineIndex = 0, span = 1, reading = "ㄗˋ", extra = 1),
            Candidate("詞語", engineIndex = 1, span = 2, reading = "ㄘˋㄕˋ", extra = 0),
            Candidate("造", engineIndex = -1, source = CandidateSource.SYNTHETIC, span = 1, reading = "ㄗˋ", extra = 0),
        )
        val phase2 = LengthBand.order(preference.apply(items), 2, preference::isCreated)
        val ranked = RuleBasedRanker(
            preference = preference,
            previous = { error("editor") },
            followers = { error("table") },
        ).order(items, syllables = 2)

        assertEquals(phase2, ranked)
        assertTrue(ranked.none { it.text == "字" })
        assertEquals(listOf(1, -1), ranked.map { it.engineIndex })
        assertSame(items[1], ranked[0])
        assertSame(items[2], ranked[1])
    }

    @Test
    fun bigramReorderIsOptInAndStaysInsideTheLengthBand() {
        val items = listOf(
            Candidate("甲", engineIndex = 0, span = 2),
            Candidate("乙", engineIndex = 1, span = 2),
            Candidate("字", engineIndex = 2, span = 1),
        )
        val off = RuleBasedRanker(CandidatePreference()).order(items, syllables = 2)
        assertEquals(listOf(0, 1, 2), off.map { it.engineIndex })
        assertSame(items[0], off[0])

        val on = RuleBasedRanker(
            preference = CandidatePreference(),
            bigram = true,
            previous = { "前文" },
            followers = { setOf("乙") },
        ).order(items, syllables = 2)

        assertEquals(listOf("乙", "甲", "字"), on.map { it.text })
        assertEquals(listOf(1, 0, 2), on.map { it.engineIndex })
        assertSame(items[1], on[0])
        assertSame(items[0], on[1])
        assertSame(items[2], on[2])
        assertEquals(
            items,
            RuleBasedRanker(
                preference = CandidatePreference(),
                bigram = true,
                previous = { "前文" },
                followers = { emptySet() },
            ).order(items, syllables = 2),
        )
    }

    @Test
    fun reorderedCandidateStillSelectsItsEngineIndex() {
        val frame = listOf(
            Candidate("字", engineIndex = 0, span = 1),
            Candidate("詞語", engineIndex = 1, span = 2),
            Candidate("造", engineIndex = -1, source = CandidateSource.SYNTHETIC, span = 2),
        )
        val rule = RuleBasedRanker(CandidatePreference()).order(frame, syllables = 2)
        val onnx = RerankDecider.decide(
            candidates = frame,
            windowSize = 5,
            scores = floatArrayOf(0.2f, 0.9f, 0.1f),
            elapsedMillis = 1,
            budgetMillis = RerankLimits.BUDGET_MILLIS,
            failure = null,
        ).candidates

        assertEquals(listOf(1, -1, 0), rule.map { it.engineIndex })
        assertEquals(0, rule.indexOfFirst { it.engineIndex == 1 })
        for (ranked in listOf(rule, onnx)) {
            assertEquals(frame.size, ranked.size)
            assertTrue(ranked.all { shown -> frame.any { it === shown } })
            val chosen = ranked.first { it.engineIndex >= 0 }
            assertEquals(
                SelectionPolicy.Decision.SelectEngine(chosen.engineIndex),
                SelectionPolicy.decide(chosen),
            )
            val synthetic = ranked.first { it.engineIndex < 0 }
            assertEquals(
                SelectionPolicy.Decision.CommitSynthetic(synthetic.text),
                SelectionPolicy.decide(synthetic),
            )
            assertTrue(synthetic.engineIndex < 0)
        }

        val engine = RecordingEngine()
        val session = ZhuyinCompositionSession(engine, EmptyLexicon, QuietHost())
        val field = ZhuyinCompositionSession::class.java.getDeclaredField("frame")
        field.isAccessible = true
        field.set(
            session,
            ChiaKeyFrame(
                reading = "ㄘ",
                composing = "",
                committed = "",
                candidatesVisible = true,
                candidates = frame.map { it.text },
            ),
        )
        assertTrue(session.acceptCandidate(rule[0]))
        assertEquals(listOf(1), engine.selects)
        assertFalse(session.acceptCandidate(rule.first { it.engineIndex < 0 }))
        assertEquals(listOf(1), engine.selects)
    }

    @Test
    fun missingModelKeepsTheRuleOrderAndDoesNotScore() {
        val calls = AtomicInteger()
        val model = object : RerankModel {
            override val available = false
            override fun score(input: NeuralRerankInput): FloatArray {
                calls.incrementAndGet()
                error("absent")
            }
            override fun close() = Unit
        }
        val ranker = OnnxCandidateRanker(
            model = model,
            clock = NanoClock { 0L },
            executor = inlineExecutor(),
        )
        val items = listOf(
            Candidate("字", engineIndex = 0, span = 1),
            Candidate("詞語", engineIndex = 1, span = 2),
        )
        assertFalse(ranker.willScore(items.size))
        assertEquals(items, ranker.rerank(RerankRequest(preedit = "ㄘ", preview = "", candidates = items)))
        assertEquals(0, calls.get())
        assertEquals(RerankFallback.UNAVAILABLE, ranker.lastTrace?.fallback)

        val presented = ArrayList<List<Candidate>>()
        val presenter = presenter(CandidatePipeline(ranker), presented) { error("editor") }
        presenter.publish(snapshot(items), KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
        assertEquals(listOf(listOf(1, 0)), presented.map { row -> row.map { it.engineIndex } })
        assertEquals(0, calls.get())
        ranker.close()
    }

    @Test
    fun windowBudgetAndEncoderStayConfigurable() {
        var encoded = 0
        val encoder = RerankEncoder { input ->
            encoded = input.candidates.size
            listOf(
                ModelTensor.Floats(
                    name = "probe",
                    shape = longArrayOf(input.candidates.size.toLong()),
                    values = FloatArray(input.candidates.size),
                ),
            )
        }
        val model = object : RerankModel {
            override val available = true
            override fun score(input: NeuralRerankInput): FloatArray {
                val tensors = encoder.encode(input)
                assertEquals("probe", tensors.single().name)
                return FloatArray(input.candidates.size) { index -> index.toFloat() }
            }
            override fun close() = Unit
        }
        val ranker = OnnxCandidateRanker(
            model = model,
            config = NeuralRerankConfig(windowSize = 5, budgetMillis = 30),
            clock = NanoClock { 0L },
            executor = inlineExecutor(),
        )
        val texts = (0 until 8).map { Candidate("字$it", engineIndex = it) }
        val ranked = ranker.rerank(RerankRequest(preedit = "ㄋ", preview = "", candidates = texts, contextBefore = "上文"))
        assertEquals(5, encoded)
        assertEquals(4, ranked[0].engineIndex)
        assertEquals(7, ranked[7].engineIndex)
        assertSame(texts[4], ranked[0])
        assertSame(texts[7], ranked[7])
        ranker.close()

        var ticks = 0L
        val slow = OnnxCandidateRanker(
            model = model,
            config = NeuralRerankConfig(windowSize = 5, budgetMillis = 30),
            clock = NanoClock {
                ticks += 40
                ticks * 1_000_000L
            },
            executor = inlineExecutor(),
        )
        val kept = slow.rerank(RerankRequest(preedit = "", preview = "", candidates = texts))
        assertEquals(texts, kept)
        assertEquals(RerankFallback.TOO_SLOW, slow.lastTrace?.fallback)
        slow.close()
    }

    @Test
    fun rankerPastTheBudgetShowsTheExistingOrderAndDoesNotBlock() {
        val candidates = listOf(
            Candidate("一", engineIndex = 0),
            Candidate("二", engineIndex = 1),
            Candidate("三", engineIndex = 2),
        )
        val model = sleepingModel()
        val reranker = NeuralCandidateReranker(
            model = model,
            config = NeuralRerankConfig(windowSize = 5, budgetMillis = 40),
        )
        val request = RerankRequest(preedit = "", preview = "", candidates = candidates)
        val started = System.nanoTime()
        var trace: RerankTrace? = null
        val done = CountDownLatch(1)
        reranker.rerankAsync(request) { result ->
            trace = result
            done.countDown()
        }
        val returned = (System.nanoTime() - started) / 1_000_000L
        assertTrue("async rerank held the caller for ${returned}ms", returned < 200)
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(RerankFallback.TOO_SLOW, trace?.fallback)
        assertEquals(listOf(0, 1, 2), trace?.candidates?.map { it.engineIndex })
        assertSame(candidates[0], trace?.candidates?.get(0))
        assertSame(candidates[2], trace?.candidates?.get(2))
        reranker.close()

        val blocking = NeuralCandidateReranker(
            model = sleepingModel(),
            config = NeuralRerankConfig(windowSize = 5, budgetMillis = 40),
        )
        val syncStart = System.nanoTime()
        val sync = blocking.rerank(request)
        val waited = (System.nanoTime() - syncStart) / 1_000_000L
        assertEquals(candidates, sync)
        assertTrue("sync rerank waited ${waited}ms", waited < 300)
        assertEquals(RerankFallback.TOO_SLOW, blocking.lastTrace?.fallback)
        blocking.close()
    }

    @Test
    fun presenterKeepsTheRuleOrderWhenInferenceExceedsTheBudget() {
        val items = listOf(
            Candidate("字", engineIndex = 0, span = 1),
            Candidate("詞語", engineIndex = 1, span = 2),
        )
        val ranker = OnnxCandidateRanker(
            model = sleepingModel(),
            config = NeuralRerankConfig(windowSize = 5, budgetMillis = 40),
        )
        val presented = ArrayList<List<Candidate>>()
        val posts = ArrayList<Runnable>()
        val posted = CountDownLatch(1)
        val presenter = CandidatePresenter(
            pipeline = CandidatePipeline(ranker),
            preference = CandidatePreference(),
            post = { runnable ->
                posts += runnable
                posted.countDown()
            },
            closed = { false },
            contextBefore = { "" },
            dropUnusedHabits = { false },
            savePreference = {},
            onPresented = { presented += it },
        )
        val started = System.nanoTime()
        presenter.publish(snapshot(items), KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
        val returned = (System.nanoTime() - started) / 1_000_000L
        assertTrue("publish held the key thread for ${returned}ms", returned < 200)
        assertEquals(listOf(listOf(1, 0)), presented.map { row -> row.map { it.engineIndex } })
        assertTrue(posted.await(2, TimeUnit.SECONDS))
        assertEquals(1, posts.size)
        // The posted update is the late trace. applyRerank logs through android.util.Log,
        // which the unit-test stub throws on, so this test does not run the runnable.
        // A TOO_SLOW trace is not applied: the row stays the rule order already shown.
        assertFalse(acceptRerankUpdate(ticket = 1, current = 1, fallback = RerankFallback.TOO_SLOW))
        assertEquals(listOf(1, 0), presenter.presented.map { it.engineIndex })
        assertSame(items[1], presenter.presented[0])
        assertSame(items[0], presenter.presented[1])
        ranker.close()
    }

    private fun sleepingModel(): RerankModel {
        return object : RerankModel {
            override val available = true
            override fun score(input: NeuralRerankInput): FloatArray {
                Thread.sleep(400)
                return FloatArray(input.candidates.size) { index -> if (index == 0) 1f else 0f }
            }
            override fun close() = Unit
        }
    }

    private fun snapshot(items: List<Candidate>): EngineSnapshot {
        return EngineSnapshot(
            preedit = "ㄘˋㄕˋ",
            composingPreview = "ㄘˋㄕˋ",
            candidates = items,
            readingSyllables = 2,
        )
    }

    private fun presenter(
        pipeline: CandidatePipeline,
        presented: MutableList<List<Candidate>>,
        contextBefore: () -> String,
    ): CandidatePresenter {
        return CandidatePresenter(
            pipeline = pipeline,
            preference = CandidatePreference(),
            post = { it.run() },
            closed = { false },
            contextBefore = contextBefore,
            dropUnusedHabits = { false },
            savePreference = {},
            onPresented = { presented += it },
        )
    }

    private fun inlineExecutor(): ExecutorService {
        return object : AbstractExecutorService() {
            private val stopped = AtomicBoolean(false)
            override fun execute(command: Runnable) = command.run()
            override fun shutdown() {
                stopped.set(true)
            }
            override fun shutdownNow(): MutableList<Runnable> {
                stopped.set(true)
                return mutableListOf()
            }
            override fun isShutdown(): Boolean = stopped.get()
            override fun isTerminated(): Boolean = stopped.get()
            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
        }
    }

    private class RecordingEngine : ZhuyinEngine {
        val selects = ArrayList<Int>()
        override val ready = true
        override fun handleAscii(key: Char) = idle
        override fun handleKey(code: Int) = idle
        override fun select(index: Int): ChiaKeyFrame {
            selects += index
            return ChiaKeyFrame(
                reading = "ㄘ",
                composing = "",
                committed = "",
                candidatesVisible = true,
                candidates = emptyList(),
            )
        }
        override fun acknowledge() = Unit
        override fun reset() = Unit

        private companion object {
            val idle: ChiaKeyFrame = ChiaKeyFrame.parse("")
        }
    }

    private object EmptyLexicon : Lexicon {
        override fun following(before: String): List<String> = emptyList()
        override fun partialCandidates(readings: List<SyllableReading>): List<Candidate> = emptyList()
    }

    private class QuietHost : ZhuyinHost {
        override fun mode(): KeyboardMode = KeyboardMode.ZHUYIN
        override fun commit(text: String) = Unit
        override fun apply(snapshot: EngineSnapshot) = Unit
        override fun edit(block: () -> Unit) = block()
        override fun promote(candidate: Candidate) = Unit
        override fun rememberPhrase(candidate: Candidate) = Unit
        override fun savePreference() = Unit
        override fun createdMatching(reading: String): List<Candidate> = emptyList()
        override fun refreshIdleSuggestions() = Unit
        override fun propose(
            frame: ChiaKeyFrame,
            reading: List<SyllableReading>,
            rankLocked: Boolean,
        ): SelectionResult = SelectionResult(candidates = emptyList(), rankLocked = rankLocked)
    }
}
