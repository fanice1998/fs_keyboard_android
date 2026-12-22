package com.fskeyboard.ime.selection

import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.lingxi.LINGXI_KEY_BUDGET_NS
import com.fskeyboard.ime.lingxi.LexiconRow
import com.fskeyboard.ime.lingxi.LingxiCensus
import com.fskeyboard.ime.lingxi.LingxiEngine
import com.fskeyboard.ime.lingxi.LingxiLm
import com.fskeyboard.ime.lingxi.LingxiManifest
import com.fskeyboard.ime.lingxi.LingxiScorer
import com.fskeyboard.ime.lingxi.LingxiSlot
import com.fskeyboard.ime.lingxi.LingxiTables
import com.fskeyboard.ime.lingxi.SyllableAlt
import com.fskeyboard.ime.lingxi.decodeLexicon
import com.fskeyboard.ime.lingxi.encodeLexicon
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Four syllables or more list at most 3 whole sentences; two or three keep the full list. */
class LongSentenceLimitTest {
    private val symbols = listOf("ㄅㄚˇ", "ㄆㄚˇ", "ㄇㄚˇ", "ㄈㄚˇ", "ㄋㄚˇ")
    private val typed = listOf(0, 1, 2, 3)

    private val fourSyllable = listOf("天地玄黃", "天地玄皇", "天地懸黃", "天底玄黃", "添地玄黃", "天地炫黃")
    private val threeSyllable = listOf("天地玄", "天地懸", "天底玄", "添地玄", "天地炫", "天地絢")

    private fun rows(): List<LexiconRow> {
        val out = ArrayList<LexiconRow>()
        fourSyllable.forEachIndexed { i, s -> out += LexiconRow(intArrayOf(0, 1, 2, 3), s, 0.9f - i * 0.1f, 0) }
        threeSyllable.forEachIndexed { i, s -> out += LexiconRow(intArrayOf(0, 1, 2), s, 0.9f - i * 0.1f, 0) }
        out += LexiconRow(intArrayOf(0, 1), "天地", 0.8f, 0)
        out += LexiconRow(intArrayOf(0), "天", 0.8f, 0)
        out += LexiconRow(intArrayOf(0), "添", 0.4f, 0)
        return out
    }

