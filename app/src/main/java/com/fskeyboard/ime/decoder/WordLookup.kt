package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.Completion
import kotlin.math.ln

/** A word that covers a whole reading, or one that goes on past it. */
internal class FoundWord(val text: String, val score: Float, val rare: Boolean, val supplement: Boolean)

/** Single words, without cutting a reading into several. It reads the pair table, so it belongs to the decoding thread. */
internal class WordLookup(
    private val pack: WordPack,
    private val boosts: WordBoosts,
    private val extra: ExtraWords,
) {
    /**
     * The id of the word [context] ends with: the longest one the lexicon knows, or else the last
     * 漢字 (-1 when nobody knows it), or else the start of a sentence.
     */
    fun wordBefore(context: String): Int {
        val ends = generateSequence(context.length) { if (it > 0) context.offsetByCodePoints(it, -1) else null }
            .drop(1).take(LONGEST_BEFORE).toList()
        for (start in ends.asReversed()) {
            val id = pack.words.find(context.substring(start))
            if (id >= 0 && pack.words.isKnown(id)) return id
        }
        val last = context.lastCodePoint()
        if (last != null && Character.isIdeographic(last)) return pack.words.find(String(Character.toChars(last)))
        return pack.words.find(SENTENCE_START)
    }

    /** Whether a word of the main list is exactly [syllable]. */
    fun isSyllable(syllable: SyllableReading): Boolean {
        if (!pack.syllables.has(syllable)) return false
        var found = false
        pack.readings.step(ReadingTrie.ROOT, pack.syllables.pattern(syllable, initialOnly = false)) { node, _ ->
            val entries = pack.readings.firstEntry(node) until pack.readings.firstEntry(node + 1)
            found = found || entries.any { !pack.readings.isSupplement(it) }
        }
        return found
    }

    /** The words that are read exactly like [reading], best first behind [before], rare ones after the others. */
    fun whole(reading: TypedReading, before: Int): List<FoundWord> {
        val entries = HashMap<Int, Match>()
        for (match in matches(reading)) entries.merge(match.word, match) { a, b -> if (b.beats(a)) b else a }
        var kept: Collection<Match> = entries.values
        if (reading.abbreviated) {
            val room = if (reading.slots.size == 1) SINGLE_INITIAL_WORDS else Lattice.ABBREVIATED_WORDS
            kept = kept.filter { !it.rare && !it.supplement }
                .sortedByDescending { ln(pack.words.chance(it.word)) + it.own }
                .take(room)
        }
        val added = if (reading.abbreviated) emptyList() else extras(reading, before)
        return (scored(kept, before) + added).sortedWith(ORDER)
    }

    /**
     * The likeliest word that starts with [text], the best sentence for [reading], and goes on past it.
     * Only words seen behind [before] count: without that it would be a guess at any long word.
     */
    fun completion(reading: TypedReading, text: String, before: Int): Completion? {
        val typed = reading.slots.size
        if (before < 0 || text.codePointCount(0, text.length) != typed || typed >= ReadingTrie.MAX_DEPTH) return null
        if (reading.syllables.count { it.tone == ZhuyinTone.NONE } > MOST_OPEN_TONES) return null
        val longest = minOf(ReadingTrie.MAX_DEPTH, typed + LONGEST_TAIL)
        val ids = pack.words.startingWith(text)
        ids.sort()
        val hits = IntArray(ids.size)
        val codes = ByteArray(ids.size)
        var best: Completion? = null
        var bestScore = Float.NEGATIVE_INFINITY
        for (hit in 0 until pack.pairs.find(before, ids, ids.size, hits, codes)) {
            val id = ids[hits[hit]]
            val step = LanguageModel.pair(PairTable.chance(codes[hit]), pack.words.chance(id))
            if (step <= bestScore) continue
            for (spelled in pack.words.readings(id)) {
                if (spelled.size !in typed + 1..longest || !startsLike(spelled, reading)) continue
                val entry = pack.readings.entry(id, spelled.map { pack.syllables.marked(it) })
                if (entry < 0 || pack.readings.isSupplement(entry)) continue
                val score = step + pack.readings.readingScore(entry)
                if (score <= bestScore) continue
                val whole = pack.words.text(id)
                bestScore = score
                best = Completion(whole, whole.substring(text.length), spelled.joinToString("") { pack.syllables.marked(it) })
            }
        }
        return best
    }

    private fun startsLike(spelled: IntArray, reading: TypedReading): Boolean =
        reading.slots.indices.all { pack.syllables.cost(spelled[it], reading.slots[it].typed) != null }

    private class Match(val word: Int, val own: Float, val rare: Boolean, val supplement: Boolean) {
        /** The ordinary listing of a word counts, not the rare or the supplement one. */
        fun beats(other: Match): Boolean = when {
            supplement != other.supplement -> other.supplement
            rare != other.rare -> other.rare
            else -> own > other.own
        }
    }

    private fun matches(reading: TypedReading): List<Match> {
        if (reading.slots.size > ReadingTrie.MAX_DEPTH) return emptyList()
        val readings = pack.readings
        var nodes = Frontier().apply { add(ReadingTrie.ROOT, 0f, Frontier.NO_SWAP) }
        for (slot in reading.slots) {
            val next = Frontier()
            for (index in 0 until nodes.size) {
                readings.step(nodes.nodes[index], slot.typed) { child, cost -> next.add(child, nodes.costs[index] + cost, Frontier.NO_SWAP) }
            }
            nodes = next
        }
        return (0 until nodes.size).flatMap { index ->
            val node = nodes.nodes[index]
            (readings.firstEntry(node) until readings.firstEntry(node + 1)).map { entry ->
                val own = readings.readingScore(entry) + nodes.costs[index] + boosts.of(entry)
                Match(readings.word(entry), own, readings.isRare(entry), readings.isSupplement(entry))
            }
        }
    }

    private fun scored(matches: Collection<Match>, before: Int): List<FoundWord> {
        val sorted = matches.sortedBy { it.word }
        val scores = FloatArray(sorted.size) { LanguageModel.unseenPair(pack.words.chance(sorted[it].word)) }
        val hits = IntArray(sorted.size)
        val codes = ByteArray(sorted.size)
        for (hit in 0 until pack.pairs.find(before, IntArray(sorted.size) { sorted[it].word }, sorted.size, hits, codes)) {
            scores[hits[hit]] = LanguageModel.pair(PairTable.chance(codes[hit]), pack.words.chance(sorted[hits[hit]].word))
        }
        return sorted.mapIndexed { at, match -> FoundWord(pack.words.text(match.word), scores[at] + match.own, match.rare, match.supplement) }
    }

    private fun extras(reading: TypedReading, before: Int): List<FoundWord> = extra.matching(reading).map { (text, own) ->
        val id = pack.words.find(text)
        val chance = if (id < 0) WordTable.UNSEEN else pack.words.chance(id)
        val code = ByteArray(1)
        val seen = id >= 0 && pack.pairs.find(before, intArrayOf(id), 1, IntArray(1), code) > 0
        val step = if (seen) LanguageModel.pair(PairTable.chance(code[0]), chance) else LanguageModel.unseenPair(chance)
        FoundWord(text, step + own, rare = true, supplement = true)
    }

    private fun String.lastCodePoint(): Int? = if (isEmpty()) null else codePointBefore(length)

    companion object {
        private const val SENTENCE_START = "<s>"

        /** Characters of the longest word looked for in front of the reading. */
        private const val LONGEST_BEFORE = 6

        /** One 聲母 stands for so many characters that the row takes more of them. */
        const val SINGLE_INITIAL_WORDS = 48

        private const val LONGEST_TAIL = 4

        /** With more open tones than this, a longer word is a blind guess. */
        private const val MOST_OPEN_TONES = 2

        private val ORDER = compareBy<FoundWord> { it.supplement }
            .thenBy { it.rare }
            .thenByDescending { it.score }
            .thenBy { !isEverydayWriting(it.text) }
    }
}

/** Whether every character is in the block of the 漢字 people use. The others are mostly old or odd forms. */
internal fun isEverydayWriting(text: String): Boolean = text.all { it in '\u4E00'..'\u9FFF' }
