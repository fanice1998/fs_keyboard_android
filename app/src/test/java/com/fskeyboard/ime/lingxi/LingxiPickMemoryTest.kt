package com.fskeyboard.ime.lingxi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LingxiPickMemoryTest {
    private var clock = 1_000_000L
    private fun memory(maxKeys: Int = 5000) = LingxiPickMemory(maxKeys) { clock }

    @Test
    fun onePickIsRecalledThenFadesAfterAFewHalfLives() {
        val m = memory()
        m.pick("ㄓㄨㄥ", "中", "")
        assertEquals("中", m.recall("ㄓㄨㄥ", ""))
        clock += LingxiPickMemory.HALF_LIFE_MS * 2
        assertNull(m.recall("ㄓㄨㄥ", ""))
    }

    @Test
    fun contextKeyBeatsReadingOnlyKey() {
        val m = memory()
        m.pick("ㄒㄧㄥˊ", "行", "銀")
        m.pick("ㄒㄧㄥˊ", "形", "")
        m.pick("ㄒㄧㄥˊ", "形", "")
        assertEquals("行", m.recall("ㄒㄧㄥˊ", "我的銀"))
        assertEquals("形", m.recall("ㄒㄧㄥˊ", "天氣"))
    }

    @Test
    fun twoCharContextIsTriedBeforeOne() {
        val m = memory()
        m.pick("ㄏㄤˊ", "行", "電子銀")
        m.pick("ㄏㄤˊ", "航", "銀")
        // 航 was picked later under 銀, but the two-char key 子銀 only knows 行.
        assertEquals("行", m.recall("ㄏㄤˊ", "電子銀"))
        assertEquals("航", m.recall("ㄏㄤˊ", "他銀"))
    }

    @Test
    fun sentenceStartKeyUsedWithoutHan() {
        val m = memory()
        m.pick("ㄋㄧˇ", "你", "")
        m.pick("ㄋㄧˇ", "妳", "。")
        assertEquals("妳", m.recall("ㄋㄧˇ", "。"))
        assertEquals("妳", m.recall("ㄋㄧˇ", ""))
    }

    @Test
    fun pickingAnotherWordHalvesTheOldOne() {
        val m = memory()
        m.pick("ㄗㄞˋ", "在", "")
        m.pick("ㄗㄞˋ", "再", "")
        // 在 is now 0.5, 再 is 1.0.
        assertEquals("再", m.recall("ㄗㄞˋ", ""))
        m.forget("ㄗㄞˋ", "再")
        assertEquals("在", m.recall("ㄗㄞˋ", ""))

        val n = memory()
        n.pick("ㄗㄞˋ", "在", "")
        n.pick("ㄗㄞˋ", "再", "")
        n.pick("ㄗㄞˋ", "再", "")
        // 在 is 0.25 now, under the threshold, so it does not come back once 再 is gone.
        n.forget("ㄗㄞˋ", "再")
        assertNull(n.recall("ㄗㄞˋ", ""))
    }

    @Test
    fun overCapacityDropsTheWeakestKey() {
        val m = memory(maxKeys = 2)
        m.pick("a", "甲", "")
        m.pick("a", "甲", "")
        clock += 1000
        m.pick("b", "乙", "")
        clock += 1000
        m.pick("c", "丙", "")
        // Each pick files under the sentence-start key and the reading-only key.
        assertEquals(2, m.size())
        assertEquals("甲", m.recall("a", ""))
        assertNull(m.recall("b", ""))
        assertNull(m.recall("c", ""))
    }

    @Test
    fun saveAndLoadRoundTrip() {
        val m = memory()
        m.pick("ㄒㄧㄥˊ", "行", "銀")
        val lines = m.serialize()
        val other = memory()
        other.load(lines + listOf("garbage", "a\tb\tc\tnotanumber\t1", ""))
        assertEquals("行", other.recall("ㄒㄧㄥˊ", "銀"))
        assertEquals(lines.sorted(), other.serialize().sorted())
    }

    @Test
    fun forgetClearsEveryContext() {
        val m = memory()
        m.pick("ㄒㄧㄥˊ", "行", "銀")
        m.pick("ㄒㄧㄥˊ", "行", "")
        assertTrue(m.knows("ㄒㄧㄥˊ", "行"))
        assertTrue(m.forget("ㄒㄧㄥˊ", "行"))
        assertFalse(m.knows("ㄒㄧㄥˊ", "行"))
        assertNull(m.recall("ㄒㄧㄥˊ", "銀"))
        assertNull(m.recall("ㄒㄧㄥˊ", ""))
        assertFalse(m.forget("ㄒㄧㄥˊ", "行"))
    }
}
