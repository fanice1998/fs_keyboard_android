package com.fskeyboard.ime.decoder

import kotlin.math.ln

/**
 * All ways to cut a reading into words, as one [Column] per syllable, scored left to right.
 *
 * It keeps the columns of the last reading. The next key mostly changes only the last syllable, so only
 * the columns from the first difference on are built again. One instance belongs to one thread.
 */
internal class Lattice(
    private val pack: WordPack,
    private val boosts: WordBoosts,
    private val marks: Marks,
) {
    /** Which words are marked, see [Column]. */
    enum class Marks {
        /** Words a neighbouring key gives. Rare words are left out. */
        SWAPS,

        /** Rare words. Neighbouring keys are left out. */
        RARE,
    }

    private var columns = ArrayList<Column>()
    private var slots: List<SyllableSlot> = emptyList()
    private var abbreviated = false
    private val found = WordBuffer()
    private var hits = IntArray(0)
    private var codes = ByteArray(0)
    private var wanted = IntArray(0)

    /** The columns of [reading] behind the word [front], one more than there are syllables. */
    fun build(reading: TypedReading, front: Int): List<Column> {
        var same = 0
        if (columns.isNotEmpty() && columns[0].words[0] == front && abbreviated == reading.abbreviated) {
            same = 1
            while (same < columns.size && same <= reading.slots.size && slots[same - 1] == reading.slots[same - 1]) same++
        }
        // A new list: a caller may still hold the old one.
        columns = ArrayList(columns.subList(0, same))
        slots = reading.slots
        abbreviated = reading.abbreviated
        if (columns.isEmpty()) columns += Column.front(front)
        for (end in columns.size..slots.size) columns += column(end)
        return columns
    }

    private fun column(end: Int): Column {
        val slot = slots[end - 1]
        val before = columns[end - 1]
        val longest = if (abbreviated) ABBREVIATED_SYLLABLES else ReadingTrie.MAX_DEPTH
        found.clear()
        val spans = (maxOf(0, end - longest) until end).map { start ->
            val nodes = Frontier()
            if (start == end - 1) {
                step(ReadingTrie.ROOT, 0f, Frontier.NO_SWAP, slot, end - 1, nodes)
            } else {
                val from = before.spans[start - before.spans[0].start].nodes
                for (index in 0 until from.size) step(from.nodes[index], from.costs[index], from.swaps[index], slot, end - 1, nodes)
            }
            val first = found.size
            if (columns[start].size > 0) collect(nodes, first)
            Column.Span(start, nodes, first, found.size - first)
        }
        val column = Column(end, spans)
        for (span in spans) {
            for (index in span.first until span.first + span.count) {
                column.words[index] = found.word[index]
                column.entries[index] = found.entry[index]
                column.starts[index] = span.start
                column.marked[index] = found.marked[index]
                column.swaps[index] = found.swap[index]
                column.own[index] = found.own[index]
            }
            if (span.count > 0) score(column, span, columns[span.start])
        }
        return column
    }

    private fun step(node: Int, cost: Float, swap: Int, slot: SyllableSlot, syllable: Int, into: Frontier) {
        pack.readings.step(node, slot.typed) { child, missing -> into.add(child, cost + missing, swap) }
        if (swap != Frontier.NO_SWAP || marks != Marks.SWAPS) return
        slot.swaps.forEachIndexed { choice, other ->
            pack.readings.step(node, other.pattern) { child, missing ->
                into.add(child, cost + missing + other.cost, Frontier.swap(syllable, choice))
            }
        }
    }

    /** The words of [nodes], one row per word, sorted by id. They go to [found] from [first] on. */
    private fun collect(nodes: Frontier, first: Int) {
        val readings = pack.readings
        for (index in 0 until nodes.size) {
            val node = nodes.nodes[index]
            val swap = nodes.swaps[index]
            for (entry in readings.firstEntry(node) until readings.firstEntry(node + 1)) {
                if (readings.isSupplement(entry)) continue
                val rare = readings.isRare(entry)
                if (rare && marks != Marks.RARE) continue
                val own = readings.readingScore(entry) + nodes.costs[index] + boosts.of(entry)
                found.add(readings.word(entry), entry, own, rare || swap != Frontier.NO_SWAP, swap)
            }
        }
        if (abbreviated) found.keepBest(first, ABBREVIATED_WORDS) { ln(pack.words.chance(it)) }
        found.sortAndMerge(first)
    }

    /** Scores the words of [span] after every word of the column they start behind. */
    private fun score(column: Column, span: Column.Span, before: Column) {
        val plain = before.bestScore(Column.PLAIN)
        val marked = before.bestScore(Column.MARKED)
        room(span.count)
        for (at in 0 until span.count) {
            val index = span.first + at
            wanted[at] = column.words[index]
            column.unlinked[index] = LanguageModel.unseenPair(pack.words.chance(wanted[at])) + column.own[index]
            reach(column, index, plain, marked, column.unlinked[index])
        }
        val worstPlain = plain - BEAM
        val worstMarked = marked - BEAM
        for (left in 0 until before.size) {
            val leftPlain = before.best[Column.PLAIN][left]
            val leftMarked = before.best[Column.MARKED][left]
            if (!(leftPlain > worstPlain || leftMarked > worstMarked)) continue
            val count = pack.pairs.find(before.words[left], wanted, span.count, hits, codes)
            for (hit in 0 until count) {
                val index = span.first + hits[hit]
                val step = LanguageModel.pair(PairTable.chance(codes[hit]), pack.words.chance(wanted[hits[hit]])) + column.own[index]
                column.link(index, left, step)
                reach(column, index, leftPlain, leftMarked, step)
            }
        }
    }

    private fun reach(column: Column, index: Int, plain: Float, marked: Float, step: Float) {
        if (column.marked[index]) {
            raise(column.best[Column.MARKED], index, maxOf(plain, marked) + step)
        } else {
            raise(column.best[Column.PLAIN], index, plain + step)
            raise(column.best[Column.MARKED], index, marked + step)
        }
    }

    private fun raise(scores: FloatArray, index: Int, score: Float) {
        if (score > scores[index]) scores[index] = score
    }

    private fun room(count: Int) {
        if (count <= wanted.size) return
        wanted = IntArray(count * 2)
        hits = IntArray(count * 2)
        codes = ByteArray(count * 2)
    }

    companion object {
        /** When some words were typed by their 聲母, each span keeps only its most common words. */
        const val ABBREVIATED_WORDS = 24
        const val ABBREVIATED_SYLLABLES = 6

        /** A word this far (ln) behind the best one of its column is not looked up in the pair table. */
        const val BEAM = 12f
    }
}

