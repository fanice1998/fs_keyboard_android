package com.fskeyboard.ime.lingxi

import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 背景重排：世代號、發布與關閉。用假 scorer，可以讓它卡住。 */
class LingxiDeferredRerankTest {
    private val syllables = listOf("ㄋㄧˇ", "ㄏㄠˇ")

    private class SlowScorer(private val hold: CountDownLatch?) : LingxiScorer {
        val calls = AtomicInteger()
        val closes = AtomicInteger()
        val entered = CountDownLatch(1)
        override val manifest = LingxiManifest(
            weight = 1.0,
            textWeight = 0.0,
            neutralExpand = false,
            neutralBases = emptySet(),
            neutralExact = emptySet(),
            warmContext = "",
            warmBase = "",
            warmCandidates = emptyList(),
            sureGap = 99.0,
            winMargin = 0.0,
        )

        override fun score(
            context: String,
            reading: List<String>,
            candidates: List<String>,
            textOnly: Boolean,
        ): DoubleArray {
            calls.incrementAndGet()
            entered.countDown()
            hold?.await(5, TimeUnit.SECONDS)
            return DoubleArray(candidates.size) { if (candidates[it] == "妳好") 5.0 else 0.0 }
        }

        override fun warm() = Unit
        override fun close() {
            closes.incrementAndGet()
        }
    }

    private fun engine(scorer: LingxiScorer): LingxiEngine {
        val rows = listOf(
            LexiconRow(intArrayOf(0, 1), "你好", 0.9f, 0),
            LexiconRow(intArrayOf(0, 1), "妳好", 0.4f, 0),
        )
        val lexicon = decodeLexicon(encodeLexicon(syllables, rows))
        val lm = LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())
        return LingxiEngine(LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)), scorer)
    }

    /** What the key path does when the budget is already gone: statistical rows plus a job. */
    private fun missed(engine: LingxiEngine): LingxiDeferred {
        val result = engine.select(syllables, "前文", null, deadlineNs = System.nanoTime() - 1)
        assertEquals("miss", result.reorder)
        assertEquals("你好", result.candidates.first())
        assertNotNull(result.deferred)
        return result.deferred!!
    }

    private val posted = LinkedBlockingQueue<Runnable>()
    private val rerank = LingxiDeferredRerank { posted.add(it) }

    @After
    fun tearDown() {
        rerank.close()
    }

    @Test
    fun theKeyPathNeverWaitsForTheModelOnceTheBudgetIsGone() {
        val scorer = SlowScorer(null)
        val engine = engine(scorer)
        missed(engine)
        assertEquals(0, scorer.calls.get())
    }

    @Test
    fun aResultWithTheSameGenerationIsPublished() {
        val scorer = SlowScorer(null)
        val engine = engine(scorer)
        val job = missed(engine)
        val published = ArrayList<LingxiResult>()
        rerank.submit(engine, job) { published += it }
        val run = posted.poll(5, TimeUnit.SECONDS)
        assertNotNull(run)
        assertTrue(published.isEmpty())
        run!!.run()
        assertEquals(1, published.size)
        assertEquals("妳好", published[0].candidates.first())
        assertEquals("ok", published[0].reorder)
    }

    @Test
    fun aNewerGenerationDropsTheResult() {
        val hold = CountDownLatch(1)
        val scorer = SlowScorer(hold)
        val engine = engine(scorer)
        val job = missed(engine)
        val published = ArrayList<LingxiResult>()
        rerank.submit(engine, job) { published += it }
        assertTrue(scorer.entered.await(5, TimeUnit.SECONDS))
        rerank.bump() // 使用者又按了一個鍵
        hold.countDown()
        posted.poll(1, TimeUnit.SECONDS)?.run()
        assertTrue(published.isEmpty())
    }

    @Test
    fun aClosedEngineNeitherScoresNorPublishes() {
        val scorer = SlowScorer(null)
        val engine = engine(scorer)
        val job = missed(engine)
        engine.close()
        val published = ArrayList<LingxiResult>()
        rerank.submit(engine, job) { published += it }
        assertNull(posted.poll(300, TimeUnit.MILLISECONDS))
        assertEquals(0, scorer.calls.get())
        assertTrue(published.isEmpty())
        assertEquals(1, scorer.closes.get())
    }

    @Test
    fun closingWhileTheModelRunsDropsTheResultAndClosesTheScorerOnce() {
        val hold = CountDownLatch(1)
        val scorer = SlowScorer(hold)
        val engine = engine(scorer)
        val job = missed(engine)
        val published = ArrayList<LingxiResult>()
        rerank.submit(engine, job) { published += it }
        assertTrue(scorer.entered.await(5, TimeUnit.SECONDS))
        engine.close()
        // 正在跑的 score 還在裡面，模型不能在它底下被釋放。
        assertEquals(0, scorer.closes.get())
        hold.countDown()
        posted.poll(1, TimeUnit.SECONDS)?.run()
        assertTrue(published.isEmpty())
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (scorer.closes.get() == 0 && System.nanoTime() < end) Thread.sleep(5)
        assertEquals(1, scorer.closes.get())
        assertEquals(1, scorer.calls.get())
    }

    @Test
    fun closingTheReranker_dropsAResultThatIsStillRunning() {
        val hold = CountDownLatch(1)
        val scorer = SlowScorer(hold)
        val engine = engine(scorer)
        val job = missed(engine)
        val published = ArrayList<LingxiResult>()
        rerank.submit(engine, job) { published += it }
        assertTrue(scorer.entered.await(5, TimeUnit.SECONDS))
        rerank.close()
        hold.countDown()
        posted.poll(500, TimeUnit.MILLISECONDS)?.run()
        assertTrue(published.isEmpty())
    }
}
