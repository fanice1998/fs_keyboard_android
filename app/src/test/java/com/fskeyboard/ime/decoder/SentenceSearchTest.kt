package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.SyllableAlt
import com.fskeyboard.ime.selection.slip
import com.fskeyboard.ime.selection.slipsPerSyllable
import java.util.Random
import kotlin.math.ln
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lattice and its search against trying every cut, on random lexicons. */
class SentenceSearchTest {
    private val syllables = listOf("ㄅㄚ", "ㄅㄚˊ", "ㄇㄚ", "ㄇㄚˇ", "ㄉㄚ", "ㄉㄚˋ")

    /** Few syllables and characters, so there are many homophones and many cuts of the same text. */
    private fun lexicon(random: Random): Words {
        val words = LinkedHashMap<Pair<String, String>, Word>()
        while (words.size < 60) {
            val length = 1 + random.nextInt(3)
            val text = (1..length).joinToString("") { ('一' + random.nextInt(8)).toString() }
            val reading = (1..length).joinToString(" ") { syllables[random.nextInt(syllables.size)] }
            words[text to reading] = Word(text, reading, prior = 0.1 + 0.9 * random.nextDouble(), rare = random.nextInt(10) == 0)
        }
        val texts = words.values.map { it.text }.distinct()
        val single = texts.associateWith { 0.001 + 0.01 * random.nextDouble() } + ("<s>" to 0.01)
        val pairs = List(300) { (texts + "<s>").random(random) to texts.random(random) }.associateWith { 0.001 + 0.2 * random.nextDouble() }
        return Words(words.values.toList(), single, pairs)
    }

    private fun <T> List<T>.random(random: Random): T = this[random.nextInt(size)]

    private class Cut(val text: String, val score: Double, val rare: Boolean, val swapped: Boolean)

    /** Every cut of [reading], [swaps] included, scored as the spec writes it. */
    private fun allCuts(words: Words, reading: List<String>, open: Boolean, swaps: List<List<SyllableAlt>>? = null): List<Cut> {
        fun same(lexicon: String, typed: String) =
            if (open && isLevel(typed)) SyllableIndex.bodyOf(lexicon) == typed else lexicon == typed

        fun swapCost(word: List<String>, start: Int): Double? {
            val wrong = word.indices.filter { !same(word[it], reading[start + it]) }
            if (wrong.isEmpty()) return 0.0
            return wrong.sumOf { at -> swaps?.get(start + at)?.filter { same(word[at], it.syllable.marked) }?.maxOfOrNull { it.log } ?: return null }
        }

        fun chance(left: String, right: String): Double {
            val single = words.single.getValue(right)
            // The table stores a rounded chance.
            val pair = words.pairs[left to right]?.let { 10.0.pow(-8.0 * codeOf(it) / 255) } ?: 0.0
            return ln(0.9 * pair + 0.1 * single)
        }

        val found = ArrayList<Cut>()
        fun go(start: Int, before: String, text: String, score: Double, rare: Boolean, swapped: Boolean) {
            if (start == reading.size) found += Cut(text, score, rare, swapped)
            for (word in words.words) {
                val spelled = word.reading.split(' ')
                if (start + spelled.size > reading.size) continue
                val cost = swapCost(spelled, start) ?: continue
                val step = chance(before, word.text) + ln(word.prior) + cost
                go(start + spelled.size, word.text, text + word.text, score + step, rare || word.rare, swapped || cost < 0)
            }
        }
        go(0, "<s>", "", 0.0, rare = false, swapped = false)
        return found
    }

    private fun isLevel(syllable: String) = SyllableIndex.bodyOf(syllable) == syllable

    private fun assertBest(expected: List<Cut>, found: List<Sentence>, message: String) {
        val best = expected.groupBy { it.text }.mapValues { (_, cuts) -> cuts.maxOf { it.score } }
        assertEquals(message, minOf(best.size, SentenceEngine.SENTENCES), found.size)
        val scores = best.values.sortedDescending()
        found.forEachIndexed { at, sentence ->
            assertEquals(message, scores[at], sentence.score.toDouble(), 1e-3)
            assertEquals(message, best.getValue(sentence.text), sentence.score.toDouble(), 1e-3)
        }
    }

    @Test
    fun theBestSentencesAreTheBestOfAllCuts() {
        val random = Random(11)
        repeat(60) { round ->
            val words = lexicon(random)
            val engine = SentenceEngine(WordPack(packOf(words)))
            val reading = List(1 + random.nextInt(5)) { syllables[random.nextInt(syllables.size)] }
            val open = round % 2 == 0
            val cuts = allCuts(words, reading, open)
            val typed = engine.propose(engine.reading(typed(reading.joinToString(" "), open)), "").typed
            val common = cuts.filter { !it.rare }
            assertBest(common, typed.filter { !it.rare }, "$round common $reading")
            assertTrue("rare ones last", typed.dropWhile { !it.rare }.all { it.rare })
            if (typed.size < SentenceEngine.SENTENCES) {
                assertEquals("$round all", cuts.map { it.text }.toSet(), typed.map { it.text }.toSet())
            }
        }
    }

    @Test
    fun aSwappedSentenceIsTheBestOneThatNeedsASwap() {
        val random = Random(23)
        repeat(40) { round ->
            val words = lexicon(random)
            val engine = SentenceEngine(WordPack(packOf(words)))
            val reading = List(1 + random.nextInt(4)) { syllables[random.nextInt(syllables.size)] }
            // A neighbouring key changes a glyph and keeps the tone.
            val swaps = reading.map { typed ->
                syllables.filter { it != typed && SyllableIndex.toneOf(it) == SyllableIndex.toneOf(typed) && random.nextInt(3) > 0 }
                    .map { slip(it, -1.0 - random.nextDouble()) }
            }
            val proposal = engine.propose(engine.reading(typed(reading.joinToString(" ")), slipsPerSyllable(swaps)), "")
            val cuts = allCuts(words, reading, open = false, swaps).filter { it.swapped && !it.rare }
            // A word that also fits what was typed is not a swap, so some cuts are not looked for.
            val best = cuts.groupBy { it.text }.mapValues { (_, same) -> same.maxOf { it.score } }
            for (sentence in proposal.slipped) {
                assertTrue("$round ${sentence.text}", sentence.score <= best.getValue(sentence.text) + 1e-3)
            }
            val typedTexts = allCuts(words, reading, open = false).map { it.text }.toSet()
            val news = best.filterKeys { it !in typedTexts }
            val found = proposal.slipped.firstOrNull { it.text !in typedTexts } ?: return@repeat
            assertEquals("$round", news.values.max(), found.score.toDouble(), 1e-3)
        }
    }

    @Test
    fun typingOnGivesTheSameAsAskingAtOnce() {
        val random = Random(31)
        repeat(20) {
            val pack = packOf(lexicon(random))
            val kept = SentenceEngine(WordPack(pack))
            val reading = ArrayList<String>()
            repeat(12) {
                if (reading.size > 1 && random.nextInt(3) == 0) reading.removeAt(reading.lastIndex) else reading += syllables[random.nextInt(syllables.size)]
                if (reading.size > 5) reading.subList(0, 2).clear()
                val context = if (random.nextInt(4) == 0) "一" else ""
                val open = random.nextInt(4) == 0
                fun ask(engine: SentenceEngine) = engine.propose(engine.reading(typed(reading.joinToString(" "), open)), context).typed.map { it.text to it.score }
                assertEquals(ask(SentenceEngine(WordPack(pack))), ask(kept))
            }
        }
    }
}
