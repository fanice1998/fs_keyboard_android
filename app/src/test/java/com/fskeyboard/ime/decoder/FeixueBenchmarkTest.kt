package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.DecoderBenchmark
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Prints [DecoderBenchmark] for the real pack and model, which are not in git: put `words.pack` (made by
 * PackTool), `model.onnx`, `vocab.json` and 會意's three `tinylm` files into `data/feixue`. Without them it is skipped.
 */
class FeixueBenchmarkTest {
    @Test
    fun report() {
        val root = File(System.getProperty("user.dir").orEmpty()).let { if (it.name == "app") it.parentFile else it }
        val data = root.resolve("data/feixue")
        assumeTrue("no pack in $data", data.resolve("words.pack").isFile)
        benchmark(
            DecoderFolder(data, root.resolve("app/src/main/assets/lingxi-rules")),
            root.resolve("app/src/main/assets/zhuyin/syllables.tsv"),
            listOf(root.resolve("data/eval/typo/typo.txt")),
        )
    }
}

/** Opens [data] the way the keyboard does and measures it on [files]. */
internal fun benchmark(data: DecoderData, syllables: File, files: List<File>) {
    val editor = LinkedBlockingQueue<Runnable>()
    val decoder = FeixueDecoder()
    DecoderLoader(data, { editor += it }, { throw AssertionError(it) }).load(decoder)
    // The tables, the reranker, 會意.
    repeat(3) { requireNotNull(editor.poll(60, TimeUnit.SECONDS)) { "the files did not open" }.run() }
    try {
        DecoderBenchmark.report(decoder, syllables, files)
    } finally {
        decoder.close()
    }
}