    private fun engine(rows: List<LexiconRow> = rows(), scorer: LingxiScorer? = null): LingxiEngine {
        val lexicon = decodeLexicon(encodeLexicon(symbols, rows))
        val lm = LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())
        return LingxiEngine(LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)), scorer)
    }

    private fun readings(count: Int, from: List<Int> = typed): List<SyllableReading> =
        from.take(count).map { SyllableReading(symbols[it].dropLast(1), ZhuyinTone.THIRD) }

    private fun syllables(count: Int, from: List<Int> = typed): List<String> = from.take(count).map { symbols[it] }

    private fun context(reading: List<SyllableReading>) =
        SelectionContext(reading, "", CandidatePreference(), null, false)

    private val frame = ChiaKeyFrame("", "", "", false, emptyList())

    private fun selection(
        engine: LingxiEngine,
        alternatives: ((List<SyllableReading>) -> List<List<SyllableAlt>>?)? = null,
        post: ((Runnable) -> Unit)? = null,
        onDeferred: (SelectionResult) -> Unit = {},
    ): ChiaKeySelectionEngine {
        val slot = LingxiSlot()
        slot.engine = engine
        return ChiaKeySelectionEngine(
            partial = { PartialLexicon.EMPTY },
            lingxi = slot,
            post = post,
            onDeferred = onDeferred,
            alternatives = alternatives,
        )
    }

    private fun sentences(candidates: List<Candidate>, span: Int): List<Candidate> =
        candidates.filter { it.span == span && !it.completion && !it.literal }

    @Test
    fun fourSyllablesListOnlyTheFirstThreeSentences() {
        val engine = engine()
        val expected = engine.select(syllables(4), "", null, useModel = false).candidates
        assertTrue(expected.toString(), expected.size >= 5)
        val result = selection(engine).propose(frame, context(readings(4)))
        assertEquals(expected.take(3), sentences(result.candidates, 4).map { it.text })
    }

    @Test
    fun shortWordsSingleCharsAndTheReadingStayWithTheShortList() {
        val result = selection(engine()).propose(frame, context(readings(4)))
        val texts = result.candidates.map { it.text }
        assertTrue(texts.toString(), "天地" in texts)
        assertTrue(texts.toString(), "天" in texts)
        assertTrue(texts.toString(), "添" in texts)
        assertTrue(result.candidates.any { it.literal })
    }

    @Test
    fun threeSyllablesAreNotCut() {
        val engine = engine()
        val expected = engine.select(syllables(3), "", null, useModel = false).candidates
        assertTrue(expected.toString(), expected.size >= 5)
        val result = selection(engine).propose(frame, context(readings(3)))
        assertEquals(expected, sentences(result.candidates, 3).map { it.text })
    }

    @Test
    fun theTypedReadingsFirstChoiceSurvivesWhenANeighbourReadingWins() {
        // ㄇㄚˇ could have been ㄋㄚˇ: four strong sentences sit behind the neighbour reading.
        val neighbour = listOf(
            LexiconRow(intArrayOf(0, 1, 4, 3), "八爬拿發", 0.9f, 0),
            LexiconRow(intArrayOf(0, 1, 4, 3), "八爬那發", 0.8f, 0),
            LexiconRow(intArrayOf(0, 1, 4, 3), "八爬哪發", 0.7f, 0),
            LexiconRow(intArrayOf(0, 1, 4, 3), "八爬娜發", 0.6f, 0),
        )
        // 1e-5 (about 11.5 in log) clears altWin (6.0) plus the swap cost (1.5 * altLambda).
        val engine = engine(rows().map { LexiconRow(it.reading, it.surface, it.prw * 1e-5f, 0) } + neighbour)
        val alts = { r: List<SyllableReading> ->
            List(r.size) { i -> if (i == 2) listOf(SyllableAlt("ㄋㄚˇ", -1.5)) else emptyList() }
        }
        val raw = engine.select(syllables(4), "", null, useModel = false, alternatives = alts(readings(4)))
        assertTrue(raw.altReadings.toString(), raw.altReadings.isNotEmpty())
        assertTrue(raw.candidates.first() !in fourSyllable)
        val result = selection(engine, alternatives = alts).propose(frame, context(readings(4)))
        val kept = sentences(result.candidates, 4)
        assertEquals(3, kept.size)
        assertTrue(kept.map { it.text }.toString(), "天地玄黃" in kept.map { it.text })
    }

    private class BoostScorer(private val boost: String) : LingxiScorer {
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
        ): DoubleArray = DoubleArray(candidates.size) { if (candidates[it] == boost) 5.0 else 0.0 }

        override fun warm() = Unit
        override fun close() = Unit
    }

    private val posted = LinkedBlockingQueue<Runnable>()
    private var selectionToClose: ChiaKeySelectionEngine? = null

    @After
    fun tearDown() {
        selectionToClose?.close()
    }

    @Test
    fun theBackgroundReorderIsCutAfterTheModelHasPickedFromAllEight() {
        val statistical = engine().select(syllables(4), "", null, useModel = false).candidates
        assertTrue(statistical.toString(), statistical.size >= 5)
        val boosted = statistical[3] // behind the first three, so only a reorder can bring it up
        val engine = engine(scorer = BoostScorer(boosted))
        val published = ArrayList<SelectionResult>()
        val selection = selection(engine, post = { posted.add(it) }, onDeferred = { published += it })
        selectionToClose = selection
        // The key budget is gone already, so the model runs in the background.
        selection.noteKeyStarted(System.nanoTime() - LINGXI_KEY_BUDGET_NS * 10)
        val first = selection.propose(frame, context(readings(4)))
        assertEquals(statistical.take(3), sentences(first.candidates, 4).map { it.text })
        val run = posted.poll(5, TimeUnit.SECONDS)
        assertNotNull(run)
        run!!.run()
        assertEquals(1, published.size)
        val late = sentences(published[0].candidates, 4)
        assertEquals(boosted, late.first().text)
        assertEquals(3, late.size)
        assertFalse(late.map { it.text }.toString(), late.size > 3)
    }
}
