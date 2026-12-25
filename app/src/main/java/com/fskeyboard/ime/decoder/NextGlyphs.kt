package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.keyboard.isLoneInitial
import kotlin.math.exp

/**
 * How likely each glyph is to be typed next, going by the words so far: the rest of a syllable, the next
 * syllable of a longer word, or the start of a word that often follows. It only says what is likely. What it
 * may do to a touch is up to the keyboard.
 *
 * It keeps its last lattice, so one instance belongs to one thread.
 */
internal class NextGlyphs(private val pack: WordPack, boosts: WordBoosts) {
    private val lattice = Lattice(pack, boosts, Lattice.Marks.NONE)
    private val starts = object : LinkedHashMap<Int, FloatArray>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, FloatArray>?) = size > KEPT_WORDS
    }

    /** The place in [GLYPHS] of the glyph each word starts with, plus one. 0 was not looked up yet, -1 has none. */
    private val heads = ByteArray(pack.words.size)

    /**
     * The chances behind the word [front] and [reading], one per glyph of [GLYPHS], adding up to 1.
     * Null when the words cannot tell: nobody knows a word for this, or 聲母 stand for whole syllables.
     */
    fun after(front: Int, reading: List<SyllableReading>): FloatArray? {
        val chances = FloatArray(GLYPHS.length)
        if (reading.isEmpty()) {
            startAfter(front)?.copyInto(chances) ?: return null
            return chances
        }
        if (reading.dropLast(1).any { isLoneInitial(it.body) }) return null
        val columns = lattice.build(steps(reading), front)
        val last = columns.last()
        val best = last.bestScore(Column.PLAIN)
        if (best == Column.NONE) return null

        val open = reading.last()
        val typed = open.body.length
        var finished = 0f
        val marks = tonesTyped(reading)
        val ends = ArrayList<Pair<Int, Float>>()
        for (span in last.spans) {
            for (word in span.first until span.first + span.count) {
                val share = exp(last.best[Column.PLAIN][word] - best)
                if (share < LEAST_SHARE) continue
                val syllable = pack.readings.syllable(span.nodes.nodes[last.places[word]])
                val body = pack.syllables.body(syllable)
                if (body.length > typed) {
                    add(chances, body[typed], share)
                } else {
                    val mark = if (open.tone == ZhuyinTone.NONE) pack.syllables.tone(syllable).mark.firstOrNull() else null
                    if (mark != null) add(chances, mark, share * marks)
                    val untoned = if (mark == null) share else share * (1 - marks)
                    finished += untoned
                    ends += last.words[word] to untoned
                }
            }
            val behind = columns[span.start].bestScore(Column.PLAIN) - best
            if (behind > FARTHEST_START) goOn(chances, span.nodes, typed, exp(behind))
        }
        ends.sortByDescending { it.second }
        val leading = ends.take(LAST_WORDS)
        val sum = leading.sumOf { it.second.toDouble() }.toFloat()
        for ((word, share) in leading) {
            val next = startAfter(word) ?: continue
            for (at in chances.indices) chances[at] += finished * share / sum * next[at]
        }
        val total = chances.sum()
        if (total <= 0f) return null
        for (at in chances.indices) chances[at] /= total
        return chances
    }

    /** How often this user marks a tone, by the syllables they are done with. */
    private fun tonesTyped(reading: List<SyllableReading>): Float = when {
        reading.any { it.tone != ZhuyinTone.NONE } -> TONES_MARKED
        reading.size == 1 -> TONES_UNKNOWN
        else -> TONES_LEFT_OUT
    }

    /** The reading as typed, but a syllable still open stands for every one that starts like it. */
    private fun steps(reading: List<SyllableReading>) = Steps(
        reading.mapIndexed { at, syllable ->
            val open = at == reading.lastIndex && syllable.tone == ZhuyinTone.NONE
            listOf(Step(at, listOf(Choice(syllable, pack.syllables.pattern(syllable, initialOnly = open)))))
        },
        abbreviated = false,
    )

    /** The words that are one syllable longer than what [nodes] spell. */
    private fun goOn(chances: FloatArray, nodes: Frontier, typed: Int, share: Float) {
        val readings = pack.readings
        for (index in 0 until nodes.size) {
            val node = nodes.nodes[index]
            if (pack.syllables.body(readings.syllable(node)).length != typed) continue
            for (child in readings.firstChild(node) until readings.firstChild(node + 1)) {
                var chance = 0f
                for (entry in readings.firstEntry(child) until readings.firstEntry(child + 1)) {
                    if (!readings.isSupplement(entry) && !readings.isRare(entry)) chance += pack.words.chance(readings.word(entry))
                }
                if (chance > 0f) add(chances, pack.syllables.body(readings.syllable(child))[0], share * GOES_ON * chance)
            }
        }
    }

    /** What the words seen after [word] start with. Null for a word nothing was seen after. */
    private fun startAfter(word: Int): FloatArray? {
        if (word < 0) return null
        val found = starts.getOrPut(word) {
            FloatArray(GLYPHS.length).also { sums ->
                pack.pairs.forCommonAfter(word, FOLLOWERS) { next, code ->
                    val head = head(next)
                    if (head >= 0) sums[head] += PairTable.chance(code)
                }
                val total = sums.sum()
                if (total > 0f) for (at in sums.indices) sums[at] /= total
            }
        }
        return found.takeIf { it.any { chance -> chance > 0f } }
    }

    private fun head(word: Int): Int {
        if (heads[word] == 0.toByte()) {
            val syllable = pack.words.firstSyllable(word)
            val glyph = if (syllable < 0) -1 else GLYPHS.indexOf(pack.syllables.body(syllable)[0])
            heads[word] = if (glyph < 0) -1 else (glyph + 1).toByte()
        }
        return heads[word] - 1
    }

    private fun add(chances: FloatArray, glyph: Char, share: Float) {
        val at = GLYPHS.indexOf(glyph)
        if (at >= 0) chances[at] += share
    }

    companion object {
        const val GLYPHS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˊˇˋ˙"

        /** Words whose followers stay in memory. */
        private const val KEPT_WORDS = 128

        /** A row has up to 200,000 words. The common ones, which come first, say the same. */
        private const val FOLLOWERS = 2000

        /** Words the reading may end with that are asked for what follows. */
        private const val LAST_WORDS = 4

        /** A word this much less likely than the best one does not count. */
        private const val LEAST_SHARE = 1e-6f

        /** How far (ln) the place a longer word starts at may be behind the best sentence. */
        private const val FARTHEST_START = -14f

        /** What a word counts for before its last syllable is typed, next to one that is finished. */
        private const val GOES_ON = 0.3f

        /** The share of syllables that get their mark: from someone who marked one, one who did not, and before that shows. */
        private const val TONES_MARKED = 0.8f
        private const val TONES_LEFT_OUT = 0.05f
        private const val TONES_UNKNOWN = 0.2f
    }
}
