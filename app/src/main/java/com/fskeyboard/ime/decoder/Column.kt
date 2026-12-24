package com.fskeyboard.ime.decoder

/**
 * The words that end after the same syllable, with the best way to get to each. Column 0 holds only
 * the word in front of the reading.
 *
 * Every word has two scores, by [PLAIN] and [MARKED]: the best path that used no marked word so far, and
 * the best that used at least one. Marked are the words one search wants to see, such as those a
 * neighbouring key gives: without a score of their own they would hide behind the plain paths.
 *
 * Once built it does not change, so a longer reading with the same start uses it again.
 */
internal class Column(val end: Int, val spans: List<Span>) {
    /** Words that cover the syllables from [start] to the column's end. */
    class Span(
        val start: Int,
        /** Trie nodes of these syllables, for the next column to go on from. */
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

    /** The syllable that was swapped and which of its swaps, see [Frontier.swap]. */
    val swaps = IntArray(size)

    /** Score without the word before: ln P(reading | word), untyped glyphs and swaps. */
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
            swaps[0] = Frontier.NO_SWAP
            best[PLAIN][0] = 0f
        }
    }
}

/** Trie nodes reached by the same typed syllables, with the cost so far and the one swap used, if any. */
internal class Frontier {
    var size = 0
        private set
    var nodes = IntArray(8)
        private set
    var costs = FloatArray(8)
        private set
    var swaps = IntArray(8)
        private set

    fun add(node: Int, cost: Float, swap: Int) {
        if (size == nodes.size) {
            nodes = nodes.copyOf(size * 2)
            costs = costs.copyOf(size * 2)
            swaps = swaps.copyOf(size * 2)
        }
        nodes[size] = node
        costs[size] = cost
        swaps[size++] = swap
    }

    companion object {
        const val NO_SWAP = -1
        private const val SWAP_BITS = 8

        fun swap(syllable: Int, choice: Int): Int = (syllable shl SWAP_BITS) or choice
        fun swapSyllable(swap: Int): Int = swap shr SWAP_BITS
        fun swapChoice(swap: Int): Int = swap and ((1 shl SWAP_BITS) - 1)
    }
}
