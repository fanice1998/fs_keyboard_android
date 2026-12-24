package com.fskeyboard.ime.candidate

import com.fskeyboard.ime.keyboard.ZhuyinTone
import kotlin.math.exp
import kotlin.math.ln

/**
 * One row of ChiaKey `unigrams` or `user_unigrams`.
 * [qstring] is the absolute-order reading, two bytes per syllable.
 * [probability] is the lexicon log score. Higher is better.
 */
internal data class UnigramRow(
    val qstring: String,
    val text: String,
    val probability: Double,
) {
    companion object {
        fun of(text: String, syllables: List<String>, probability: Double): UnigramRow {
            val qstring = BopomofoOrder.qstring(syllables)
                ?: throw IllegalArgumentException("unreadable zhuyin $syllables")
            return UnigramRow(qstring, text, probability)
        }
    }
}

/**
 * A small word list for tests, behind [com.fskeyboard.ime.selection.WordListDecoder].
 * It stitches sentences for zhuyin that has not been marked tone by tone.
 *
 * Two signals rank the toneless row beyond the raw unigram score:
 * - a tone prior: each body's tones share the usage mass its words carry, so a
 *   toneless syllable prefers the tone that body actually reads most often;
 * - a segment bigram: when a [WordContinuations] table is given, a stitched row
 *   earns a bonus for every pair of neighbouring segments the bigram holds.
 */
