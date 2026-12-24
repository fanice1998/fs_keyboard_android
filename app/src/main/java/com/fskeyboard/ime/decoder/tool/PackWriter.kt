package com.fskeyboard.ime.decoder.tool

import com.fskeyboard.ime.decoder.PackLayout
import com.fskeyboard.ime.decoder.PackLayout.Section
import com.fskeyboard.ime.decoder.PairTable
import com.fskeyboard.ime.decoder.ReadingTrie
import com.fskeyboard.ime.decoder.SyllableIndex
import com.fskeyboard.ime.decoder.WordTable
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln

/** One way to read a word. [reading] has a space between syllables, [chance] is P(reading | word). */
internal class ReadingRow(
    val text: String,
    val reading: String,
    val chance: Double,
    val rare: Boolean = false,
    val supplement: Boolean = false,
)

/**
 * What the language model saw: [chances] is P(word) per word of [words], and each of [pairs] says how
 * often a word came after another. See [pair].
 */
internal class WordCounts(val words: List<String>, val chances: DoubleArray, val pairs: LongArray) {
    companion object {
        private const val INDEX_BITS = 24
        private const val INDEX_MASK = (1L shl INDEX_BITS) - 1

        /** [left] and [right] are positions in [words]. P(right | left) = 10^(−8 [code] / 255). */
        fun pair(left: Int, right: Int, code: Int): Long =
            (left.toLong() shl (INDEX_BITS + 8)) or (right.toLong() shl 8) or code.toLong()

        fun left(pair: Long): Int = (pair ushr (INDEX_BITS + 8)).toInt()
        fun right(pair: Long): Int = ((pair ushr 8) and INDEX_MASK).toInt()
        fun code(pair: Long): Int = (pair and 0xFF).toInt()
    }
}

/**
 * Compiles word tables into a [PackLayout] file. It runs when the data changes, on a computer; the
 * keyboard only reads the result. [main] in PackTool.kt reads the text tables and calls it.
 */
internal class PackWriter(private val rows: List<ReadingRow>, private val counts: WordCounts) {
    private val sections = HashMap<Section, ByteArray>()

    fun write(): ByteArray {
        val syllables = rows.flatMapTo(HashSet()) { it.reading.split(' ') }.sortedWith(SyllableIndex.ORDER)
        require(syllables.size <= 0xFFFF) { "${syllables.size} syllables" }
        val syllableIds = syllables.withIndex().associate { it.value to it.index }
        sections[Section.SYLLABLES] = syllables.joinToString("\n").toByteArray()

        val words = numberWords()
        val wordIds = HashMap<String, Int>(words.size * 2)
        words.forEachIndexed { id, word -> wordIds[word.text] = id }
        writeWords(words, syllableIds)
        writeTrie(syllableIds, wordIds)
        writePairs(words.size, wordIds)
        return assemble()
    }

    private class Word(val text: String, val chance: Double, var known: Boolean) {
        val readings = ArrayList<String>(1)
    }

    /** All words, the most frequent first. */
    private fun numberWords(): List<Word> {
        val words = LinkedHashMap<String, Word>()
        counts.words.forEachIndexed { index, text ->
            val chance = counts.chances[index]
            require(chance > 0) { "$text has probability $chance" }
            require(words.put(text, Word(text, chance, known = true)) == null) { "$text is listed twice" }
        }
        for (row in rows) {
            val word = words.getOrPut(row.text) { Word(row.text, WordTable.UNSEEN.toDouble(), known = false) }
            if (!row.supplement) word.known = true
            if (row.reading !in word.readings) word.readings += row.reading
        }
        return words.values.sortedWith(compareByDescending<Word> { it.chance }.thenBy { it.text })
    }

    private fun writeWords(words: List<Word>, syllableIds: Map<String, Int>) {
        val offsets = bytes(4 * (words.size + 1))
        val chances = bytes(4 * words.size)
        val records = ByteArrayOutputStream()
        for (word in words) {
            offsets.putInt(records.size())
            chances.putFloat(word.chance.toFloat())
            val readings = word.readings.map { it.split(' ') }
            require(word.text.length <= 0xFF && readings.size <= 0xFF && readings.all { it.size <= 0xFF }) { word.text }
            val record = bytes(3 + 2 * word.text.length + readings.sumOf { 1 + 2 * it.size })
            record.put(if (word.known) WordTable.KNOWN.toByte() else 0)
            record.put(word.text.length.toByte())
            word.text.forEach { record.putChar(it) }
            record.put(readings.size.toByte())
            for (reading in readings) {
                record.put(reading.size.toByte())
                reading.forEach { record.putShort(syllableIds.getValue(it).toShort()) }
            }
            records.write(record.array())
        }
        offsets.putInt(records.size())
        val byText = bytes(4 * words.size)
        words.indices.sortedBy { words[it].text }.forEach { byText.putInt(it) }
        sections[Section.WORD_OFFSETS] = offsets.array()
        sections[Section.WORD_CHANCES] = chances.array()
        sections[Section.WORD_RECORDS] = records.toByteArray()
        sections[Section.WORDS_BY_TEXT] = byText.array()
    }

    private class Entry(val syllables: IntArray, val word: Int, val score: Float, val flags: Int)

