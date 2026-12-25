package com.fskeyboard.ime.glide

import kotlin.math.ln

/**
 * Reads one stretch of a glide over the English keys as one word. The way through the letters of every word is
 * compared with the path as a whole, because English words run through keys that say nothing, like the
 * middle of "pot". The space bar tells words apart, so a path never holds two.
 *
 * [words] have their counts. It has no state besides them, so any thread may ask.
 */
internal class EnglishGlide(words: Iterable<Pair<String, Int>>, private val keys: Map<Char, Spot>) {
    private class Word(val text: String, val letters: String, val chance: Float)

    private val words: List<Word>

    init {
        val all = words.sumOf { it.second.toDouble() }.coerceAtLeast(1.0)
        this.words = words.mapNotNull { (text, count) -> if (count > 0) word(text, ln(count / all).toFloat()) else null }
    }

    /** Null when some letter has no key. An apostrophe has none on the way, so it does not count. */
    private fun word(text: String, chance: Float): Word? {
        val letters = text.lowercase().filter { it != '\'' && it != '-' }
        return if (letters.isEmpty() || letters.any { it !in 'a'..'z' || it !in keys }) null else Word(text, letters, chance)
    }

    /**
     * Up to [limit] words, best first; none when nothing fits. [fromSpace] and [toSpace] say that the path
     * comes from the space bar or ends on it, so a part of it belongs to no letter. The user's [own] words count
     * like fairly common ones.
     */
    fun read(path: GlidePath, fromSpace: Boolean, toSpace: Boolean, limit: Int = LIMIT, own: List<String> = emptyList()): List<String> {
        if (path.length < SHORTEST) return emptyList()
        val drawn = path.even(POINTS)
        val away = FloatArray(LETTERS) { letter ->
            val key = keys['a' + letter] ?: return@FloatArray Float.MAX_VALUE
            (0 until POINTS).minOf { GlidePath.distance(Spot(drawn.x[it], drawn.y[it]), key) }
        }
        val found = ArrayList<Pair<String, Float>>()
        for (word in own.mapNotNull { word(it, OWN_CHANCE) } + words) {
            // A double letter by itself, like "oo", is no glide.
            if (!fromSpace && !toSpace && word.letters.all { it == word.letters[0] }) continue
            if (word.letters.any { away[it - 'a'] > REACH }) continue
            val shape = shape(word.letters, path, fromSpace, toSpace)
            val cost = cost(drawn, path.length, shape, word.letters.length)
            if (cost > WORST) found += word.text to cost + word.chance * CHANCE_WEIGHT
        }
        return found.sortedByDescending { it.second }.map { it.first }.distinctBy { it.lowercase() }.take(limit)
    }

    /** The straight way over the keys of a word, and the way from and to the space bar as the finger took it. */
    private fun shape(letters: String, path: GlidePath, fromSpace: Boolean, toSpace: Boolean): GlidePath {
        val spots = ArrayList<Spot>(letters.length + 2)
        if (fromSpace) spots += path.first
        for (letter in letters) spots += keys.getValue(letter)
        if (toSpace) spots += path.last
        return GlidePath.of(spots)
    }

    /** ln, below 0. Each letter counts once, the way between them as much as they do. */
    private fun cost(drawn: GlidePath, length: Float, shape: GlidePath, letters: Int): Float {
        val start = GlidePath.distance(drawn.first, shape.first)
        val end = GlidePath.distance(drawn.last, shape.last)
        if (start > FURTHEST_END || end > FURTHEST_END) return Float.NEGATIVE_INFINITY
        if (length > shape.length * 1.5f + 0.8f || shape.length > length * 1.5f + 0.8f) return Float.NEGATIVE_INFINITY
        val wanted = shape.even(POINTS)
        var off = 0f
        for (at in 0 until POINTS) {
            val dx = drawn.x[at] - wanted.x[at]
            val dy = drawn.y[at] - wanted.y[at]
            off += dx * dx + dy * dy
        }
        return -(off / POINTS * (minOf(letters, MOST_LETTERS) + 0.5f) + ENDS * (start * start + end * end)) / (2 * SPREAD * SPREAD)
    }

    companion object {
        const val LIMIT = 8

        /** A shorter way is a tap, in keys. */
        const val SHORTEST = 0.5f

        private const val POINTS = 24
        private const val LETTERS = 26
        private const val REACH = 1.3f
        private const val FURTHEST_END = 1.5f
        private const val SPREAD = 0.38f
        private const val ENDS = 0.6f
        private const val MOST_LETTERS = 8
        private const val WORST = -14f
        private const val OWN_CHANCE = -9f
        private const val CHANCE_WEIGHT = 0.6f
    }
}
