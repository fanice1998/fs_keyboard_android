package com.fskeyboard.ime.emoji

import java.io.Reader

/** An emoji found by [EmojiSearch], and the word that found it. */
internal data class EmojiHit(val emoji: String, val word: String)

/**
 * Finds emoji by a word, from the list tools/build-emoji-words.py writes to assets/emoji_words.tsv.
 *
 * The query is what the letter keys type, unfinished or not: bopomofo with or without tones ("ㄎㄞㄒㄧㄣ",
 * "ㄎㄒ"), Latin letters ("hap") or Hanzi. Bopomofo is matched against the reading of the words, so
 * nothing has to be picked from a candidate row first. A space after a syllable is the first tone.
 */
internal class EmojiSearch private constructor(
    private val emoji: List<String>,
    private val words: List<Word>,
) {
    private class Word(
        val text: String,
        val readings: List<List<String>>,
        /** Emoji numbers from our own list, by name and by keyword, the best first. */
        val lists: List<IntArray>,
    )

    /** How a word fits: [grade] from the constants below, [missing] what is left to type. */
    private data class Fit(val grade: Int, val missing: Int) : Comparable<Fit> {
        override fun compareTo(other: Fit): Int = compareValuesBy(this, other, Fit::grade, Fit::missing)
    }

    private class Found(val fit: Fit, val kind: Int, val recent: Int, val place: Int, val word: String)

    /**
     * The emoji for [query], the best first. [history] is the emoji used lately, the latest first. It
     * decides between emoji that fit equally well. [canShow] leaves out what the phone has no picture for.
     */
    fun find(
        query: String,
        history: List<String> = emptyList(),
        limit: Int = 60,
        canShow: (String) -> Boolean = { true },
    ): List<EmojiHit> {
        val typed = normalize(query)
        if (typed.isEmpty()) return emptyList()
        var found = collect(typed, history)
        if (typed.length > 3 && typed.endsWith("s")) found = merge(found, collect(typed.dropLast(1), history))
        if (found.isEmpty() && ' ' in typed && !isBopomofo(typed)) found = collectEach(typed.split(' '), history)
        return found.entries.asSequence()
            .sortedWith(compareBy(ORDER) { it.value })
            .filter { canShow(emoji[it.key]) }
            .take(limit)
            .map { EmojiHit(emoji[it.key], it.value.word) }
            .toList()
    }

    private fun collect(typed: String, history: List<String>): Map<Int, Found> {
        val recent = HashMap<String, Int>()
        history.forEachIndexed { index, item -> recent.putIfAbsent(item, index) }
        val bopomofo = isBopomofo(typed)
        val best = HashMap<Int, Found>()
        for (word in words) {
            val fit = (if (bopomofo) fitReading(word, typed) else fitText(word.text, typed)) ?: continue
            word.lists.forEachIndexed { kind, numbers ->
                numbers.forEachIndexed { place, number ->
                    val found = Found(fit, kind, recent[emoji[number]] ?: Int.MAX_VALUE, place, word.text)
                    val before = best[number]
                    if (before == null || ORDER.compare(found, before) < 0) best[number] = found
                }
            }
        }
        return best
    }

    private fun merge(one: Map<Int, Found>, other: Map<Int, Found>): Map<Int, Found> =
        (one.keys + other.keys).associateWith { number -> listOfNotNull(one[number], other[number]).minWith(ORDER) }

    /** Several words that are no phrase together: the emoji every one of them finds. */
    private fun collectEach(parts: List<String>, history: List<String>): Map<Int, Found> {
        val found = parts.map { collect(it, history) }
        return found.first().filterKeys { number -> found.all { number in it } }
    }

    private fun fitText(word: String, typed: String): Fit? {
        if (word.startsWith(typed)) return Fit(if (word.length == typed.length) WHOLE else START, word.length - typed.length)
        // A Hanzi word may be inside a longer one. Latin letters only count from the start of a word.
        var at = word.indexOf(typed, 1)
        while (at > 0) {
            if (word[at - 1] == NOT) return null
            if (word[at - 1] == ' ' || typed[0].code > LAST_LATIN) return Fit(INSIDE, word.length - typed.length)
            at = word.indexOf(typed, at + 1)
        }
        return null
    }

    private fun fitReading(word: Word, typed: String): Fit? {
        var best: Fit? = null
        for (syllables in word.readings) {
            for (first in syllables.indices) {
                val fit = fitSyllables(syllables, first, typed, 0, shortened = false) ?: continue
                val placed = when {
                    first == 0 -> fit
                    // 不開心 is no answer to 開心.
                    word.text[first - 1] == NOT -> continue
                    // From the middle of a word only whole syllables count, or every ㄅ would find too much.
                    fit.grade == WHOLE -> Fit(INSIDE, syllables.size)
                    else -> continue
                }
                if (best == null || placed < best) best = placed
            }
        }
        return best
    }

    /**
     * Fits [typed] from [at] on the syllables from [index]. Each syllable takes at least its first glyph,
     * and its tone only when all its glyphs are there. [shortened] is set once a syllable before was cut short.
     */
    private fun fitSyllables(syllables: List<String>, index: Int, typed: String, at: Int, shortened: Boolean): Fit? {
        if (at == typed.length) {
            val left = syllables.size - index
            return if (shortened) Fit(if (left == 0) INITIALS else INITIALS_START, left) else Fit(if (left == 0) WHOLE else START, left)
        }
        if (index == syllables.size) return null
        val syllable = syllables[index]
        val body = if (syllable.last() in TONES) syllable.length - 1 else syllable.length
        var best: Fit? = null
        var taken = 0
        while (taken < body && at + taken < typed.length && typed[at + taken] == syllable[taken]) {
            taken++
            val next = at + taken
            val fit = if (taken < body) {
                if (next == typed.length) {
                    val left = syllables.size - index
                    Fit(if (shortened) INITIALS else START, left)
                } else {
                    fitSyllables(syllables, index + 1, typed, next, shortened = true)
                }
            } else {
                val tone = typed.getOrNull(next)?.takeIf { it in TONES || it == FIRST_TONE }
                when {
                    tone == null -> fitSyllables(syllables, index + 1, typed, next, shortened)
                    tone == (if (body < syllable.length) syllable[body] else FIRST_TONE) ->
                        fitSyllables(syllables, index + 1, typed, next + 1, shortened)
                    else -> null
                }
            }
            if (fit != null && (best == null || fit < best)) best = fit
        }
        return best
    }

    companion object {
        const val ASSET = "emoji_words.tsv"

        private const val TONES = "ˊˇˋ˙"
        private const val NOT = '不'
        private const val FIRST_TONE = ' '
        private const val LAST_LATIN = 0x24F

        // How a word fits what was typed, the best first.
        private const val WHOLE = 0
        private const val START = 1
        private const val INITIALS = 2
        private const val INITIALS_START = 3
        private const val INSIDE = 4

        private val ORDER: Comparator<Found> =
            compareBy<Found> { it.fit.grade }
                .thenBy { it.kind }
                .thenBy { it.fit.missing }
                .thenBy { it.recent }
                .thenBy { it.place }
                .thenBy { it.word }

        private fun isBopomofo(text: String): Boolean = text.any { it in '\u3105'..'\u312F' }

        private fun normalize(query: String): String {
            val text = query.lowercase().trimStart()
            // The space after bopomofo is a tone. After letters it only starts the next word.
            return if (isBopomofo(text)) text else text.trimEnd().replace(Regex(" +"), " ")
        }

        /** Reads the list. About ten thousand rows, so not on the main thread. */
        fun read(source: Reader): EmojiSearch {
            var emoji = emptyList<String>()
            val words = ArrayList<Word>()
            source.forEachLine { line ->
                if (line.startsWith("# ")) return@forEachLine
                val cells = line.split('\t')
                if (emoji.isEmpty()) {
                    emoji = cells[1].split(' ')
                    return@forEachLine
                }
                val readings = if (cells[1].isEmpty()) emptyList() else cells[1].split('|').map { it.split(' ') }
                words += Word(cells[0], readings, cells.subList(2, 5).map(::numbers))
            }
            return EmojiSearch(emoji, words)
        }

        private fun numbers(cell: String): IntArray =
            if (cell.isEmpty()) IntArray(0) else cell.split(' ').let { parts -> IntArray(parts.size) { parts[it].toInt() } }
    }
}
