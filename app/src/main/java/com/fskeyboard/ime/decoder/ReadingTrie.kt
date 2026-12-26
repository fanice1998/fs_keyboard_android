package com.fskeyboard.ime.decoder

import java.nio.ByteBuffer

/**
 * Words by reading. A path from [ROOT] spells a reading syllable by syllable, and the entries of its
 * last node are the words read that way. The children of a node are next to each other and sorted by
 * syllable id, so a [SyllablePattern] picks one run of them.
 *
 * Nodes and entries of added words follow behind the pack's own, below a root of their own: [roots] has both.
 *
 * Reads only by position, so any thread may use it.
 */
internal class ReadingTrie(
    private val nodeSyllables: ByteBuffer,
    private val ranges: ByteBuffer,
    private val entries: ByteBuffer,
    private val syllables: SyllableIndex,
    private val added: AddedWords? = null,
    /** The id of the first of the [added] words. */
    private val addedWords: Int = 0,
) {
    /** The numbers the added nodes and entries start at. One node number is the end of the pack's last node. */
    private val addedNodes = ranges.capacity() / RANGE_BYTES
    private val addedEntries = entries.capacity() / ENTRY_BYTES

    /** Where every word starts. */
    val roots: IntArray = if (added == null) intArrayOf(ROOT) else intArrayOf(ROOT, addedNodes)

    private val more: AddedWords get() = checkNotNull(added)

    fun syllable(node: Int): Int =
        (if (node < addedNodes) nodeSyllables.getShort(node * 2) else more.nodeSyllables[node - addedNodes]).toInt() and 0xFFFF

    fun firstChild(node: Int): Int =
        if (node < addedNodes) ranges.getInt(node * RANGE_BYTES) else addedNodes + more.firstChild[node - addedNodes]

    fun firstEntry(node: Int): Int =
        if (node < addedNodes) ranges.getInt(node * RANGE_BYTES + 4) else addedEntries + more.firstEntry[node - addedNodes]

    /** Whether [entry] is one of an added word that no trade in use has. */
    fun isNew(entry: Int): Boolean = entry >= addedEntries && !more.isTrade(more.entryWords[entry - addedEntries])

    fun word(entry: Int): Int =
        if (entry < addedEntries) entries.getInt(entry * ENTRY_BYTES) and WORD_MASK else addedWords + more.entryWords[entry - addedEntries]

    fun isRare(entry: Int): Boolean = entry < addedEntries && entries.getInt(entry * ENTRY_BYTES) and RARE != 0

    fun isSupplement(entry: Int): Boolean = entry < addedEntries && entries.getInt(entry * ENTRY_BYTES) and SUPPLEMENT != 0

    /** ln P(reading | word). */
    fun readingScore(entry: Int): Float =
        if (entry < addedEntries) entries.getFloat(entry * ENTRY_BYTES + 4) else more.entryScores[entry - addedEntries]

    /** Calls [found] with each child of [node] that [pattern] accepts and the cost of its untyped glyphs. */
    inline fun step(node: Int, pattern: SyllablePattern, found: (node: Int, cost: Float) -> Unit) {
        val end = firstChild(node + 1)
        var child = childNotBefore(node, pattern.from)
        while (child < end) {
            val syllable = syllable(child)
            if (syllable >= pattern.until) break
            val cost = syllables.cost(syllable, pattern)
            if (cost != null) found(child, cost)
            child++
        }
    }

    /** The pack's entry of [word] under the marked syllables of [reading], or -1. */
    fun entry(word: Int, reading: List<String>): Int = entry(word, IntArray(reading.size) { syllables.find(reading[it]) })

    fun entry(word: Int, reading: IntArray): Int {
        var node = ROOT
        for (syllable in reading) {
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
