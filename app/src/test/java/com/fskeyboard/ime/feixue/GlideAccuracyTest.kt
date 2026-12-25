package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.compose.OpenReading
import com.fskeyboard.ime.decoder.DecoderFolder
import com.fskeyboard.ime.decoder.DecoderLoader
import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.glide.GlideFinger
import com.fskeyboard.ime.glide.GlideHost
import com.fskeyboard.ime.glide.GlidePath
import com.fskeyboard.ime.glide.GlideStroke
import com.fskeyboard.ime.glide.GlideTyping
import com.fskeyboard.ime.glide.ZHUYIN_KEYS
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.DecoderBenchmark
import com.fskeyboard.ime.selection.GlideWords
import com.fskeyboard.ime.selection.KeyReadings
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Sentences of `data/eval/bopomola` glided by a [GlideFinger] that misses keys by about a third of one and draws bent
 * lines, read with the real tables and models. The way from the path to the row is the keyboard's own. See
 * `docs/perf/glide-typing.md`. Without `tools/fetch-feixue.sh` this is skipped.
 */
class GlideAccuracyTest {
    private val root = File(System.getProperty("user.dir").orEmpty()).let { if (it.name == "app") it.parentFile!! else it }
    private val data = DecoderFolder(root.resolve("data/feixue"), root.resolve("app/src/main/assets/word-rules"))
    private val syllables = root.resolve("app/src/main/assets/zhuyin/syllables.tsv").inputStream().use { SyllableTable.read(it) }.tonelessSyllables

    /** When the finger lifts, and whether it rests between syllables. [first] is how many sentences came first when this was written. */
    private enum class Way(val label: String, val first: Int) {
        SYLLABLE("每個字放開一次", 44),
        WORD("每個詞放開一次", 28),
        RESTS("兩三個詞一滑，每個字停一下", 32),
        STRAIGHT("兩三個詞一滑，中間不停", 14),
    }

    @Test
    fun noFewerSentencesRightThanBefore() {
        assumeTrue("no pack", root.resolve("data/feixue/words.pack").isFile)
        val pack = WordPack(data.pack())
        val cases = FILES.flatMap { DecoderBenchmark.load(root.resolve("data/eval/bopomola/$it.txt")) }
            .filter { it.sentence.codePointCount(0, it.sentence.length) == it.reading.size }
            .filterIndexed { index, _ -> index % 9 == 1 }
        val pool = Executors.newFixedThreadPool(Way.entries.size)
        val ways = try {
            Way.entries.map { way -> way to pool.submit<Pair<Int, Int>> { measure(way, cases, pack) } }.map { (way, score) -> way to score.get() }
        } finally {
            pool.shutdownNow()
        }
        val report = ways.joinToString("\n") { (way, score) -> "| ${way.label} | ${cases.size} | ${way.first} | ${score.first} | ${score.second} |" }
        println("滑動輸入：第一個候選就是整句的句數\n\n| 滑法 | 句數 | 之前 | 現在 | 前三個有 |\n|---|---|---|---|---|\n$report")
        if (System.getenv("CI") == "true") assertTrue(report, ways.all { (way, score) -> score.first >= way.first - SLACK })
    }

    private fun measure(way: Way, cases: List<DecoderBenchmark.Case>, pack: WordPack): Pair<Int, Int> {
        val decoder = open()
        try {
            var first = 0
            var three = 0
            cases.forEachIndexed { index, case ->
                val row = glide(decoder, case, strokes(way, case, pack, GlideFinger(ZHUYIN_KEYS, miss = 0.3f, bow = 0.06f, seed = index * 1000L + 7)))
                if (row.firstOrNull() == case.sentence) first++
                if (case.sentence in row.take(3)) three++
            }
            return first to three
        } finally {
            decoder.close()
        }
    }

    /** The sentence as pieces: a glide, or the glyph of a syllable that is one key and is tapped. */
    private fun strokes(way: Way, case: DecoderBenchmark.Case, pack: WordPack, finger: GlideFinger): List<Any> {
        val bodies = case.reading.map { it.trim('ˊ', 'ˇ', 'ˋ', '˙') }
        val pieces = when (way) {
            Way.SYLLABLE -> bodies.map(::listOf)
            Way.WORD -> cut(bodies, words(case.sentence, pack))
            else -> {
                // As many words as it takes for four syllables.
                val lengths = ArrayList<Int>()
                for (word in words(case.sentence, pack)) if (lengths.isEmpty() || lengths.last() >= 4) lengths += word else lengths[lengths.lastIndex] += word
                cut(bodies, lengths)
            }
        }
        return pieces.flatMap { piece ->
            when {
                piece.joinToString("").toSet().size == 1 -> piece
                way == Way.RESTS -> listOf(finger.over(*piece.toTypedArray()))
                else -> listOf(finger.over(piece.joinToString("")))
            }
        }
    }

    private fun cut(bodies: List<String>, lengths: List<Int>): List<List<String>> {
        var at = 0
        return lengths.map { length -> bodies.subList(at, at + length).also { at += length } }
    }

    /** The longest words the lexicon knows, from the front. */
    private fun words(sentence: String, pack: WordPack): List<Int> {
        val lengths = ArrayList<Int>()
        var at = 0
        while (at < sentence.length) {
            var length = minOf(4, sentence.length - at)
            while (length > 1 && pack.words.find(sentence.substring(at, at + length)).let { it < 0 || !pack.words.isKnown(it) }) length--
            lengths += length
            at += length
        }
        return lengths
    }

    private fun glide(decoder: FeixueDecoder, case: DecoderBenchmark.Case, pieces: List<Any>): List<String> {
        val reading = OpenReading()
        val typing = GlideTyping(
            object : GlideHost {
                override fun isZhuyin() = true
                override fun open() = reading.typed()
                override fun context() = case.before
                override fun glideWords(): GlideWords? = decoder.glideWords()
                override fun syllables() = this@GlideAccuracyTest.syllables
                override fun englishWords() = emptyList<Pair<String, Int>>()
                override fun ownWords() = emptyList<String>()
                override fun showGuesses(texts: List<String>) = Unit
                override fun typeZhuyin(syllables: List<SyllableReading>, ways: KeyReadings) = reading.insertGlide(reading.typed().size, syllables, ways)
                override fun typeEnglish(words: List<String>) = Unit
                override fun typedNothing() = Unit
            },
            { it.run() }, { it.run() },
        )
        for (piece in pieces) {
            if (piece is GlidePath) {
                typing.ended(GlideStroke(piece, ZHUYIN_KEYS))
            } else {
                reading.replace(reading.typed() + SyllableReading(piece as String, ZhuyinTone.NONE))
            }
        }
        if (reading.isEmpty) return emptyList()
        return decoder.decode(DecodeQuery(reading.readings(), case.before, glide = reading.glide())) {}.sentences.map { it.text }
    }

    private fun open(): FeixueDecoder {
        val editor = LinkedBlockingQueue<Runnable>()
        val decoder = FeixueDecoder()
        DecoderLoader(data, { editor += it }, { error -> editor += Runnable { throw error } }).load(decoder)
        repeat(3) { requireNotNull(editor.poll(60, TimeUnit.SECONDS)) { "the files did not open" }.run() }
        return decoder
    }

    private companion object {
        val FILES = listOf("existing", "homophones", "oov", "user-reported", "user-typing")

        /** The path is worked out in floating point, which may differ a little from one processor to another. */
        const val SLACK = 4
    }
}
