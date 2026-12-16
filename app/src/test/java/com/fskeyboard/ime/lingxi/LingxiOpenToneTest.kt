package com.fskeyboard.ime.lingxi

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** 沒打聲調的輸入：模型拿到哪些音節沒聲調、要贏更多才換首選，單字列依語言模型排序。只用假資料。 */
class LingxiOpenToneTest {
    private val toned = listOf("ㄋㄧˇ", "ㄏㄠˇ")
    private val toneless = listOf("ㄋㄧ", "ㄏㄠ")

    private class RecordingScorer(private val bonus: Map<String, Double>) : LingxiScorer {
        val seenOpen = ArrayList<BooleanArray>()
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

        override fun score(context: String, reading: List<String>, candidates: List<String>, textOnly: Boolean) =
            score(context, reading, candidates, textOnly, BooleanArray(0))

        override fun score(
            context: String,
            reading: List<String>,
            candidates: List<String>,
            textOnly: Boolean,
            openTone: BooleanArray,
        ): DoubleArray {
            seenOpen += openTone.copyOf()
            return DoubleArray(candidates.size) { bonus[candidates[it]] ?: 0.0 }
        }

        override fun warm() = Unit
    }

    private fun emptyLm() =
        LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())

    /** Unigrams only; [words] must be in UTF-8 byte order. */
    private fun unigramLm(words: List<Pair<String, Float>>): LingxiLm {
        val bytes = words.map { it.first.toByteArray(Charsets.UTF_8) }
        val off = IntArray(words.size + 1)
        for (index in bytes.indices) off[index + 1] = off[index] + bytes[index].size
        val strs = ByteArray(off.last())
        for (index in bytes.indices) bytes[index].copyInto(strs, off[index])
        return LingxiLm(
            strs, off, FloatArray(words.size) { words[it].second },
            IntArray(words.size + 1), byteArrayOf(), byteArrayOf(),
        )
    }

    private fun utf8Order(a: String, b: String): Int {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        for (index in 0 until minOf(x.size, y.size)) {
            val diff = (x[index].toInt() and 0xFF) - (y[index].toInt() and 0xFF)
            if (diff != 0) return diff
        }
        return x.size - y.size
    }

    // 統計 log 差約 ln(0.9 / 0.4) ≈ 0.81，「你好」為統計第一名。
    private fun engine(scorer: LingxiScorer): LingxiEngine {
        val rows = listOf(
            LexiconRow(intArrayOf(0, 1), "你好", 0.9f, 0),
            LexiconRow(intArrayOf(0, 1), "妳好", 0.4f, 0),
        )
        val lexicon = decodeLexicon(encodeLexicon(toned, rows))
        return LingxiEngine(LingxiTables(lexicon, emptyLm(), LingxiCensus(1, 1, 1, 1, 1, 1)), scorer)
    }

    @Test
    fun theModelIsToldWhichSyllablesHaveNoTone() {
        val scorer = RecordingScorer(emptyMap())
        engine(scorer).select(toneless, "前文", null, openTone = booleanArrayOf(true, true))
        engine(scorer).select(toned, "前文", null)
        assertArrayEquals(booleanArrayOf(true, true), scorer.seenOpen[0])
        assertEquals(0, scorer.seenOpen[1].size)
    }

    @Test
    fun withoutTonesAModestModelWinKeepsTheStatisticalFirstRowWhenAMarginIsSet() {
        // 融合差約 3.0 - 0.81 = 2.19：有聲調時夠換首選，沒聲調時低於 openToneMargin。
        // 預設 margin 是 0（Dec 16 2026 量過最好），這裡設 5 測機制本身。
        val saved = openToneMargin
        openToneMargin = 5.0
        try {
            val bonus = mapOf("妳好" to 3.0)
            val withTones = engine(RecordingScorer(bonus)).select(toned, "前文", null)
            assertEquals("妳好", withTones.candidates.first())
            val withoutTones = engine(RecordingScorer(bonus)).select(
                toneless, "前文", null, openTone = booleanArrayOf(true, true),
            )
            assertEquals("你好", withoutTones.candidates.first())
            assertEquals(setOf("你好", "妳好"), withoutTones.candidates.toSet())
        } finally {
            openToneMargin = saved
        }
    }

    @Test
    fun withoutTonesAndNoMarginTheModelCanLeadAsWithTones() {
        val result = engine(RecordingScorer(mapOf("妳好" to 3.0))).select(
            toneless, "前文", null, openTone = booleanArrayOf(true, true),
        )
        assertEquals("妳好", result.candidates.first())
    }

    @Test
    fun withoutTonesALargeModelWinStillLeads() {
        val result = engine(RecordingScorer(mapOf("妳好" to 9.0))).select(
            toneless, "前文", null, openTone = booleanArrayOf(true, true),
        )
        assertEquals("妳好", result.candidates.first())
    }

    @Test
    fun singleCharacterRowsFollowTheLanguageModelAndPutRareRowsLast() {
        // 單字的讀音先驗幾乎都是 1，只按先驗排時生僻字（這裡的 㞙）會排到最前面。
        val syllables = listOf("ㄕ", "ㄕˊ", "ㄕˋ")
        val rows = listOf(
            LexiconRow(intArrayOf(0), "㞙", 1f, 2),
            LexiconRow(intArrayOf(0), "施", 1f, 0),
            LexiconRow(intArrayOf(1), "時", 1f, 0),
            LexiconRow(intArrayOf(2), "是", 1f, 0),
            LexiconRow(intArrayOf(2), "嗜", 1f, 0),
        )
        val lexicon = decodeLexicon(encodeLexicon(syllables, rows))
        val words = listOf("嗜" to 1e-6f, "施" to 1e-4f, "是" to 1e-2f, "時" to 1e-3f)
            .sortedWith { a, b -> utf8Order(a.first, b.first) }
        val engine = LingxiEngine(
            LingxiTables(lexicon, unigramLm(words), LingxiCensus(1, 1, 1, 1, 1, 1)),
            null,
        )
        val ranked = engine.rankedHits(listOf("ㄕ"), booleanArrayOf(true)).map { it.surface }
        assertEquals(listOf("是", "時", "施", "嗜", "㞙"), ranked)
        // 有聲調時只看那個聲調。
        assertEquals(listOf("是", "嗜"), engine.rankedHits(listOf("ㄕˋ")).map { it.surface })
    }
}
