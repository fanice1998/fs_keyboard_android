package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.candidate.WordContinuations
import com.fskeyboard.ime.decoder.DecoderFolder
import com.fskeyboard.ime.decoder.FeixueContinuing
import com.fskeyboard.ime.decoder.FeixueNetwork
import com.fskeyboard.ime.decoder.NextWords
import com.fskeyboard.ime.decoder.TextInput
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.selection.DecoderBenchmark
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The words offered after a finished text, on the sentences in `data/eval` that have text in front: how often one
 * of the first three is how the next sentence starts, from the tables alone and in 會意's order. See
 * `docs/perf/next-words.md`. Without the files of `tools/fetch-feixue.sh` and `tools/build-lexicon.sh` this is
 * skipped. `-Dnext.words.files=a,b` measures other files instead; it prints totals only.
 */
class NextWordsAccuracyTest {
    private val root = File(System.getProperty("user.dir").orEmpty()).let { if (it.name == "app") it.parentFile!! else it }

    private class Tally(var cases: Int = 0, var hits: Int = 0, var saved: Int = 0, var characters: Int = 0) {
        fun add(sentence: String, words: List<String>) {
            val best = words.take(SHOWN).filter { sentence.startsWith(it) }.maxOfOrNull { it.length } ?: 0
            cases++
            if (best > 0) hits++
            saved += best
            characters += sentence.length
        }

        override fun toString() = "$hits / $cases（%.1f%%），省下 %.1f%% 的字".format(100.0 * hits / cases, 100.0 * saved / characters)
    }

    @Test
    fun theOrderOfTheTextFindsTheNextWordAtLeastAsOftenAsTheTables() {
        val data = root.resolve("data/feixue")
        val lexicon = root.resolve("app/src/main/assets/lexicon/lexicon.bin")
        assumeTrue("no pack in $data", data.resolve("words.pack").isFile)
        assumeTrue("no $lexicon", lexicon.isFile)
        val files = System.getProperty("next.words.files")?.split(',')?.map(::File)
            ?: root.resolve("data/eval/bopomola").walk().filter { it.isFile && it.extension == "txt" }.sorted().toList()
        val cases = files.flatMap { DecoderBenchmark.load(it) }.filter { it.before.isNotEmpty() }
        val tables = WordContinuations.open(lexicon.readBytes())!!
        val folder = DecoderFolder(data)
        val jobs = LinkedBlockingQueue<Runnable>()
        val next = NextWords(
            folder.textVocabulary(),
            WordPack(folder.pack()).words,
            { FeixueContinuing(FeixueNetwork(folder.textNetwork(), TextInput::numbers)) },
            { jobs += it },
        )
        val before = Tally()
        val after = Tally()
        val start = System.nanoTime()
        try {
            for (case in cases) {
                before.add(case.sentence, tables.following(case.before))
                var ordered: List<String> = emptyList()
                next.ask(case.before, tables.following(case.before, NextWords.FROM_TABLES)) { ordered = it }
                requireNotNull(jobs.poll(60, TimeUnit.SECONDS)) { "no answer" }.run()
                after.add(case.sentence, ordered)
            }
        } finally {
            next.close()
        }
        val millis = (System.nanoTime() - start) / 1e6 / cases.size
        val report = "下一個詞：前 $SHOWN 個裡有下一句的開頭\n\n- 只用詞對：$before\n- 照會意排：$after\n- 平均每次 ${"%.0f".format(millis)} 毫秒\n"
        println(report)
        root.resolve("app/build/reports/next-words").run {
            mkdirs()
            resolve("next-words.md").writeText(report)
        }
        assertTrue(report, after.hits >= before.hits)
    }

    private companion object {
        const val SHOWN = 3
    }
}
