package com.fskeyboard.ime.decoder

import java.nio.ByteBuffer

/**
 * Every word by id: its text, P(word) and its readings.
 *
 * Record: flags (byte), text length in chars (byte), the chars, the number of readings (byte), then per
 * reading its length (byte) and syllable ids (short each).
 *
 * Ids from [size] on are the [added] words. Reads only by position, so any thread may use it.
 */
internal class WordTable(
    private val offsets: ByteBuffer,
    private val records: ByteBuffer,
    private val chances: ByteBuffer,
    private val byText: ByteBuffer,
    private val added: AddedWords? = null,
) {
    val size: Int = chances.capacity() / Float.SIZE_BYTES

    /** With the [added] ones. */
    val count: Int get() = size + (added?.size ?: 0)

    /** P(word), [UNSEEN] for a word the language model never saw. */
    fun chance(id: Int): Float = if (id < size) chances.getFloat(id * Float.SIZE_BYTES) else more.chances[id - size]

    private val more: AddedWords get() = checkNotNull(added)

    fun text(id: Int): String {
        if (id >= size) return more.texts[id - size]
        val at = record(id)
        return String(CharArray(length(at)) { charAt(at, it) })
    }

    /**
     * False for a word that only the supplement list has, and for an added one unless a trade in use has it. It cannot
     * stand in front of another.
     */
    fun isKnown(id: Int): Boolean = if (id < size) records.get(record(id)).toInt() and KNOWN != 0 else more.isTrade(id - size)

    /** The readings of the word as syllable ids. */
    fun readings(id: Int): List<IntArray> {
        if (id >= size) return more.readings(id - size)
        val at = record(id)
        var next = at + 2 + 2 * length(at)
        return List(records.get(next++).toInt() and 0xFF) {
            val syllables = records.get(next++).toInt() and 0xFF
            IntArray(syllables) { records.getShort(next + 2 * it).toInt() and 0xFFFF }.also { next += 2 * syllables }
        }
    }

    /** The first syllable of the first reading, or -1. */
    fun firstSyllable(id: Int): Int {
        if (id >= size) return more.readings(id - size)[0][0]
        val at = record(id)
        val readings = at + 2 + 2 * length(at)
        if (records.get(readings).toInt() == 0 || records.get(readings + 1).toInt() == 0) return -1
        return records.getShort(readings + 2).toInt() and 0xFFFF
    }

    /** The id of [text], or -1. */
    fun find(text: CharSequence): Int {
        val at = firstNotBefore(text)
        val listed = if (at < size) atRank(at).takeIf { compare(it, text) == 0 } ?: -1 else -1
        val more = added?.find(text) ?: -1
        // What the pack only fills up with can still be a common word of a trade.
        val better = more >= 0 && (listed < 0 || !isKnown(listed) && isKnown(size + more))
        return if (better) size + more else listed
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