    /** Numbers the nodes level by level, so the children of one node follow each other. */
    private fun writeTrie(syllableIds: Map<String, Int>, wordIds: Map<String, Int>) {
        val entries = rows.mapNotNull { row ->
            val syllables = row.reading.split(' ').map { syllableIds.getValue(it) }.toIntArray()
            if (syllables.size > ReadingTrie.MAX_DEPTH) return@mapNotNull null
            require(row.chance > 0) { "${row.text} ${row.reading} has probability ${row.chance}" }
            val score = ln(row.chance).toFloat()
            val flags = (if (row.rare) ReadingTrie.RARE else 0) or (if (row.supplement) ReadingTrie.SUPPLEMENT else 0)
            val word = wordIds.getValue(row.text)
            Entry(syllables, word, score, flags)
        }.sortedWith { a, b -> compareSyllables(a.syllables, b.syllables).takeIf { it != 0 } ?: a.word.compareTo(b.word) }

        class Node(val syllable: Int, val from: Int, val until: Int, val depth: Int)

        val nodes = ArrayList<Node>()
        nodes += Node(0, 0, entries.size, 0)
        val ranges = ArrayList<Int>()
        val ordered = ArrayList<Entry>(entries.size)
        var next = 0
        while (next < nodes.size) {
            val node = nodes[next++]
            ranges += nodes.size
            ranges += ordered.size
            var at = node.from
            while (at < node.until && entries[at].syllables.size == node.depth) ordered += entries[at++]
            while (at < node.until) {
                val syllable = entries[at].syllables[node.depth]
                val from = at
                while (at < node.until && entries[at].syllables[node.depth] == syllable) at++
                nodes += Node(syllable, from, at, node.depth + 1)
            }
        }
        ranges += nodes.size
        ranges += ordered.size

        sections[Section.NODE_SYLLABLES] = bytes(2 * nodes.size).also { out -> nodes.forEach { out.putShort(it.syllable.toShort()) } }.array()
        sections[Section.NODE_RANGES] = bytes(4 * ranges.size).also { out -> ranges.forEach { out.putInt(it) } }.array()
        sections[Section.ENTRIES] = bytes(ReadingTrie.ENTRY_BYTES * ordered.size).also { out ->
            for (entry in ordered) out.putInt(entry.word or entry.flags).putFloat(entry.score)
        }.array()
    }

    private fun compareSyllables(a: IntArray, b: IntArray): Int {
        for (index in 0 until minOf(a.size, b.size)) if (a[index] != b[index]) return a[index].compareTo(b[index])
        return a.size.compareTo(b.size)
    }

    private fun writePairs(words: Int, wordIds: Map<String, Int>) {
        val newId = IntArray(counts.words.size) { wordIds.getValue(counts.words[it]) }
        val sorted = LongArray(counts.pairs.size) {
            val pair = counts.pairs[it]
            WordCounts.pair(newId[WordCounts.left(pair)], newId[WordCounts.right(pair)], WordCounts.code(pair))
        }
        sorted.sort()
        val starts = bytes(4 * (words + 1))
        val rows = ByteArrayOutputStream()
        var at = 0
        for (left in 0 until words) {
            starts.putInt(starts.capacity() + rows.size())
            val from = at
            while (at < sorted.size && WordCounts.left(sorted[at]) == left) at++
            if (at > from) writeRow(sorted, from, at, rows)
        }
        starts.putInt(starts.capacity() + rows.size())
        sections[Section.PAIRS] = starts.array() + rows.toByteArray()
    }

    private fun writeRow(pairs: LongArray, from: Int, until: Int, out: ByteArrayOutputStream) {
        val blocks = (until - from + PairTable.BLOCK - 1) / PairTable.BLOCK
        val head = bytes(4 + 8 * blocks)
        val body = ByteArrayOutputStream()
        head.putInt(until - from)
        for (block in 0 until blocks) {
            val first = from + block * PairTable.BLOCK
            head.putInt(WordCounts.right(pairs[first])).putInt(head.capacity() + body.size())
            body.write(WordCounts.code(pairs[first]))
            for (index in first + 1 until minOf(first + PairTable.BLOCK, until)) {
                var distance = WordCounts.right(pairs[index]) - WordCounts.right(pairs[index - 1])
                require(distance > 0) { "a pair is listed twice" }
                while (distance > 0x7F) {
                    body.write((distance and 0x7F) or 0x80)
                    distance = distance ushr 7
                }
                body.write(distance)
                body.write(WordCounts.code(pairs[index]))
            }
        }
        out.write(head.array())
        body.writeTo(out)
    }

    private fun assemble(): ByteArray {
        var end = PackLayout.HEADER_BYTES
        val offsets = Section.entries.map { section ->
            val start = (end + PackLayout.ALIGNMENT - 1) / PackLayout.ALIGNMENT * PackLayout.ALIGNMENT
            end = start + sections.getValue(section).size
            start
        }
        val file = bytes(end)
        file.putInt(PackLayout.MAGIC).putInt(PackLayout.VERSION).putInt(0).putInt(Section.entries.size)
        Section.entries.forEach { file.putInt(offsets[it.ordinal]).putInt(sections.getValue(it).size) }
        Section.entries.forEach { sections.getValue(it).copyInto(file.array(), offsets[it.ordinal]) }
        file.putInt(8, PackLayout.checksum(file))
        return file.array()
    }

    private fun bytes(size: Int): ByteBuffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
}
