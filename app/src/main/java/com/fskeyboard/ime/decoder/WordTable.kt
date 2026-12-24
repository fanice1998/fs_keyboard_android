package com.fskeyboard.ime.decoder

import java.nio.ByteBuffer

/**
 * Every word by id: its text, P(word) and its readings.
 *
 * Record: flags (byte), text length in chars (byte), the chars, the number of readings (byte), then per
 * reading its length (byte) and syllable ids (short each).
 *
 * Reads only by position, so any thread may use it.
 */
internal class WordTable(
    private val offsets: ByteBuffer,
    private val records: ByteBuffer,
    private val chances: ByteBuffer,
    private val byText: ByteBuffer,
) {
    val size: Int = chances.capacity() / Float.SIZE_BYTES

    /** P(word), [UNSEEN] for a word the language model never saw. */
    fun chance(id: Int): Float = chances.getFloat(id * Float.SIZE_BYTES)

    fun text(id: Int): String {
        val at = record(id)
        return String(CharArray(length(at)) { charAt(at, it) })
    }

    /** False for a word that only the supplement list has. It cannot stand in front of another. */
    fun isKnown(id: Int): Boolean = records.get(record(id)).toInt() and KNOWN != 0

    /** The readings of the word as syllable ids. */
    fun readings(id: Int): List<IntArray> {
        val at = record(id)
        var next = at + 2 + 2 * length(at)
        return List(records.get(next++).toInt() and 0xFF) {
            val syllables = records.get(next++).toInt() and 0xFF
            IntArray(syllables) { records.getShort(next + 2 * it).toInt() and 0xFFFF }.also { next += 2 * syllables }
        }
    }

    /** The id of [text], or -1. */
    fun find(text: CharSequence): Int {
        val at = firstNotBefore(text)
        if (at == size) return -1
        val id = atRank(at)
        return if (compare(id, text) == 0) id else -1
    }

    /** The ids of all words that start with [prefix], itself included, in the order of their text. */
    fun startingWith(prefix: String): IntArray {
        val from = firstNotBefore(prefix)
        var low = from
        var high = size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (startsWith(atRank(middle), prefix)) low = middle + 1 else high = middle
        }
        return IntArray(low - from) { atRank(from + it) }
    }

    private fun firstNotBefore(text: CharSequence): Int {
        var low = 0
        var high = size
        while (low < high) {
            val middle = (low + high) ushr 1
            if (compare(atRank(middle), text) < 0) low = middle + 1 else high = middle
        }
        return low
    }

    /** By UTF-16 code unit, like [String.compareTo], which is how [PackWriter] sorts. */
    private fun compare(id: Int, text: CharSequence): Int {
        val at = record(id)
        val length = length(at)
        for (index in 0 until minOf(length, text.length)) {
            val order = charAt(at, index).compareTo(text[index])
            if (order != 0) return order
        }
        return length - text.length
    }

    private fun startsWith(id: Int, prefix: String): Boolean {
        val at = record(id)
        return length(at) >= prefix.length && prefix.indices.all { charAt(at, it) == prefix[it] }
    }

    private fun atRank(rank: Int): Int = byText.getInt(rank * Int.SIZE_BYTES)

    private fun record(id: Int): Int = offsets.getInt(id * Int.SIZE_BYTES)

    private fun length(record: Int): Int = records.get(record + 1).toInt() and 0xFF

    private fun charAt(record: Int, index: Int): Char = records.getChar(record + 2 + 2 * index)

    companion object {
        /** P(word) of a word that was never seen. */
        const val UNSEEN = 1e-8f

        /** Record flag of a word that is in the language model or in the main list. */
        const val KNOWN = 1
    }
}
