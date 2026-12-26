package com.fskeyboard.ime.decoder

/**
 * A word the pack does not have: one that came after it was made, or one of a [trade] in use. [chance] is P(word)
 * and [share] is P(reading | word).
 */
internal data class AddedWord(
    val text: String,
    val reading: List<String>,
    val chance: Float,
    val share: Float = 1f,
    val trade: Boolean = false,
)

/**
 * Words on top of a pack, in memory and in the shape of its tables. Their ids go on where the pack's end, so
 * [WordTable] and [ReadingTrie] answer for both. No pair of them was ever seen.
 *
 * What cannot be typed, and what the pack has under the same reading, is left out: the pack knows better how common it is.
 * A word of a trade is only here when the pack has it at most to fill up with, see [TradeWords.of]. Of rows with the
 * same word the first says how common it is. Nothing changes later, so any thread may use it.
 */
internal class AddedWords private constructor(rows: List<AddedWord>, pack: WordPack) {
    private class Node(val syllable: Int) {
        val children = java.util.TreeMap<Int, Node>()
        val entries = ArrayList<Pair<Int, Float>>()
    }

    val texts: List<String>
    val chances: FloatArray

    /** The nodes level by level, so the children of one are next to each other. The first one is the root. */
    val nodeSyllables: ShortArray

    /** Per node, and once more behind the last: its first child and its first entry. */
    val firstChild: IntArray
    val firstEntry: IntArray

    /** Index in [texts] per entry, and ln P(reading | word). */
    val entryWords: IntArray
    val entryScores: FloatArray

    private val ids = LinkedHashMap<String, Int>()
    private val readingsById = ArrayList<MutableList<IntArray>>()
    private val trades = java.util.BitSet()

    init {
        val root = Node(-1)
        val found = ArrayList<Float>()
        for (row in rows) {
            val spelled = IntArray(row.reading.size) { pack.syllables.find(row.reading[it]) }
            if (spelled.isEmpty() || spelled.size > ReadingTrie.MAX_DEPTH || spelled.any { it < 0 }) continue
            if (!(row.chance > 0) || !(row.share > 0)) continue
            val known = if (row.trade) -1 else pack.words.find(row.text)
            if (known >= 0 && pack.readings.entry(known, spelled) >= 0) continue
            val id = ids.getOrPut(row.text) {
                found += row.chance
                readingsById += ArrayList<IntArray>()
                trades[ids.size] = row.trade
                ids.size
            }
            var node = root
            for (syllable in spelled) node = node.children.getOrPut(syllable) { Node(syllable) }
            if (node.entries.any { it.first == id }) continue
            node.entries += id to kotlin.math.ln(minOf(1f, row.share))
            readingsById[id] += spelled
        }
        texts = ids.keys.toList()
        chances = found.toFloatArray()

        val nodes = arrayListOf(root)
        val children = ArrayList<Int>()
        val starts = ArrayList<Int>()
        val entries = ArrayList<Pair<Int, Float>>()
        var at = 0
        while (at < nodes.size) {
            val node = nodes[at++]
            children += nodes.size
            nodes += node.children.values
            starts += entries.size
            entries += node.entries
        }
        nodeSyllables = ShortArray(nodes.size) { nodes[it].syllable.toShort() }
        firstChild = (children + nodes.size).toIntArray()
        firstEntry = (starts + entries.size).toIntArray()
        entryWords = IntArray(entries.size) { entries[it].first }
        entryScores = FloatArray(entries.size) { entries[it].second }
    }

    val size: Int get() = texts.size

    /** Index in [texts], or -1. */
    fun find(text: CharSequence): Int = ids[text.toString()] ?: -1

    fun readings(id: Int): List<IntArray> = readingsById[id]

    /** Whether a trade in use has the word. */
    fun isTrade(id: Int): Boolean = trades[id]

    companion object {
        /** Null when nothing is left of [rows]. The [pack] has no added words itself. */
        fun of(rows: List<AddedWord>, pack: () -> WordPack): AddedWords? =
            if (rows.isEmpty()) null else AddedWords(rows, pack()).takeIf { it.size > 0 }
    }
}
