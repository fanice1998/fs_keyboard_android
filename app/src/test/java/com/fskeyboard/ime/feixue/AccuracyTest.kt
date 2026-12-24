package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.decoder.DecoderFolder
import com.fskeyboard.ime.decoder.DecoderLoader
import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.keyboard.SyllableTable
import com.fskeyboard.ime.selection.DecoderBenchmark
import com.fskeyboard.ime.selection.DecoderBenchmark.Mode
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The engine with its real tables and models on the sentences in `data/eval`. Clearly fewer right first candidates
 * than in `data/eval/baseline.tsv` fail the test on CI, so a change can't make the keyboard worse unnoticed.
 * The files are not in git: without `tools/fetch-feixue.sh` this is skipped.
 */
class AccuracyTest {
    private val root = File(System.getProperty("user.dir").orEmpty()).let { if (it.name == "app") it.parentFile!! else it }

    private class Row(val file: String, val mode: Mode, val sentences: Int, val first: Int) {
        override fun toString() = "$file\t$mode\t$sentences\t$first"
    }

    @Test
    fun noFewerSentencesRightThanBefore() {
        val data = root.resolve("data/feixue")
        assumeTrue("no pack in $data", data.resolve("words.pack").isFile)
        val rows = measure(data)
        val report = report(rows, baseline())
        println(report)
        root.resolve("app/build/reports/selection-benchmark").run {
            mkdirs()
            resolve("selection-benchmark.md").writeText(report)
            resolve("baseline.tsv").writeText(rows.joinToString("\n", "$HEADER\n", "\n"))
        }
        if (System.getenv("CI") == "true") assertTrue(report, worse(rows, baseline()).isEmpty())
    }

    /** Several engines side by side: the model takes most of the time, and it uses few of the cores. */
    private fun measure(data: File): List<Row> {
        val syllables = root.resolve("app/src/main/assets/zhuyin/syllables.tsv").inputStream().use { SyllableTable.read(it) }
        val work = FILES.flatMap { (name, modes) -> modes.map { name to it } }.flatMap { (name, mode) ->
            DecoderBenchmark.load(root.resolve("data/eval/$name")).chunked(20).map { Triple(name, mode, it) }
        }
        val left = LinkedBlockingQueue(work)
        val rows = ConcurrentLinkedQueue<Row>()
        val pool = Executors.newFixedThreadPool(ENGINES)
        try {
            List(ENGINES) {
                pool.submit {
                    val decoder = open(data)
                    try {
                        while (true) {
                            val (name, mode, cases) = left.poll() ?: break
                            val score = DecoderBenchmark.accuracy(decoder, cases, mode, syllables)
                            rows += Row(name, mode, score.sentences, score.first)
                        }
                    } finally {
                        decoder.close()
                    }
                }
            }.forEach { it.get() }
        } finally {
            pool.shutdownNow()
        }
        return FILES.flatMap { (name, modes) ->
            modes.map { mode ->
                val parts = rows.filter { it.file == name && it.mode == mode }
                Row(name, mode, parts.sumOf { it.sentences }, parts.sumOf { it.first })
            }
        }
    }

    private fun open(data: File): FeixueDecoder {
        val editor = LinkedBlockingQueue<Runnable>()
        val decoder = FeixueDecoder()
        val files = DecoderFolder(data, root.resolve("app/src/main/assets/word-rules"))
        DecoderLoader(files, { editor += it }, { error -> editor += Runnable { throw error } }).load(decoder)
        // The tables, the reranker, 會意.
        repeat(3) { requireNotNull(editor.poll(60, TimeUnit.SECONDS)) { "the files did not open" }.run() }
        return decoder
    }

    private fun baseline(): List<Row> = root.resolve("data/eval/baseline.tsv").readLines()
        .filter { it.isNotBlank() && it != HEADER }
        .map { it.split('\t') }
        .map { Row(it[0], Mode.valueOf(it[1]), it[2].toInt(), it[3].toInt()) }

    /** One sentence more in one file may cost one in another, so the folders are compared as a whole. */
    private fun totals(rows: List<Row>): Map<Pair<String, Mode>, Int> =
        rows.groupBy { it.file.substringBefore('/') to it.mode }.mapValues { (_, group) -> group.sumOf { it.first } }

    private fun worse(rows: List<Row>, before: List<Row>): List<Pair<String, Mode>> {
        val now = totals(rows)
        return totals(before).filter { (key, first) -> (now[key] ?: 0) < first - rounding }.keys.toList()
    }

    private fun report(rows: List<Row>, before: List<Row>): String = buildString {
        append("選字準確度：第一個候選就是整句的句數\n\n| 檔案 | 打法 | 句數 | 之前 | 現在 |\n|---|---|---|---|---|\n")
        for (row in rows) {
            val old = before.firstOrNull { it.file == row.file && it.mode == row.mode }?.first ?: "沒有"
            append("| ${row.file} | ${NAMES[row.mode]} | ${row.sentences} | $old | ${row.first} |\n")
        }
        val now = totals(rows)
        val worse = worse(rows, before)
        append("\n處理器：$processor，容許少 $rounding 句\n\n")
        for ((key, first) in totals(before)) {
            append("- ${key.first}，${NAMES[key.second]}：$first → ${now[key] ?: 0}${if (key in worse) "，變差了" else ""}\n")
        }
    }

    private companion object {
        const val HEADER = "file\tmode\tsentences\tfirst"
        const val ENGINES = 3

        private val cpu = File("/proc/cpuinfo").takeIf { it.isFile }?.readLines().orEmpty()
        val processor = cpu.firstOrNull { it.startsWith("model name") }?.substringAfter(':')?.trim() ?: "不明"

        /**
         * 會意 is quantized. An x86 processor with VNNI multiplies its 8 bit numbers exactly, as a phone does, and the
         * baseline comes from one. Others cut off large products, which costs a few sentences more.
         */
        val rounding = if (cpu.none { it.startsWith("flags") } || cpu.any { "vnni" in it }) 3 else 8

        /** Every tone typed, and the way a phone does it for someone who types no tones. */
        val TYPED_RIGHT = listOf(Mode.TONED, Mode.OPEN_NEIGHBOURS)
        val TYPED_WRONG = listOf(Mode.TONED_NEIGHBOURS, Mode.OPEN_NEIGHBOURS)
        val FILES = listOf(
            "bopomola/existing.txt" to TYPED_RIGHT,
            "bopomola/homophones.txt" to TYPED_RIGHT,
            "bopomola/oov.txt" to TYPED_RIGHT,
            "bopomola/user-reported.txt" to TYPED_RIGHT,
            "bopomola/user-typing.txt" to TYPED_RIGHT,
            "bopomola/holdout-2026-10-03/holdout.txt" to TYPED_RIGHT,
            "typo/typo.txt" to TYPED_WRONG,
        ) + listOf("neighbour", "several", "missing", "extra", "order", "tone").map { "slips/$it.txt" to listOf(Mode.PRESSED) }
        val NAMES = mapOf(
            Mode.TONED to "有打聲調",
            Mode.TONED_NEIGHBOURS to "有打聲調，開按鍵容錯",
            Mode.OPEN_NEIGHBOURS to "沒打聲調，開按鍵容錯",
            Mode.PRESSED to "照實際按的鍵，沒打聲調",
        )
    }
}
