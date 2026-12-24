package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.decoder.build.PackWriter
import com.fskeyboard.ime.decoder.build.WordCounts
import com.fskeyboard.ime.decoder.build.readPairs
import com.fskeyboard.ime.decoder.build.readingRow
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WordPackTest {
    private val rows = listOf(
        "行\tㄒㄧㄥˊ\t0.7\t",
        "行\tㄏㄤˊ\t0.3\t",
        "銀行\tㄧㄣˊ ㄏㄤˊ\t1.0\t",
        "銀行家\tㄧㄣˊ ㄏㄤˊ ㄐㄧㄚ\t1.0\tr",
        "𠊎\tㄋㄞˊ\t1.0\trs",
    ).map(::readingRow)
    private val counts = WordCounts(listOf("銀行", "行", "，"), doubleArrayOf(0.001, 0.01, 0.05), longArrayOf(WordCounts.pair(2, 0, 100)))
    private val file = PackWriter(rows, counts).write()
    private val pack = WordPack(ByteBuffer.wrap(file))

    @Test
    fun aWordKeepsItsTextItsReadingsAndItsChance() {
        val id = pack.words.find("行")
        assertEquals("行", pack.words.text(id))
        assertEquals(0.01f, pack.words.chance(id))
        assertEquals(listOf("ㄒㄧㄥˊ", "ㄏㄤˊ"), pack.words.readings(id).map { it.joinToString("") { s -> pack.syllables.marked(s) } })
        assertEquals("the most frequent word has the smallest id", 0, pack.words.find("，"))
        assertEquals(-1, pack.words.find("行家"))
        assertEquals(-1, pack.words.find(""))
    }

    @Test
    fun aWordNobodyCountedIsUnseenAndASupplementIsNotKnown() {
        assertEquals(WordTable.UNSEEN, pack.words.chance(pack.words.find("銀行家")))
        assertTrue(pack.words.isKnown(pack.words.find("銀行家")))
        assertTrue(pack.words.isKnown(pack.words.find("，")))
        assertFalse(pack.words.isKnown(pack.words.find("𠊎")))
    }

    @Test
    fun wordsAreFoundByTheirStart() {
        assertEquals(listOf("銀行", "銀行家"), pack.words.startingWith("銀").map { pack.words.text(it) })
        assertEquals(emptyList<Int>(), pack.words.startingWith("金").toList())
    }

    @Test
    fun anEntryCarriesItsFlags() {
        val rare = pack.readings.entry(pack.words.find("銀行家"), listOf("ㄧㄣˊ", "ㄏㄤˊ", "ㄐㄧㄚ"))
        assertTrue(pack.readings.isRare(rare))
        assertFalse(pack.readings.isSupplement(rare))
        val supplement = pack.readings.entry(pack.words.find("𠊎"), listOf("ㄋㄞˊ"))
        assertTrue(pack.readings.isSupplement(supplement))
        assertEquals("𠊎", pack.words.text(pack.readings.word(supplement)))
        assertEquals(-1, pack.readings.entry(pack.words.find("行"), listOf("ㄋㄞˊ")))
        assertEquals(-1, pack.readings.entry(pack.words.find("行"), listOf("ㄅㄚ")))
    }

    @Test
    fun aDamagedOrForeignFileIsRefused() {
        fun changed(at: Int) = ByteBuffer.wrap(file.copyOf().also { it[at] = (it[at] + 1).toByte() })
        assertThrows(IOException::class.java) { WordPack(changed(0)) }
        assertThrows(IOException::class.java) { WordPack(changed(4)) }
        assertThrows(IOException::class.java) { WordPack(changed(file.size - 1)) }
        assertThrows(IOException::class.java) { WordPack(ByteBuffer.wrap(file.copyOf(file.size - 4))) }
        assertThrows(IOException::class.java) { WordPack(ByteBuffer.allocate(3)) }
    }

    @Test
    fun everyPairIsFoundAndNoOther() {
        val random = Random(5)
        val words = List(3000) { Character.toString(0x4E00 + it) }
        val chances = DoubleArray(words.size) { 1.0 / (it + 2) }
        val pairs = HashMap<Pair<Int, Int>, Int>()
        // One pair, exactly one block, one more, and most of the lexicon.
        for ((left, size) in listOf(0 to 1, 1 to PairTable.BLOCK, 2 to PairTable.BLOCK + 1, 3 to 2000, 5 to 500)) {
            while (pairs.keys.count { it.first == left } < size) pairs[left to random.nextInt(words.size)] = random.nextInt(256)
        }
        val writer = PackWriter(
            listOf(readingRow("一\tㄧ\t1.0\t")),
            WordCounts(words, chances, pairs.map { (pair, code) -> WordCounts.pair(pair.first, pair.second, code) }.toLongArray()),
        )
        // The words are already in the order of their chance, so the ids stay.
        val table = WordPack(ByteBuffer.wrap(writer.write())).pairs
        val hits = IntArray(words.size + 100)
        val codes = ByteArray(words.size + 100)
        for (left in 0..6) for (share in listOf(1, 7, 300)) {
            val wanted = words.indices.filter { random.nextInt(share) == 0 }.flatMap { if (it % 50 == 0) listOf(it, it) else listOf(it) }.toIntArray()
            val count = table.find(left, wanted, wanted.size, hits, codes)
            val expected = wanted.indices.filter { (left to wanted[it]) in pairs }
            assertEquals(expected, hits.take(count))
            assertEquals(expected.map { pairs.getValue(left to wanted[it]).toByte() }, codes.take(count))
        }
        assertEquals(0, table.find(-1, intArrayOf(1), 1, hits, codes))
    }

    @Test
    fun pairsAreReadFromTheirTable() {
        assertArrayEquals(
            longArrayOf(WordCounts.pair(0, 17, 3), WordCounts.pair(461501, 2, 255)),
            readPairs("0\t17\t3\n461501\t2\t255\n".byteInputStream()),
        )
        assertThrows(IllegalArgumentException::class.java) { readPairs("0\t17\n".byteInputStream()) }
        assertThrows(IllegalArgumentException::class.java) { readPairs("0\t17\t3".byteInputStream()) }
    }
}
