package com.fskeyboard.ime.keyboard

import com.fskeyboard.ime.candidate.BopomofoChain
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.readProjectFile
import com.fskeyboard.ime.selection.KeyReadings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeySlipsTest {
    private val table = SyllableTable.parse(readProjectFile("src/main/assets/zhuyin/syllables.tsv").lineSequence())
    private val slips = KeySlips(table)

    /** The portrait layout: each row is shifted by a third of a key. */
    private val areas = ZhuyinLayout.rows.flatMapIndexed { row, line ->
        line.mapIndexed { column, key -> KeyArea(key.label, column + listOf(0f, 1f / 3, 2f / 3, 0f)[row] + 0.5f, row + 0.5f, 1f, 1f) }
    }
    private val model = ConfusionModel(areas)

    private fun typed(keys: String): List<SyllableReading> = BopomofoChain().also { chain ->
        keys.forEach { chain.append(it, listOf(NearbyKey(it.toString(), 1f))) }
    }.readings()

    private fun read(keys: String): KeyReadings = requireNotNull(slips.read(typed(keys), model))

    /** The cost of [syllable] for all of [keys], or null when it is not thought of. */
    private fun cost(keys: String, syllable: String): Double? = read(keys).spans
        .singleOrNull { it.from == 0 && it.until == keys.length }
        ?.syllables?.firstOrNull { it.syllable.marked == syllable }?.log

    @Test
    fun aNeighbouringKeyIsASlipWhereverTheChainCutTheKeys() {
        assertEquals("the chain takes ㄍ and ㄧㄣ apart", 2, typed("ㄍㄧㄣ").size)
        assertNotNull(cost("ㄍㄧㄣ", "ㄐㄧㄣ"))
        assertNotNull(cost("ㄊㄧㄞ", "ㄊㄧㄢ"))
        assertNull("ㄅ and ㄥ are at the two ends of the keyboard", cost("ㄅㄧㄣ", "ㄥ"))
    }

    @Test
    fun aKeyTooFewTooManyOrInTheWrongOrder() {
        assertNotNull(cost("ㄊㄢ", "ㄊㄧㄢ"))
        assertNotNull(cost("ㄊㄗㄧㄢ", "ㄊㄧㄢ"))
        assertNotNull(cost("ㄧㄊㄢ", "ㄊㄧㄢ"))
        assertTrue("beside the key before it", cost("ㄊㄍㄧㄢ", "ㄊㄧㄢ")!! > cost("ㄊㄥㄧㄢ", "ㄊㄧㄢ")!!)
    }

    @Test
    fun aToneKeyMayHaveBeenAGlyph() {
        // ㄚ is right beside ˙.
        assertNotNull(cost("ㄋ˙ˇ", "ㄋㄚˇ"))
        assertNotNull("and with the tone open", cost("ㄋ˙", "ㄋㄚ"))
    }

    @Test
    fun whatWasTypedCostsNothingAndEverythingElseDoes() {
        val found = read("ㄋㄧˇ").spans.single { it.from == 0 && it.until == 3 }.syllables
        assertEquals(SyllableReading("ㄋㄧ", ZhuyinTone.THIRD), found.first().syllable)
        assertEquals(0.0, found.first().log, 0.0)
        assertTrue(found.drop(1).all { it.log < 0 })
        assertNull("no tone was typed for sure", cost("ㄋㄧ", "ㄋㄧˇ"))
    }

    @Test
    fun theEndsAreCountedInKeys() {
        assertArrayEquals(intArrayOf(3, 6), read("ㄋㄧˇㄏㄠˇ").ends)
    }

    @Test
    fun keysThatWereNotTouchedDoNotSlip() {
        assertNull(slips.read(listOf(SyllableReading("ㄋㄧ", ZhuyinTone.THIRD)), model))
    }
}
