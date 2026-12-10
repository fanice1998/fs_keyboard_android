package com.fskeyboard.ime.lingxi

import android.content.ContextWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class LingxiRuntimeTest {
    private val context = object : ContextWrapper(null) {}

    @Before
    fun clearProcessState() {
        LingxiRuntime.resetForTest()
    }

    @After
    fun dropProcessState() {
        LingxiRuntime.resetForTest()
    }

    @Test
    fun aSecondStartReusesTheEngineAlreadyLoaded() {
        val engine = engine(null)
        val loads = AtomicInteger()
        val loader = LingxiLoader { _, _ ->
            loads.incrementAndGet()
            engine
        }
        val first = LingxiSlot()
        val ready = CountDownLatch(1)
        LingxiRuntime.start(context, first, {
            if (it.startsWith("lingxi resident kb=")) ready.countDown()
        }, loader)
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        assertSame(engine, first.engine)

        val second = LingxiSlot()
        var line = ""
        LingxiRuntime.start(context, second, { line = it }, loader)
        assertSame(engine, second.engine)
        assertSame(first.engine, second.engine)
        assertEquals(1, loads.get())
        assertTrue(line.startsWith("lingxi resident kb="))
    }

    @Test
    fun anInFlightLoadIsShared() {
        val engine = engine(null)
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        val loads = AtomicInteger()
        val loader = LingxiLoader { _, _ ->
            loads.incrementAndGet()
            started.countDown()
            assertTrue(go.await(5, TimeUnit.SECONDS))
            engine
        }
        val first = LingxiSlot()
        val second = LingxiSlot()
        val firstReady = CountDownLatch(1)
        val secondReady = CountDownLatch(1)
        try {
            LingxiRuntime.start(context, first, {
                if (it.startsWith("lingxi resident kb=")) firstReady.countDown()
            }, loader)
            assertTrue(started.await(5, TimeUnit.SECONDS))
            LingxiRuntime.start(context, second, {
                if (it.startsWith("lingxi resident kb=")) secondReady.countDown()
            }, loader)
            assertEquals(1, loads.get())
            go.countDown()
            assertTrue(firstReady.await(5, TimeUnit.SECONDS))
            assertTrue(secondReady.await(5, TimeUnit.SECONDS))
            assertSame(engine, first.engine)
            assertSame(engine, second.engine)
        } finally {
            go.countDown()
        }
    }

    @Test
    fun anOutOfMemoryErrorDoesNotEscapeAndDoesNotReload() {
        val loads = AtomicInteger()
        val done = CountDownLatch(1)
        var line = ""
        val slot = LingxiSlot()
        LingxiRuntime.start(context, slot, {
            line = it
            done.countDown()
        }, LingxiLoader { _, _ ->
            loads.incrementAndGet()
            throw OutOfMemoryError("lingxi")
        })
        assertTrue(done.await(5, TimeUnit.SECONDS))
        assertTrue(line.contains("OutOfMemoryError"))
        assertNull(slot.engine)
        assertTrue(LingxiRuntime.oomBlocked())
        assertFalse(LingxiRuntime.releasedForTrim())
        LingxiRuntime.start(context, LingxiSlot(), {}, LingxiLoader { _, _ ->
            loads.incrementAndGet()
            throw OutOfMemoryError("again")
        })
        assertEquals(1, loads.get())
        assertNull(slot.engine)
    }

    @Test
    fun releaseClosesTheEngineAndTheNextStartLoadsAgain() {
        val scorer = RecordingScorer()
        val firstEngine = engine(scorer)
        val secondEngine = engine(null)
        val loads = AtomicInteger()
        val ready = CountDownLatch(1)
        val slot = LingxiSlot()
        LingxiRuntime.start(context, slot, {
            if (it.startsWith("lingxi resident kb=")) ready.countDown()
        }, LingxiLoader { _, _ ->
            if (loads.incrementAndGet() == 1) firstEngine else secondEngine
        })
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        assertSame(firstEngine, slot.engine)

        LingxiRuntime.release()
        assertNull(slot.engine)
        assertEquals(1, scorer.closes.get())
        assertTrue(LingxiRuntime.releasedForTrim())
        assertFalse(LingxiRuntime.oomBlocked())

        val again = CountDownLatch(1)
        val next = LingxiSlot()
        LingxiRuntime.start(context, next, {
            if (it.startsWith("lingxi resident kb=")) again.countDown()
        }, LingxiLoader { _, _ ->
            if (loads.incrementAndGet() == 1) firstEngine else secondEngine
        })
        assertTrue(again.await(5, TimeUnit.SECONDS))
        assertSame(secondEngine, next.engine)
        assertEquals(2, loads.get())
        assertFalse(LingxiRuntime.releasedForTrim())
    }

    @Test
    fun aTrimDuringTheLoadDropsTheEngine() {
        val scorer = RecordingScorer()
        val built = engine(scorer)
        val started = CountDownLatch(1)
        val go = CountDownLatch(1)
        val slot = LingxiSlot()
        var resident = false
        try {
            LingxiRuntime.start(context, slot, {
                if (it.startsWith("lingxi resident kb=")) resident = true
            }, LingxiLoader { _, _ ->
                started.countDown()
                assertTrue(go.await(5, TimeUnit.SECONDS))
                built
            })
            assertTrue(started.await(5, TimeUnit.SECONDS))
            LingxiRuntime.release()
            assertTrue(LingxiRuntime.releasedForTrim())
            go.countDown()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (scorer.closes.get() == 0 && System.nanoTime() < deadline) Thread.sleep(10)
            assertEquals(1, scorer.closes.get())
            assertNull(slot.engine)
            assertFalse(resident)
        } finally {
            go.countDown()
        }
    }

    private fun engine(scorer: LingxiScorer?): LingxiEngine {
        val lexicon = decodeLexicon(
            encodeLexicon(listOf("ㄓㄨ"), listOf(LexiconRow(intArrayOf(0), "豬", 0.9f, 0))),
        )
        val lm = LingxiLm(
            byteArrayOf(),
            intArrayOf(0),
            floatArrayOf(),
            intArrayOf(0),
            byteArrayOf(),
            byteArrayOf(),
        )
        return LingxiEngine(LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)), scorer)
    }

    private class RecordingScorer : LingxiScorer {
        val closes = AtomicInteger()
        override val manifest = LingxiManifest(
            weight = 1.0,
            textWeight = 0.0,
            neutralExpand = false,
            neutralBases = emptySet(),
            neutralExact = emptySet(),
            warmContext = "",
            warmBase = "",
            warmCandidates = emptyList(),
        )

        override fun score(
            context: String,
            reading: List<String>,
            candidates: List<String>,
            textOnly: Boolean,
        ): DoubleArray = DoubleArray(candidates.size)

        override fun warm() = Unit

        override fun close() {
            closes.incrementAndGet()
        }
    }
}
