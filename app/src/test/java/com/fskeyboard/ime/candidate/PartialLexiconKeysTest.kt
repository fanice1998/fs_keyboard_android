package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.ZhuyinTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which keys [PartialLexicon] stores for a word. */
class PartialLexiconKeysTest {
    @Test
    fun threeAndFourSyllableWordsDoNotExpandPrefixes() {
        val two = UnigramRow.of("你好", listOf("ㄋㄧˇ", "ㄏㄠˇ"), -1.0)
        val three = UnigramRow.of("好開心", listOf("ㄏㄠˇ", "ㄎㄞ", "ㄒㄧㄣ"), -1.0)
        val four = UnigramRow.of("今天好開", listOf("ㄐㄧㄣ", "ㄊㄧㄢ", "ㄏㄠˇ", "ㄎㄞ"), -1.0)

        val twoKeys = bucketKeys(PartialLexicon.index(listOf(two)))
        assertEquals(prefixProduct(two), twoKeys.size)
        assertTrue(
            "full=${codes(fullKey(two))} initials=${codes(initialsKey(two))} keys=${twoKeys.joinToString(";") { codes(it) }}",
            twoKeys.contains(fullKey(two)) && twoKeys.contains(initialsKey(two)),
        )

        // A 3- or 4-syllable word keeps one key, the full reading.
        // Prefix expansion would store prefixProduct keys.
        val threeKeys = bucketKeys(PartialLexicon.index(listOf(three)))
        assertEquals(1, threeKeys.size)
        assertEquals(fullKey(three), threeKeys.single())
        assertTrue(prefixProduct(three) > 1)
        assertFalse(threeKeys.contains(initialsKey(three)))

        val fourKeys = bucketKeys(PartialLexicon.index(listOf(four)))
        assertEquals(1, fourKeys.size)
        assertEquals(fullKey(four), fourKeys.single())
        assertTrue(prefixProduct(four) > 1)
        assertFalse(fourKeys.contains(initialsKey(four)))

        val together = bucketKeys(PartialLexicon.index(listOf(two, three, four)))
        assertEquals(twoKeys.size + 2, together.size)

        val short = PartialLexicon.index(listOf(two))
        val shortHit = short.candidates(
            listOf(SyllableReading("ㄋ", ZhuyinTone.NONE), SyllableReading("ㄏ", ZhuyinTone.NONE)),
        )
        assertTrue(shortHit.any { it.text == "你好" && it.engineIndex == -1 })

        val long = PartialLexicon.index(listOf(three, four))
        val prefix = long.candidates(
            listOf(
                SyllableReading("ㄏ", ZhuyinTone.NONE),
                SyllableReading("ㄎ", ZhuyinTone.NONE),
                SyllableReading("ㄒ", ZhuyinTone.NONE),
            ),
        )
        assertTrue(prefix.none { it.text == "好開心" })
        val full = long.candidates(
            listOf(
                SyllableReading("ㄏㄠ", ZhuyinTone.NONE),
                SyllableReading("ㄎㄞ", ZhuyinTone.NONE),
                SyllableReading("ㄒㄧㄣ", ZhuyinTone.NONE),
            ),
        )
        val phrase = full.first { it.text == "好開心" }
        assertEquals(-1, phrase.engineIndex)
        val fourPrefix = long.candidates(
            listOf(
                SyllableReading("ㄐ", ZhuyinTone.NONE),
                SyllableReading("ㄊ", ZhuyinTone.NONE),
                SyllableReading("ㄏ", ZhuyinTone.NONE),
                SyllableReading("ㄎ", ZhuyinTone.NONE),
            ),
        )
        assertTrue(fourPrefix.none { it.text == "今天好開" })
    }

    private fun readings(row: UnigramRow): List<SyllableReading> {
        return BopomofoOrder.decode(row.qstring) ?: error("unreadable ${row.text}")
    }

    /** Full reading, the only key a 3- or 4-syllable word is allowed to keep. */
    private fun fullKey(row: UnigramRow): String {
        return readings(row).joinToString("\u0001") { it.body }
    }

    /** First letter of each syllable. Prefix expansion would store this. */
    private fun initialsKey(row: UnigramRow): String {
        return readings(row).joinToString("\u0001") { it.body.take(1) }
    }

    /** How many prefix keys [prefixesOf] would emit if every length were stored. */
    private fun prefixProduct(row: UnigramRow): Int {
        return readings(row).fold(1) { product, syllable -> product * syllable.body.length }
    }

    private fun codes(key: String): String = key.map { "u${it.code}" }.joinToString(".")

    private fun bucketKeys(lexicon: PartialLexicon): Set<String> {
        val field = PartialLexicon::class.java.getDeclaredField("buckets")
        field.isAccessible = true
        val map = field.get(lexicon) as Map<*, *>
        return map.keys.map { it as String }.toSet()
    }
}
