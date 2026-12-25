package com.fskeyboard.ime.glide

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.projectFile
import com.fskeyboard.ime.selection.KeyReadings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZhuyinGlideTest {
    private val table = SyllableTable.read(projectFile("src/main/assets/${SyllableTable.ASSET}").inputStream())
    private val glide = ZhuyinGlide(table.tonelessSyllables, ZHUYIN_KEYS)
    private val finger = GlideFinger(ZHUYIN_KEYS)

    private fun readings(vararg bodies: String) = bodies.map { SyllableReading(it, ZhuyinTone.NONE) }

    /** The cost of reading [bodies] from the whole glide, or null when that is no way through it. */
    private fun KeyReadings.cost(vararg bodies: String): Double? {
        val cut = cutInto(readings(*bodies)) ?: return null
        return bodies.indices.sumOf { at ->
            val from = if (at == 0) 0 else cut.ends[at - 1]
            cut.spans.single { it.from == from && it.until == cut.ends[at] }.syllables.first { it.syllable.body == bodies[at] }.log
        }
    }

    private fun KeyReadings.wholeSyllables() = spans.filter { it.from == 0 && it.until == places }.flatMap { it.syllables }.sortedByDescending { it.log }.map { it.syllable.body }

    @Test
    fun oneSyllableIsReadFromItsKeys() {
        for (body in listOf("ㄊㄧㄢ", "ㄨㄛ", "ㄓㄨㄤ", "ㄏㄠ", "ㄐㄩ")) {
            val ways = requireNotNull(glide.read(finger.over(body))) { body }
            assertTrue("$body in ${ways.wholeSyllables()}", body in ways.wholeSyllables().take(3))
        }
    }

    @Test
    fun aGlideHoldsAsManySyllablesAsItLikes() {
        val ways = requireNotNull(glide.read(finger.over("ㄐㄧㄣㄊㄧㄢㄨㄢㄕㄤ")))
        assertNotNull(ways.cost("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄨㄢ", "ㄕㄤ"))
    }

    @Test
    fun aRestIsTheEndOfASyllable() {
        // ㄒㄧㄢ and ㄒㄧ ㄢ are the same way over the keys.
        val straight = requireNotNull(glide.read(finger.over("ㄒㄧㄢ")))
        val rested = requireNotNull(glide.read(finger.over("ㄒㄧ", "ㄢ")))
        fun apart(ways: KeyReadings) = (ways.cost("ㄒㄧ", "ㄢ") ?: -99.0) - (ways.cost("ㄒㄧㄢ") ?: -99.0)
        assertTrue("${apart(straight)} < ${apart(rested)}", apart(straight) + 3 < apart(rested))
    }

    @Test
    fun nothingIsReadFromAWayThatFitsNoKeys() {
        val far = GlidePath.of(listOf(Spot(30f, 30f), Spot(33f, 30f), Spot(33f, 33f)))
        assertNull(glide.read(far))
    }

    @Test
    fun theSyllablesShownSayWhereEachEnds() {
        val ways = requireNotNull(glide.read(finger.over("ㄋㄧㄏㄠ")))
        val cut = requireNotNull(ways.cutInto(readings("ㄋㄧ", "ㄏㄠ")))
        assertEquals(2, cut.ends.size)
        assertEquals(ways.places, cut.ends[1])
        assertNull(ways.cutInto(readings("ㄇㄚ")))
        val front = requireNotNull(cut.part(0, 1))
        assertArrayEquals(intArrayOf(cut.ends[0]), front.ends)
        assertTrue(front.spans.all { it.until <= cut.ends[0] })
        val back = requireNotNull(cut.part(1, 2))
        assertArrayEquals(intArrayOf(cut.ends[1] - cut.ends[0]), back.ends)
        assertTrue(back.spans.any { span -> span.from == 0 && span.until == back.places && span.syllables.any { it.syllable.body == "ㄏㄠ" } })
        assertNull(cut.part(1, 1))
    }

    @Test
    fun fewerWaysStillHoldEverySentenceFound() {
        val ways = requireNotNull(GlideFinger(ZHUYIN_KEYS, miss = 0.3f, bow = 0.06f).over("ㄐㄧㄣㄊㄧㄢㄨㄢㄕㄤ").let(glide::read))
        val said = ways.spans.filter { it.from == 0 }.flatMap { span -> span.syllables.map { listOf(it.syllable) } }
        val kept = ways.keepFor(said, margin = 1.0)
        assertTrue(kept.spans.sumOf { it.syllables.size } < ways.spans.sumOf { it.syllables.size })
        for (sentence in said) assertEquals(ways.cutInto(sentence) == null, kept.cutInto(sentence) == null)
    }
}
