package com.fskeyboard.ime.lingxi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 三張 BopoMola 規則表的行為，全用假資料，不依賴靈犀包。 */
class LingxiRulesTest {
    private val syllables = listOf("ㄚ", "ㄅ")
    private val reading = intArrayOf(0, 1)

    private fun lexicon(vararg rows: Pair<String, Float>) = decodeLexicon(
        encodeLexicon(listOf("ㄚ", "ㄅ"), rows.map { LexiconRow(reading, it.first, it.second, 0) }),
    )

    private fun bareLm() =
        LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())

    private fun engine(lexicon: LingxiLexicon, rules: LingxiRules, scorer: LingxiScorer? = null) =
        LingxiEngine(LingxiTables(lexicon, bareLm(), LingxiCensus(1, 1, 1, 1, 1, 1)), scorer, rules)

    @Test
    fun readingAcceptsDashAndSpace() {
        assertEquals(listOf("ㄕ", "ㄆㄛˊ"), LingxiRules.readingOf("ㄕ-ㄆㄛˊ"))
        assertEquals(listOf("ㄑㄩㄢˊ", "ㄒㄧㄢˋ"), LingxiRules.readingOf("ㄑㄩㄢˊ ㄒㄧㄢˋ"))
    }

    @Test
    fun variantOrderKeepsRareSpellingBelowCommonOne() {
        val lexicon = lexicon("溼地" to 0.9f, "濕地" to 0.5f, "別的" to 0.1f)
        val rules = LingxiRules.parse(listOf("ㄚ-ㄅ\t溼地\t濕地\tsrc", "ㄚ-ㄅ\t沒有\t也沒\tmissing"), null, null)
        val logs = ArrayList<String>()
        assertEquals(1, lexicon.applyVariantOrder(rules.variants) { logs += it })
        assertEquals(1, logs.size)
        val rows = lexicon.exact(syllables)
        assertTrue(rows.single { it.surface == "溼地" }.prw <= rows.single { it.surface == "濕地" }.prw * 0.99f)
        val picked = engine(lexicon, rules).select(syllables, "", null, useModel = false).candidates
        assertEquals("濕地", picked.first())
        assertTrue(picked.contains("溼地"))
    }

    @Test
    fun wordBoostLiftsOnlyTheListedWord() {
        val lexicon = lexicon("甲乙" to 0.5f, "暨大" to 0.4f)
        val plain = engine(lexicon, LingxiRules.EMPTY).select(syllables, "", null, useModel = false)
        assertEquals("甲乙", plain.candidates.first())
        val rules = LingxiRules.parse(null, null, listOf("暨大\tㄚ ㄅ\tbase\tnote"))
        val boosted = engine(lexicon, rules).select(syllables, "", null, useModel = false)
        assertEquals("暨大", boosted.candidates.first())
        // 讀音不同就不加分。
        val other = LingxiRules.parse(null, null, listOf("暨大\tㄚ ㄆ\tbase\tnote"))
        assertEquals("甲乙", engine(lexicon, other).select(syllables, "", null, useModel = false).candidates.first())
    }

    @Test
    fun rerankProtectKeepsStatisticalFirstWord() {
        val lexicon = lexicon("權限" to 0.9f, "全線" to 0.5f)
        // 模型把最後一名抬到第一。
        val scorer = object : LingxiScorer {
            override val manifest = LingxiManifest(
                weight = 1.0, textWeight = 0.0, neutralExpand = false, neutralBases = emptySet(),
                neutralExact = emptySet(), warmContext = "", warmBase = "", warmCandidates = emptyList(),
            )

            override fun score(
                context: String,
                reading: List<String>,
                candidates: List<String>,
                textOnly: Boolean,
            ) = DoubleArray(candidates.size) { if (it == candidates.lastIndex) 10.0 else 0.0 }

            override fun warm() = Unit
        }
        assertEquals("全線", engine(lexicon, LingxiRules.EMPTY, scorer).select(syllables, "前", null).candidates.first())
        val rules = LingxiRules.parse(null, listOf("權限\tㄚ ㄅ\tnote"), null)
        val kept = engine(lexicon, rules, scorer).select(syllables, "前", null)
        assertEquals("權限", kept.candidates.first())
        assertTrue(kept.candidates.contains("全線"))
    }
}
