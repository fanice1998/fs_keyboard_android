package com.fskeyboard.ime.lingxi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LingxiSelectGuardTest {
    @Test
    fun anOutOfMemoryErrorFromTheScorerKeepsTheStatisticalRow() {
        val syllables = listOf("ㄋㄧˇ", "ㄏㄠˇ")
        val rows = listOf(
            LexiconRow(intArrayOf(0, 1), "你好", 0.9f, 0),
            LexiconRow(intArrayOf(0, 1), "妳好", 0.4f, 0),
        )
        val lexicon = decodeLexicon(encodeLexicon(syllables, rows))
        val lm = LingxiLm(
            byteArrayOf(),
            intArrayOf(0),
            floatArrayOf(),
            intArrayOf(0),
            byteArrayOf(),
            byteArrayOf(),
        )
        val engine = LingxiEngine(
            LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)),
            object : LingxiScorer {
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
                ): DoubleArray = throw OutOfMemoryError("score")

                override fun warm() = Unit
            },
        )
        val result = engine.select(syllables, "前文", null, useModel = true)
        assertEquals("miss", result.reorder)
        assertTrue(result.candidates.isNotEmpty())
    }
}