internal class PartialLexicon private constructor(
    private val buckets: Map<String, List<Slot>>,
    val wordCount: Int,
    /** ln of each tone's share of a body's usage mass. A body not here scores zero. */
    private val tonePriors: Map<String, DoubleArray>,
) {
    fun candidates(
        readings: List<SyllableReading>,
        continuations: WordContinuations? = null,
    ): List<Candidate> {
        if (readings.isEmpty() || buckets.isEmpty()) return emptyList()
        val bodies = readings.map { it.body }
        val tones = readings.map { it.tone }
        val out = ArrayList<Candidate>(DISPLAY)
        coverAll(bodies, tones, continuations)?.let { out += it }
        for (slot in spansFromStart(bodies, tones)) {
            val word = slot.word
            if (out.any { it.text == word.text && it.span == word.syllables.size }) continue
            out += candidate(
                word,
                word.syllables.size,
                typedReading(bodies, tones, word.syllables.size),
                unmatched(word, bodies, 0),
            )
            if (out.size == DISPLAY) break
        }
        return rankSentenceWordCharacter(out, bodies.size)
    }

    /**
     * A full-reading phrase, then a shorter multi-character word, then one character.
     * One syllable has no sentence to separate from the character.
     */
    private fun rankSentenceWordCharacter(items: List<Candidate>, syllables: Int): List<Candidate> {
        if (syllables <= 1) return items
        val sentence = ArrayList<Candidate>()
        val word = ArrayList<Candidate>()
        val character = ArrayList<Candidate>()
        for (item in items) {
            when {
                item.span >= syllables -> sentence += item
                item.span > 1 -> word += item
                else -> character += item
            }
        }
        return sentence + word + character
    }

    private fun typedReading(bodies: List<String>, tones: List<ZhuyinTone>, span: Int): String {
        return buildString {
            for (index in 0 until span) {
                append(bodies[index])
                append(tones[index].mark)
            }
        }
    }

    /**
     * Best stitched row over every typed syllable. Each end position keeps up to
     * [COVER_KEEP] paths keyed by the last chosen word, because whether a segment
     * fits depends on the word before it. Without a [continuations] table every
     * arc bonus is zero and the walk keeps the old unigram-only ordering.
     */
    private fun coverAll(
        bodies: List<String>,
        tones: List<ZhuyinTone>,
        continuations: WordContinuations?,
    ): Candidate? {
        val count = bodies.size
        val states = Array(count + 1) { HashMap<String, Cover>() }
        states[0][""] = Cover(0.0, 0, 0, "", "")
        val successors = HashMap<String, Set<String>>()
        for (start in 0 until count) {
            if (states[start].isEmpty()) continue
            val room = minOf(MAX_SYLLABLES, count - start)
            for (length in 1..room) {
                val bucket = buckets[queryKey(bodies, start, length)] ?: continue
                for (slot in bucket) {
                    if (!toneMatches(slot.word, tones, start)) continue
                    val gain = slot.score + toneBonus(slot.word, tones, start)
                    val extra = unmatched(slot.word, bodies, start)
                    val target = states[start + length]
                    for (cover in states[start].values) {
                        keepBest(
                            target,
                            Cover(
                                cover.score + gain + arcBonus(cover.last, slot.word.text, continuations, successors),
                                cover.pieces + 1,
                                cover.extra + extra,
                                cover.text + slot.word.text,
                                slot.word.text,
                            ),
                        )
                    }
                }
            }
        }
        // The stitched row's extra is the sum along the chosen path, not zero.
        val best = states[count].values.maxWithOrNull(COMPARE_COVERS) ?: return null
        if (best.text.isEmpty()) return null
        return Candidate(
            text = best.text,
            engineIndex = -1,
            source = CandidateSource.SYNTHETIC,
            span = count,
            reading = typedReading(bodies, tones, count),
            extra = best.extra,
        )
    }

    /** Keeps [next] only when it beats the path already stored for its last word. */
    private fun keepBest(target: MutableMap<String, Cover>, next: Cover) {
        val old = target[next.last]
        if (old != null) {
            if (COMPARE_COVERS.compare(next, old) > 0) target[next.last] = next
            return
        }
        if (target.size >= COVER_KEEP) {
            var worstKey: String? = null
            var worst: Cover? = null
            for ((key, value) in target) {
                if (worst == null || COMPARE_COVERS.compare(value, worst) < 0) {
                    worst = value
                    worstKey = key
                }
            }
            val key = worstKey
            if (key == null || worst == null || COMPARE_COVERS.compare(next, worst) <= 0) return
            target.remove(key)
        }
        target[next.last] = next
    }

    /**
     * Log bonus for one segment pair. The compiled bigram table holds the next
     * words after [left]; a cached set keeps this to one row read per left word.
     */
    private fun arcBonus(
        left: String,
        right: String,
        continuations: WordContinuations?,
        cache: MutableMap<String, Set<String>>,
    ): Double {
        val table = continuations ?: return 0.0
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val next = cache.getOrPut(left) { table.following(left).toHashSet() }
        return if (right in next) BIGRAM_BONUS else 0.0
    }

    /**
     * ln prior of the word's tone on every syllable the user did not mark, taken
     * from the usage mass the unigram rows put on that body's tones. A body the
     * priors have not seen scores zero instead of a penalty.
     */
    private fun toneBonus(word: Word, tones: List<ZhuyinTone>, start: Int): Double {
        var bonus = 0.0
        for (index in word.syllables.indices) {
            if (tones[start + index] != ZhuyinTone.NONE) continue
            val slot = toneIndex(word.syllables[index].tone)
            if (slot < 0) continue
            val prior = tonePriors[word.syllables[index].body] ?: continue
            bonus += prior[slot]
        }
        return bonus
    }

    /**
     * Single lexicon words that start at the first typed syllable.
     * For a single incomplete syllable, prefer single characters in the basic
     * CJK block (common usage) over Extension-block rare characters, then by score.
     */
    private fun spansFromStart(bodies: List<String>, tones: List<ZhuyinTone>): List<Slot> {
        val found = ArrayList<Slot>()
        val room = minOf(MAX_SYLLABLES, bodies.size)
        for (length in 1..room) {
            val bucket = buckets[queryKey(bodies, 0, length)] ?: continue
            for (slot in bucket) {
                if (!toneMatches(slot.word, tones, 0)) continue
                found += slot
            }
        }
        val preferSingleChar = bodies.size == 1
        found.sortWith(
            compareByDescending<Slot> { slot ->
                if (preferSingleChar) {
                    when {
                        slot.word.syllables.size == 1 && isBasicCjk(slot.word.text) -> 2
                        slot.word.syllables.size == 1 -> 1
                        else -> 0
                    }
                } else {
                    slot.word.syllables.size
                }
            }.thenByDescending { it.score + toneBonus(it.word, tones, 0) }
        )
        return found
    }

    /** Basic CJK Unified Ideographs. Extension blocks hold the rare characters. */
    private fun isBasicCjk(text: String): Boolean {
        if (text.isEmpty()) return false
        val cp = text.codePointAt(0)
        return cp in 0x4E00..0x9FFF && text.length == Character.charCount(cp)
    }

    private fun toneMatches(word: Word, tones: List<ZhuyinTone>, start: Int): Boolean {
        for (index in word.syllables.indices) {
            val typed = tones[start + index]
            if (typed != ZhuyinTone.NONE && typed != word.syllables[index].tone) return false
        }
        return true
    }

    private fun candidate(word: Word, span: Int, reading: String, extra: Int): Candidate {
        return Candidate(
            text = word.text,
            engineIndex = -1,
            source = CandidateSource.SYNTHETIC,
            span = span,
            reading = reading,
            extra = extra,
        )
    }

    /** Letters in the lexicon syllable that the typed body does not include. */
    private fun unmatched(word: Word, bodies: List<String>, start: Int): Int {
        var extra = 0
        for (index in word.syllables.indices) {
            val typed = bodies.getOrNull(start + index) ?: break
            val full = word.syllables[index].body
            if (full.length > typed.length) extra += full.length - typed.length
        }
        return extra
    }

    private class Word(val text: String, val syllables: List<SyllableReading>, var probability: Double)

    private class Slot(val word: Word, val score: Double)

    /** One stitched path: its score, its segment count, and the last segment chosen. */
    private class Cover(
        val score: Double,
        val pieces: Int,
        val extra: Int,
        val text: String,
        val last: String,
    )

    class Builder {
        private val words = ArrayList<Word>()
        private val identity = HashMap<String, Int>()

        fun add(qstring: String, text: String, probability: Double) {
            if (text.isEmpty()) return
            val syllables = BopomofoOrder.decode(qstring) ?: return
            if (syllables.size !in 1..MAX_SYLLABLES) return
            val key = text + "\u0000" + qstring
            val existing = identity[key]
            if (existing != null) {
                if (probability > words[existing].probability) words[existing].probability = probability
                return
            }
            identity[key] = words.size
            words += Word(text, syllables, probability)
        }

        fun add(row: UnigramRow) = add(row.qstring, row.text, row.probability)

        fun build(): PartialLexicon {
            identity.clear()
            val buckets = HashMap<String, Top>()
            for (word in words) {
                for ((key, extra) in keysOf(word.syllables)) {
                    val top = buckets.getOrPut(key) { Top() }
                    top.add(word, word.probability - extra * PENALTY)
                }
            }
            val frozen = HashMap<String, List<Slot>>(buckets.size)
            for ((key, top) in buckets) frozen[key] = top.freeze()
            return PartialLexicon(frozen, words.size, tonePriors())
        }

        /**
         * Per body, ln of each tone's share of the usage mass. A word spreads its
         * own probability over the syllables it reads; the score is a log value, so
         * a positive one still counts once instead of overflowing the share.
         */
        private fun tonePriors(): Map<String, DoubleArray> {
            val mass = HashMap<String, DoubleArray>()
            for (word in words) {
                for (syllable in word.syllables) {
                    val index = toneIndex(syllable.tone)
                    if (index < 0) continue
                    val row = mass.getOrPut(syllable.body) { DoubleArray(TONES) }
                    row[index] += exp(minOf(word.probability, 0.0))
                }
            }
            val priors = HashMap<String, DoubleArray>(mass.size)
            for ((body, row) in mass) {
                val total = row.sum()
                if (total <= 0.0) continue
                val logs = DoubleArray(TONES)
                for (index in 0 until TONES) {
                    logs[index] = if (row[index] > 0.0) ln(row[index] / total) else 0.0
                }
                priors[body] = logs
            }
            return priors
        }
    }

    private class Top {
        private val items = ArrayList<Slot>(PER_KEY)

        fun add(word: Word, score: Double) {
            if (items.size == PER_KEY) {
                var worst = 0
                for (index in 1 until items.size) {
                    if (items[index].score < items[worst].score) worst = index
                }
                if (score <= items[worst].score) return
                items[worst] = Slot(word, score)
            } else {
                items += Slot(word, score)
            }
        }

        fun freeze(): List<Slot> = items.sortedByDescending { it.score }
    }

    companion object {
        val EMPTY = PartialLexicon(emptyMap(), 0, emptyMap())

        /** Log-score penalty for a consonant, medial, or vowel the user did not type. */
        private const val PENALTY = 2.0
        private const val DISPLAY = 48
        private const val PER_KEY = 64

        /** Log bonus for a neighbouring segment pair the compiled bigram holds. */
        private const val BIGRAM_BONUS = 1.0

        /** Stitched paths kept per end position, one per distinct last word. */
        private const val COVER_KEEP = 4

        private const val MAX_SYLLABLES = 4
        private const val KEY_GAP = '\u0001'
        private const val TONES = 5

        /** Highest score first, and on a tie the row with fewer segments. */
        private val COMPARE_COVERS = compareBy<Cover> { it.score }.thenByDescending { it.pieces }

        /** [ZhuyinTone.LEVEL] through [ZhuyinTone.NEUTRAL]. [ZhuyinTone.NONE] is absent. */
        private fun toneIndex(tone: ZhuyinTone): Int = when (tone) {
            ZhuyinTone.LEVEL -> 0
            ZhuyinTone.SECOND -> 1
            ZhuyinTone.THIRD -> 2
            ZhuyinTone.FOURTH -> 3
            ZhuyinTone.NEUTRAL -> 4
            ZhuyinTone.NONE -> -1
        }

        fun index(rows: Iterable<UnigramRow>): PartialLexicon {
            val builder = Builder()
            for (row in rows) builder.add(row)
            return builder.build()
        }

        private fun queryKey(bodies: List<String>, start: Int, length: Int): String {
            return bodies.subList(start, start + length).joinToString(KEY_GAP.toString())
        }

        private fun keysOf(syllables: List<SyllableReading>): List<Pair<String, Int>> {
            // Three- and four-syllable words keep only the full reading. Expanding
            // every bopomofo prefix of those words exhausts the process heap on the
            // real unigram table, and an error on this thread restarts the IME.
            if (syllables.size > 2) {
                return listOf(queryKey(syllables.map { it.body }, 0, syllables.size) to 0)
            }
            val prefixes = syllables.map { prefixesOf(it.body) }
            val out = ArrayList<Pair<String, Int>>()
            val key = StringBuilder()
            fun walk(index: Int, extra: Int) {
                if (index == syllables.size) {
                    out += key.toString() to extra
                    return
                }
                val base = key.length
                for ((prefix, prefixExtra) in prefixes[index]) {
                    if (index > 0) key.append(KEY_GAP)
                    key.append(prefix)
                    walk(index + 1, extra + prefixExtra)
                    key.setLength(base)
                }
            }
            walk(0, 0)
            return out
        }

        private fun prefixesOf(body: String): List<Pair<String, Int>> {
            val out = ArrayList<Pair<String, Int>>(body.length)
            for (length in 1..body.length) {
                out += body.substring(0, length) to (body.length - length)
            }
            return out
        }
    }
}
