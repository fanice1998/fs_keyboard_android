package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.selection.SyllableAlt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Layer 3: replacement readings in [LingxiEngine.select]. A tiny lexicon, no model. */
class LingxiAlternativesTest {
    private val syllables = listOf("ㄐㄧㄣ", "ㄊㄧㄠ")
    private val typedAlternatives = listOf(emptyList(), listOf(SyllableAlt("ㄊㄧㄢ", -1.5)))

    private fun engine(today: Float, skip: Float): LingxiEngine {
        val bytes = encodeLexicon(
            listOf("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄊㄧㄠ"),
            listOf(
                LexiconRow(intArrayOf(0, 1), "今天", today, 0),
                LexiconRow(intArrayOf(0, 2), "今挑", skip, 0),
            ),
        )
        val lm = LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())
        return LingxiEngine(LingxiTables(decodeLexicon(bytes), lm, LingxiCensus(1, 1, 1, 1, 1, 1)), null)
    }

    @Test
    fun noAlternativesGivesTheSameRowsAsBefore() {
        val engine = engine(today = 1f, skip = 1e-4f)
        val plain = engine.select(syllables, "", null, useModel = false)
        assertEquals(listOf("今挑"), plain.candidates)
        assertEquals(plain.candidates, engine.select(syllables, "", null, useModel = false, alternatives = null).candidates)
        assertEquals(
            plain.candidates,
            engine.select(syllables, "", null, useModel = false, alternatives = listOf(emptyList(), emptyList())).candidates,
        )
    }

    @Test
    fun aNeighbourReadingBringsInTheRightWordAndKeepsTheTypedOne() {
        val engine = engine(today = 1f, skip = 1e-4f)
        val result = engine.select(syllables, "", null, useModel = false, alternatives = typedAlternatives)
        assertTrue(result.candidates.toString(), "今天" in result.candidates)
        assertTrue(result.candidates.toString(), "今挑" in result.candidates)
        assertEquals("ㄐㄧㄣㄊㄧㄢ", result.altReadings["今天"])
        assertFalse(result.altReadings.containsKey("今挑"))
    }

    @Test
    fun theTypedReadingsFirstChoiceStaysEvenWhenItLoses() {
        // The typed word is far more common, so the replacement is only offered behind it.
        val engine = engine(today = 1e-6f, skip = 1f)
        val result = engine.select(syllables, "", null, useModel = false, alternatives = typedAlternatives)
        assertEquals("今挑", result.candidates.first())
        assertTrue(result.candidates.toString(), "今天" in result.candidates)
    }

    @Test
    fun aTypedReadingWithNoWordUsesTheNeighbourResult() {
        // ㄧㄜ has no word; the neighbour reading ㄧㄠ does.
        val bytes = encodeLexicon(
            listOf("ㄧㄜ", "ㄧㄠ", "ㄑㄩ"),
            listOf(LexiconRow(intArrayOf(1, 2), "要去", 1f, 0)),
        )
        val lm = LingxiLm(byteArrayOf(), intArrayOf(0), floatArrayOf(), intArrayOf(0), byteArrayOf(), byteArrayOf())
        val engine = LingxiEngine(LingxiTables(decodeLexicon(bytes), lm, LingxiCensus(1, 1, 1, 1, 1, 1)), null)
        val typed = listOf("ㄧㄜ", "ㄑㄩ")
        val alts = listOf(listOf(SyllableAlt("ㄧㄠ", -1.5)), emptyList())
        assertTrue(engine.select(typed, "", null, useModel = false).candidates.isEmpty())
        val result = engine.select(typed, "", null, useModel = false, alternatives = alts)
        assertEquals("要去", result.candidates.first())
        assertEquals("ㄧㄠㄑㄩ", result.altReadings["要去"])
        // No alternatives: still empty, as before.
        assertTrue(engine.select(typed, "", null, useModel = false, alternatives = null).candidates.isEmpty())
    }

    @Test
    fun aPassedBudgetFallsBackToTheTypedReading() {
        val engine = engine(today = 1f, skip = 1e-4f)
        val result = engine.select(
            syllables, "", null, deadlineNs = System.nanoTime() - 1, useModel = false, alternatives = typedAlternatives,
        )
        assertEquals(listOf("今挑"), result.candidates)
        assertTrue(result.altReadings.isEmpty())
    }
}
