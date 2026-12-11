package com.fskeyboard.ime.lingxi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 閘門測試只用假資料與假 scorer，不依賴靈犀包。 */
class LingxiSelectGatesTest {
    private val syllables = listOf("ㄋㄧˇ", "ㄏㄠˇ")

    private class FakeScorer(
        sureGap: Double,
        winMargin: Double,
        private val bonus: Map<String, Double>,
    ) : LingxiScorer {
        var calls = 0
        override val manifest = LingxiManifest(
            weight = 1.0,
            textWeight = 0.0,
            neutralExpand = false,
            neutralBases = emptySet(),
            neutralExact = emptySet(),
            warmContext = "",
            warmBase = "",
            warmCandidates = emptyList(),
            sureGap = sureGap,
            winMargin = winMargin,
        )

        override fun score(
            context: String,
            reading: List<String>,
            candidates: List<String>,
            textOnly: Boolean,
        ): DoubleArray {
            calls++
            return DoubleArray(candidates.size) { bonus[candidates[it]] ?: 0.0 }
        }

        override fun warm() = Unit
    }

    // 統計 log 差約 ln(0.9 / 0.4) ≈ 0.81，「你好」為統計第一名。
    private fun engine(scorer: FakeScorer): LingxiEngine {
        val rows = listOf(
            LexiconRow(intArrayOf(0, 1), "你好", 0.9f, 0),
            LexiconRow(intArrayOf(0, 1), "妳好", 0.4f, 0),
        )
        val lexicon = decodeLexicon(encodeLexicon(syllables, rows))
        val lm = LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())
        return LingxiEngine(LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)), scorer)
    }

    @Test
    fun aLargeStatisticalGapSkipsTheModel() {
        val scorer = FakeScorer(sureGap = 0.5, winMargin = 0.0, bonus = mapOf("妳好" to 5.0))
        val result = engine(scorer).select(syllables, "前文", null)
        assertEquals("sure", result.reorder)
        assertEquals(0, scorer.calls)
        assertEquals("你好", result.candidates.first())
    }

    @Test
    fun aSmallGapStillRunsTheModel() {
        val scorer = FakeScorer(sureGap = 5.0, winMargin = 0.0, bonus = mapOf("妳好" to 5.0))
        val result = engine(scorer).select(syllables, "前文", null)
        assertEquals("ok", result.reorder)
        assertEquals(1, scorer.calls)
        assertEquals("妳好", result.candidates.first())
    }

    @Test
    fun aNarrowModelWinKeepsTheStatisticalFirstRow() {
        // 融合差約 1.0 - 0.81 = 0.19，低於 δ = 0.5。
        val scorer = FakeScorer(sureGap = 99.0, winMargin = 0.5, bonus = mapOf("妳好" to 1.0))
        val result = engine(scorer).select(syllables, "前文", null)
        assertEquals("ok", result.reorder)
        assertEquals(1, scorer.calls)
        assertEquals("你好", result.candidates.first())
        assertTrue(result.candidates.contains("妳好"))
    }

    @Test
    fun aWinAboveTheMarginChangesTheFirstRow() {
        val scorer = FakeScorer(sureGap = 99.0, winMargin = 0.1, bonus = mapOf("妳好" to 1.0))
        val result = engine(scorer).select(syllables, "前文", null)
        assertEquals("妳好", result.candidates.first())
    }

    @Test
    fun aRememberedChoiceSkipsTheModelAndStaysFirst() {
        val scorer = FakeScorer(sureGap = 99.0, winMargin = 0.0, bonus = mapOf("你好" to 5.0))
        val result = engine(scorer).select(syllables, "前文", "妳好")
        assertEquals(0, scorer.calls)
        assertEquals("skip", result.reorder)
        assertEquals("妳好", result.candidates.first())
    }
}
