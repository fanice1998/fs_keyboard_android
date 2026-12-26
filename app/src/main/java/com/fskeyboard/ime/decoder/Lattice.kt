package com.fskeyboard.ime.decoder

import kotlin.math.ln

/**
 * All ways to cut a reading into words, as one [Column] per place, scored left to right.
 *
 * It keeps the columns of the last reading. The next key mostly changes only the end, so only the columns
 * from the first difference on are built again. One instance belongs to one thread.
 */
internal class Lattice(
    private val pack: WordPack,
    private val boosts: WordBoosts,
    private val marks: Marks,
) {
    /** Which words are marked, see [Column]. */
    enum class Marks {
        /** Rare words. The others leave them out. */
        RARE,

        /** Words that take a slip. Nearly any keys can be read with slips, so hopeless paths are left early. */
        SLIPS,

        NONE,
    }

    private var columns = ArrayList<Column>()
    private var steps = Steps(emptyList(), abbreviated = false)
    private val found = WordBuffer()
    private val root = Frontier.root(pack.readings)
    private var hits = IntArray(0)
    private var codes = ByteArray(0)
    private var wanted = IntArray(0)

    /** The columns of [reading] behind the word [front], one more than there are places. */
    fun build(reading: Steps, front: Int): List<Column> {
        var same = 0
        if (columns.isNotEmpty() && columns[0].words[0] == front && steps.abbreviated == reading.abbreviated) {
            same = 1
            while (same < columns.size && same <= reading.into.size && steps.into[same - 1] == reading.into[same - 1]) same++
        }
        // A new list: a caller may still hold the old one.
        columns = ArrayList(columns.subList(0, same))
        steps = reading
        if (columns.isEmpty()) columns += Column.front(front)
        for (end in columns.size..reading.into.size) columns += column(end)
        return columns
    }

    private fun column(end: Int): Column {
        val floor = floor(end)
        val reached = nodesTo(end, floor)
        found.clear()
        val spans = reached.map { (start, nodes) ->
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
                column.places[index] = found.place[index]
                column.own[index] = found.own[index]
            }
            if (span.count > 0) score(column, span, columns[span.start], floor)
        }
        return column
    }

    /**
     * Going on only lowers a score. So a path that is worse than this at an earlier place would still be [HOPELESS]
     * behind the best one when it gets to [end].
     */
    private fun floor(end: Int): FloatArray {
        val floor = FloatArray(end) { Column.NONE }
        if (marks != Marks.SLIPS) return floor
        var best = Column.NONE
        for (place in end - 1 downTo 0) {
            best = maxOf(best, columns[place].bestScore(Column.PLAIN), columns[place].bestScore(Column.MARKED))
            floor[place] = best - HOPELESS
        }
        return floor
    }

    private fun isHopeless(place: Int, floor: FloatArray): Boolean =
        maxOf(columns[place].bestScore(Column.PLAIN), columns[place].bestScore(Column.MARKED)) < floor[place]

    /** The trie nodes that end here, by the place their word starts at. */
    private fun nodesTo(end: Int, floor: FloatArray): List<Pair<Int, Frontier>> {
        val longest = if (steps.abbreviated) ABBREVIATED_SYLLABLES else ReadingTrie.MAX_DEPTH
        val reached = java.util.TreeMap<Int, Frontier>()
        for (step in steps.into[end - 1]) {
            if (!isHopeless(step.from, floor)) advance(root, step.choices, reached.getOrPut(step.from) { Frontier() })
            for (span in columns[step.from].spans) {
                if (isHopeless(span.start, floor) || span.nodes.size == 0 || span.nodes.depth >= longest) continue
                advance(span.nodes, step.choices, reached.getOrPut(span.start) { Frontier() })
            }
        }
        reached.values.forEach { it.merge(MOST_SLIPPED_NODES) }
        return reached.map { it.key to it.value }
    }

    private fun advance(from: Frontier, choices: List<Choice>, into: Frontier) {
        for (choice in choices) {
            for (at in 0 until from.size) {
                val cost = from.costs[at] + choice.cost
                if (cost < WORST_SLIPS) continue
                pack.readings.step(from.nodes[at], choice.pattern) { child, missing ->
                    into.add(child, cost + missing, from.slips[at] || choice.slip, choice, from, at)
                }
            }
        }
    }

    /** The words of [nodes], one row per word, sorted by id. They go to [found] from [first] on. */
    private fun collect(nodes: Frontier, first: Int) {
        val readings = pack.readings
        for (index in 0 until nodes.size) {
            val node = nodes.nodes[index]
            for (entry in readings.firstEntry(node) until readings.firstEntry(node + 1)) {
                if (readings.isSupplement(entry)) continue
                val unusual = readings.isRare(entry)
                if (unusual && marks != Marks.RARE) continue
                // A new word is no reason to think that another key was meant.
                if (nodes.slips[index] && readings.isNew(entry)) continue
                val own = readings.readingScore(entry) + nodes.costs[index] + boosts.of(entry, nodes.slips[index])
                found.add(readings.word(entry), entry, own, unusual || nodes.slips[index], index)
            }
        }
        if (steps.abbreviated) {
            found.keepBest(first, ABBREVIATED_WORDS, ABBREVIATED_WORDS) { ln(pack.words.chance(it)) }
        } else if (marks == Marks.SLIPS) {
            found.keepBest(first, WORDS_BESIDE_SLIPS, SLIPPED_WORDS) { ln(pack.words.chance(it)) }
        }
        found.sortAndMerge(first)
    }

    /** Scores the words of [span] after every word of the column they start behind. */
    private fun score(column: Column, span: Column.Span, before: Column, floor: FloatArray) {
        val plain = before.bestScore(Column.PLAIN)
        val marked = before.bestScore(Column.MARKED)
        room(span.count)
        for (at in 0 until span.count) {
            val index = span.first + at
            wanted[at] = column.words[index]
            column.unlinked[index] = LanguageModel.unseenPair(pack.words.chance(wanted[at])) + column.own[index]
            reach(column, index, plain, marked, column.unlinked[index])
        }
        val worstPlain = maxOf(plain - BEAM, floor[span.start])
        val worstMarked = maxOf(marked - BEAM, floor[span.start])
        for (left in wordsBefore(before)) {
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

    /** The words of [before] worth a look at what was seen behind them. */
    private fun wordsBefore(before: Column): Iterable<Int> {
        if (marks != Marks.SLIPS || before.size <= WORDS_BEFORE) return 0 until before.size
        return LinkedHashSet<Int>().apply {
            for (layer in Column.PLAIN..Column.MARKED) before.order(layer).let { order -> for (at in 0 until minOf(order.size, WORDS_BEFORE)) add(order[at]) }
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

        /** How far (ln) a path with slips may be behind the best one. */
        const val HOPELESS = 11f

        /** Of the ways to read the same keys with slips only the cheapest are followed, and none below this cost (ln). */
        const val MOST_SLIPPED_NODES = 160
        const val WORST_SLIPS = -16f

        /** Words kept for the same keys when slips are looked for: without a slip and with one. */
        const val WORDS_BESIDE_SLIPS = 64
        const val SLIPPED_WORDS = 24

        /** And of each kind, the words in front whose pairs are looked up. */
        const val WORDS_BEFORE = 40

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

    /** The node it hangs from, by its place in the frontier. */
    var place = IntArray(256)
        private set

    fun clear() {
        size = 0
    }

    fun add(word: Int, entry: Int, own: Float, marked: Boolean, place: Int) {
        if (size == this.word.size) grow()
        this.word[size] = word
        this.entry[size] = entry
        this.own[size] = own
        this.marked[size] = marked
        this.place[size++] = place
    }

    /** Keeps the words from [first] on that score best with [chance]: so many [plain] ones and so many [slipped] ones. */
    inline fun keepBest(first: Int, plain: Int, slipped: Int, chance: (word: Int) -> Float) {
        if (size - first <= minOf(plain, slipped)) return
        val scores = FloatArray(size - first) { chance(word[first + it]) + own[first + it] }
        val order = scores.indices.sortedByDescending { scores[it] }
        val kept = order.filter { !marked[first + it] }.take(plain) + order.filter { marked[first + it] }.take(slipped)
        rearrange(first, kept.map { first + it })
    }

    /** Sorts from [first] on by word id. A word that is there more than once stays with its best score, unmarked if it can. */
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
        val rows = order.map { Row(word[it], entry[it], own[it], marked[it], place[it]) }
        size = first
        rows.forEach { add(it.word, it.entry, it.own, it.marked, it.place) }
    }

    private class Row(val word: Int, val entry: Int, val own: Float, val marked: Boolean, val place: Int)

    private fun grow() {
        word = word.copyOf(size * 2)
        entry = entry.copyOf(size * 2)
        own = own.copyOf(size * 2)
        marked = marked.copyOf(size * 2)
        place = place.copyOf(size * 2)
    }
}