/** The words of one column while they are collected. */
private class WordBuffer {
    var size = 0
        private set
    var word = IntArray(256)
        private set
    var entry = IntArray(256)
        private set
    var own = FloatArray(256)
        private set
    var marked = BooleanArray(256)
        private set
    var swap = IntArray(256)
        private set

    fun clear() {
        size = 0
    }

    fun add(word: Int, entry: Int, own: Float, marked: Boolean, swap: Int) {
        if (size == this.word.size) grow()
        this.word[size] = word
        this.entry[size] = entry
        this.own[size] = own
        this.marked[size] = marked
        this.swap[size++] = swap
    }

    /** Keeps the [count] words from [first] on that score best with [chance], of the plain and the marked ones each. */
    inline fun keepBest(first: Int, count: Int, chance: (word: Int) -> Float) {
        if (size - first <= count) return
        val scores = FloatArray(size - first) { chance(word[first + it]) + own[first + it] }
        val order = scores.indices.sortedByDescending { scores[it] }
        val kept = order.filter { !marked[first + it] }.take(count) + order.filter { marked[first + it] }.take(count)
        rearrange(first, kept.map { first + it })
    }

    /** Sorts from [first] on by word id. A word that is there more than once stays with its best score, unswapped if it can. */
    fun sortAndMerge(first: Int) {
        val keys = LongArray(size - first) { (word[first + it].toLong() shl 32) or (first + it).toLong() }
        keys.sort()
        val kept = ArrayList<Int>(keys.size)
        for (key in keys) {
            val index = key.toInt()
            val last = kept.lastOrNull()
            when {
                last == null || word[last] != word[index] -> kept += index
                isBetter(index, last) -> kept[kept.lastIndex] = index
            }
        }
        rearrange(first, kept)
    }

    private fun isBetter(a: Int, b: Int): Boolean = if (marked[a] != marked[b]) marked[b] else own[a] > own[b]

    fun rearrange(first: Int, order: List<Int>) {
        val rows = order.map { Row(word[it], entry[it], own[it], marked[it], swap[it]) }
        size = first
        rows.forEach { add(it.word, it.entry, it.own, it.marked, it.swap) }
    }

    private class Row(val word: Int, val entry: Int, val own: Float, val marked: Boolean, val swap: Int)

    private fun grow() {
        word = word.copyOf(size * 2)
        entry = entry.copyOf(size * 2)
        own = own.copyOf(size * 2)
        marked = marked.copyOf(size * 2)
        swap = swap.copyOf(size * 2)
    }
}
