package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.keyboard.ZhuyinTone
import java.nio.ByteBuffer

/**
 * Words by reading. A path from [ROOT] spells a reading syllable by syllable, and the entries of its
 * last node are the words read that way. The children of a node are next to each other and sorted by
 * syllable id, so a [SyllablePattern] picks one run of them.
 *
 * Reads only by position, so any thread may use it.
 */
internal class ReadingTrie(
    private val nodeSyllables: ByteBuffer,
    private val ranges: ByteBuffer,
    private val entries: ByteBuffer,
    private val syllables: SyllableIndex,
) {
    fun syllable(node: Int): Int = nodeSyllables.getShort(node * 2).toInt() and 0xFFFF

    fun firstChild(node: Int): Int = ranges.getInt(node * RANGE_BYTES)

    fun firstEntry(node: Int): Int = ranges.getInt(node * RANGE_BYTES + 4)

    fun word(entry: Int): Int = entries.getInt(entry * ENTRY_BYTES) and WORD_MASK

    fun isRare(entry: Int): Boolean = entries.getInt(entry * ENTRY_BYTES) and RARE != 0

    fun isSupplement(entry: Int): Boolean = entries.getInt(entry * ENTRY_BYTES) and SUPPLEMENT != 0

    /** ln P(reading | word). */
    fun readingScore(entry: Int): Float = entries.getFloat(entry * ENTRY_BYTES + 4)

    /** Calls [found] with each child of [node] that [pattern] accepts and the cost of its untyped glyphs. */
    inline fun step(node: Int, pattern: SyllablePattern, found: (node: Int, cost: Float) -> Unit) {
        val end = firstChild(node + 1)
        var child = childNotBefore(node, pattern.from)
        while (child < end) {
            val syllable = syllable(child)
            if (syllable >= pattern.until) break
            if (pattern.tone == ZhuyinTone.NONE || syllables.tone(syllable) == pattern.tone) {
                val missing = if (pattern.typedGlyphs == SyllablePattern.FREE) 0 else syllables.glyphs(syllable) - pattern.typedGlyphs
                found(child, -SyllablePattern.MISSING_GLYPH * missing)
            }
            child++
        }
    }

    /** The entry of [word] under the marked syllables of [reading], or -1. */
    fun entry(word: Int, reading: List<String>): Int {
        var node = ROOT
        for (marked in reading) {
            val syllable = syllables.find(marked)
            if (syllable < 0) return -1
            val child = childNotBefore(node, syllable)
            if (child >= firstChild(node + 1) || syllable(child) != syllable) return -1
            node = child
        }
        return (firstEntry(node) until firstEntry(node + 1)).firstOrNull { word(it) == word } ?: -1
    }

    fun childNotBefore(node: Int, syllable: Int): Int {
        var low = firstChild(node)
        var high = firstChild(node + 1)
        while (low < high) {
            val middle = (low + high) ushr 1
            if (syllable(middle) < syllable) low = middle + 1 else high = middle
        }
        return low
    }

    companion object {
        const val ROOT = 0

        /** Syllables of the longest word. */
        const val MAX_DEPTH = 8

        const val RANGE_BYTES = 8
        const val ENTRY_BYTES = 8

        /** An unusual word or writing. */
        const val RARE = 1 shl 31

        /** From the second list: only fills up a short row. */
        const val SUPPLEMENT = 1 shl 30

        const val WORD_MASK = SUPPLEMENT - 1
    }
}
