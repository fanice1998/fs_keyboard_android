package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading

/**
 * The words that end at the same place, with the best way to get to each. A place is behind a syllable, or
 * behind a key when keys may be slips. Column 0 holds only the word in front of the reading.
 *
 * Every word has two scores, by [PLAIN] and [MARKED]: the best path that used no marked word so far, and
 * the best that used at least one. Marked are the words one search wants to see, such as those that
 * need a slip: without a score of their own they would hide behind the plain paths.
 *
 * Once built it does not change, so a longer reading with the same start uses it again.
 */
internal class Column(val end: Int, val spans: List<Span>) {
    /** Words from the place [start] to the column's end. */
    class Span(
        val start: Int,
        /** Trie nodes reached on the way, for a later column to go on from. */
        val nodes: Frontier,
        /** Index in the column of the first word. The words are sorted by id. */
        val first: Int,
        val count: Int,
    )

    val size: Int = spans.sumOf { it.count }
    val words = IntArray(size)
    val entries = IntArray(size)
    val starts = IntArray(size)
    val marked = BooleanArray(size)

    /** Where in the nodes of its span each word was found. */
    val places = IntArray(size)

    /** Score without the word before: ln P(reading | word), untyped glyphs and slips. */
    val own = FloatArray(size)

    /** Score after a word that was never seen in front of it, [own] included. */
    val unlinked = FloatArray(size)

    val best = Array(2) { FloatArray(size) { NONE } }

    /** The words before that were seen in front of this word: a list per word, linked by [linkNext]. */
    val linkHead = IntArray(size) { -1 }
    var linkNext = IntArray(size)
        private set
    var linkFrom = IntArray(size)
        private set
    var linkScore = FloatArray(size)
        private set
    private var links = 0

    /** The words by falling score, per layer. */
    private val orders = arrayOfNulls<IntArray>(2)

    /** [from] is the index of the word before in the column at [starts]. [score] is the whole step. */
    fun link(word: Int, from: Int, score: Float) {
        if (links == linkNext.size) {
            val room = maxOf(16, links * 2)
            linkNext = linkNext.copyOf(room)
            linkFrom = linkFrom.copyOf(room)
            linkScore = linkScore.copyOf(room)
        }
        linkNext[links] = linkHead[word]
        linkFrom[links] = from
        linkScore[links] = score
        linkHead[word] = links++
    }

    fun spanFrom(start: Int): Span? = spans.firstOrNull { it.start == start }

    /** The syllables [word] was read by. */
    fun syllables(word: Int): List<SyllableReading> {
        val found = ArrayList<SyllableReading>()
        var nodes = checkNotNull(spanFrom(starts[word])).nodes
        var at = places[word]
        while (true) {
            found += (nodes.choices[at] ?: break).syllable
            val before = nodes.before[at] ?: break
            at = nodes.beforeAt[at]
            nodes = before
        }
        return found.asReversed()
    }

    fun bestScore(layer: Int): Float = order(layer).firstOrNull()?.let { best[layer][it] } ?: NONE

    /** The words that [layer] can reach, best first. */
    fun order(layer: Int): IntArray = orders[layer] ?: run {
        val scores = best[layer]
        // The score decides, the index breaks ties, in one long per word.
        val keys = LongArray(size) { (descending(scores[it]).toLong() shl 32) or it.toLong() }
        keys.sort()
        val reached = keys.count { scores[it.toInt()] > NONE }
        IntArray(reached) { keys[it].toInt() }.also { orders[layer] = it }
    }

    companion object {
        const val PLAIN = 0
        const val MARKED = 1
        const val NONE = Float.NEGATIVE_INFINITY

        /** An int that sorts the other way round than [score]. */
        private fun descending(score: Float): Int {
            val bits = score.toRawBits()
            return if (bits >= 0) bits.inv() and Int.MAX_VALUE or Int.MIN_VALUE else bits and Int.MAX_VALUE
        }

        /** The column in front of the reading. [word] is the id of the word there, -1 for one nobody knows. */
        fun front(word: Int): Column = Column(0, listOf(Span(0, Frontier(), 0, 1))).apply {
            words[0] = word
            entries[0] = -1
            best[PLAIN][0] = 0f
        }
    }
}

/**
 * Trie nodes reached from one place to another. Each has the cost so far, whether it took a slip, and the
 * node and syllable it was reached by. A node is there at most once with a slip and once without.
 */
internal class Frontier {
    var size = 0
        private set

    /** Syllables of the shortest way here. */
    var depth = Int.MAX_VALUE
        private set
    var nodes = IntArray(8)
        private set
    var costs = FloatArray(8)
        private set
    var slips = BooleanArray(8)
        private set
    var choices = arrayOfNulls<Choice>(8)
        private set
    var before = arrayOfNulls<Frontier>(8)
        private set
    var beforeAt = IntArray(8)
        private set

    fun add(node: Int, cost: Float, slip: Boolean, choice: Choice?, from: Frontier?, at: Int) {
        if (size == nodes.size) grow()
        nodes[size] = node
        costs[size] = cost
        slips[size] = slip
        choices[size] = choice
        before[size] = from
        beforeAt[size++] = at
        depth = minOf(depth, if (from == null) 0 else from.depth + 1)
    }

    /** Leaves the cheapest way to each node, and of those with a slip only the [most] cheapest. */
    fun merge(most: Int) {
        if (size < 2) return
        val order = (0 until size).sortedWith(compareBy<Int> { slips[it] }.thenByDescending { costs[it] })
        val seen = HashSet<Int>(size * 2)
        var room = most
        val kept = order.filter { seen.add(nodes[it] * 2 + if (slips[it]) 1 else 0) && (!slips[it] || room-- > 0) }
        nodes = IntArray(kept.size) { nodes[kept[it]] }
        costs = FloatArray(kept.size) { costs[kept[it]] }
        slips = BooleanArray(kept.size) { slips[kept[it]] }
        choices = Array(kept.size) { choices[kept[it]] }
        before = Array(kept.size) { before[kept[it]] }
        beforeAt = IntArray(kept.size) { beforeAt[kept[it]] }
        size = kept.size
    }

    private fun grow() {
        val room = maxOf(8, size * 2)
        nodes = nodes.copyOf(room)
        costs = costs.copyOf(room)
        slips = slips.copyOf(room)
        choices = choices.copyOf(room)
        before = before.copyOf(room)
        beforeAt = beforeAt.copyOf(room)
    }

    companion object {
        /** Where every word starts. */
        fun root(readings: ReadingTrie) = Frontier().apply {
            for (root in readings.roots) add(root, 0f, slip = false, choice = null, from = null, at = 0)
        }
    }
}
