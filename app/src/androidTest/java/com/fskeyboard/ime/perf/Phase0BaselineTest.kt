package com.fskeyboard.ime.perf

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.candidate.CandidatePreference
import com.fskeyboard.ime.candidate.CandidatePresenter
import com.fskeyboard.ime.candidate.PartialLexicon
import com.fskeyboard.ime.candidate.WordContinuations
import com.fskeyboard.ime.compose.ZhuyinCompositionSession
import com.fskeyboard.ime.compose.ZhuyinHost
import com.fskeyboard.ime.engine.BundledChiaKeyLexicon
import com.fskeyboard.ime.engine.ChiaKeyIndexPlan
import com.fskeyboard.ime.engine.ChiaKeyRuntime
import com.fskeyboard.ime.engine.ChiaKeySession
import com.fskeyboard.ime.engine.ChiaKeyUnigramScan
import com.fskeyboard.ime.engine.EngineSnapshot
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.ZhuyinLayout
import com.fskeyboard.ime.latency.Phase0Timing
import com.fskeyboard.ime.lexicon.AssetLexicon
import com.fskeyboard.ime.selection.ChiaKeySelectionEngine
import com.fskeyboard.ime.selection.SelectionContext
import com.fskeyboard.ime.selection.SelectionResult
import com.fskeyboard.ime.engine.ChiaKeyFrame
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.rerank.CandidatePipeline
import com.fskeyboard.ime.rerank.ContextCandidateEncoder
import com.fskeyboard.ime.rerank.NeuralRerankInput
import com.fskeyboard.ime.rerank.OnnxCandidateRanker
import com.fskeyboard.ime.rerank.RerankLogger
import com.fskeyboard.ime.rerank.onnx.OnnxModelStore
import com.fskeyboard.ime.rerank.onnx.OnnxRerankModel
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Phase 0 baseline. Drives the zhuyin session and the partial lexicon with a fixed
 * input set. It does not pick candidates and does not write them back into the session.
 *
 * Samples land in files/phase0/samples.tsv. Percentiles are computed off the device
 * by tools/phase0-summary.py so this process does not round them a second way.
 */
@RunWith(AndroidJUnit4::class)
class Phase0BaselineTest {
    @After
    fun clearHook() {
        Phase0Timing.onLookupNanos = null
    }

    @Test(timeout = 30 * 60 * 1000)
    fun phase0Baseline() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ChiaKeyRuntime.resetForTest()
        val rows = ArrayList<Row>()
        val header = ArrayList<String>()
        var session: ChiaKeySession? = null
        var pipeline: CandidatePipeline? = null
        var inferModel: OnnxRerankModel? = null
        var worker: ExecutorService? = null
        var complete = false
        try {
            header += "label: CI 模擬器數據，僅供前後比較"
            header += "sdk_int: ${Build.VERSION.SDK_INT}"
            header += "abis: ${Build.SUPPORTED_ABIS.joinToString(",")}"
            header += "fingerprint: ${Build.FINGERPRINT}"
            header += "heap_max: ${Runtime.getRuntime().maxMemory()}"
            header += "warmup_passes: $WARMUP_PASSES"
            header += "measured_passes: $MEASURED_PASSES"
            header += "onnx_window: $ONNX_WINDOW"
            header += "onnx_warmup: $ONNX_WARMUP"
            header += "corpus: ${CORPUS.joinToString("|")}"
            header += "percentile: nearest-rank (percent * n + 99) / 100 on the sample integers"
            Log.i(TAG, "latency harness heap_max=${Runtime.getRuntime().maxMemory()}")

            for (phrase in CORPUS) {
                for (ch in phrase) {
                    check(ch.toString() in KEY_BY_LABEL) { "corpus glyph not on the layout: $ch" }
                }
            }

            val root = File(context.filesDir, "chiakey")
            val opened = ChiaKeySession(root)
            session = opened
            val copyStart = System.nanoTime()
            BundledChiaKeyLexicon.install(
                openAsset = { context.assets.open(BundledChiaKeyLexicon.ASSET) },
                destination = opened.database,
            )
            val copyNanos = System.nanoTime() - copyStart
            check(opened.database.isFile) {
                "Missing ${BundledChiaKeyLexicon.ASSET}. The phase 0 job downloads the lexicon release."
            }
            rows += Row("startup", "db_copy", copyNanos, "bytes=${opened.database.length()}")
            Log.i(TAG, "chiakey copy ${copyNanos / 1_000_000L}ms")

            val openStart = System.nanoTime()
            check(opened.open()) { "ChiaKeySession.open returned false" }
            val openNanos = System.nanoTime() - openStart
            rows += Row("startup", "engine_open", openNanos, "")
            Log.i(TAG, "chiakey open ${openNanos / 1_000_000L}ms")

            val pool = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "fskeyboard-english").apply { isDaemon = true }
            }
            worker = pool
            val continuations = try {
                context.assets.open(LEXICON_BIN).use { input ->
                    WordContinuations.open(input.readBytes())
                }
            } catch (_: Exception) {
                null
            }
            val lexiconBin = if (continuations != null) "present" else "absent"
            header += "lexicon_bin: $lexiconBin"
            val lexicon = AssetLexicon(
                context = context,
                post = { it.run() },
                worker = pool,
                continuations = continuations,
                partial = PartialLexicon.EMPTY,
            )
            val store = OnnxModelStore(context)
            val rerankModel = if (store.hasModel()) "present" else "absent"
            header += "rerank_model: $rerankModel"
            val keyRanker = OnnxCandidateRanker(
                model = OnnxRerankModel(store = store, encoder = ContextCandidateEncoder()),
                enabled = { true },
                logger = RerankLogger { message -> Log.i(TAG, message) },
            )
            keyRanker.load()
            val keyPipeline = CandidatePipeline(reranker = keyRanker)
            pipeline = keyPipeline
            var shown: List<Candidate> = emptyList()
            var preedit = ""
            val preference = CandidatePreference()
            val selection = ChiaKeySelectionEngine(
                partial = { lexicon.currentPartial() },
                lingxi = null,
            )
            val presenter = CandidatePresenter(
                pipeline = keyPipeline,
                preference = preference,
                post = { it.run() },
                closed = { false },
                contextBefore = { "" },
                dropUnusedHabits = { false },
                savePreference = { },
                onPresented = { shown = it },
            )
            val host = object : ZhuyinHost {
                override fun mode(): KeyboardMode = KeyboardMode.ZHUYIN
                override fun commit(text: String) = Unit
                override fun apply(snapshot: EngineSnapshot) {
                    preedit = snapshot.preedit
                    presenter.publish(snapshot, KeyboardMode.ZHUYIN, KeyboardMode.ZHUYIN)
                }
                override fun edit(block: () -> Unit) = block()
                override fun promote(candidate: Candidate) = Unit
                override fun rememberPhrase(candidate: Candidate) = Unit
                override fun savePreference() = Unit
                override fun createdMatching(reading: String): List<Candidate> = emptyList()
                override fun refreshIdleSuggestions() = Unit
                override fun propose(
                    frame: ChiaKeyFrame,
                    reading: List<SyllableReading>,
                    rankLocked: Boolean,
                ): SelectionResult {
                    return selection.propose(
                        frame,
                        SelectionContext(
                            reading = reading,
                            recentText = "",
                            userPreference = preference,
                            continuations = lexicon.currentContinuations(),
                            rankLocked = rankLocked,
                        ),
                    )
                }
                override fun noteKeyStarted(nanos: Long) = selection.noteKeyStarted(nanos)
                override fun resetSelection() = selection.resetHint()
            }
            val composition = ZhuyinCompositionSession(
                engine = opened,
                lexicon = lexicon,
                host = host,
                lingxi = null,
            )
            var lookupNanos = -1L
            Phase0Timing.onLookupNanos = { lookupNanos = it }

            fun stroke(label: String): KeyAction.Bopomofo {
                val key = KEY_BY_LABEL.getValue(label)
                return KeyAction.Bopomofo(label, key)
            }

            fun clearComposition() {
                var guard = 0
                while (composition.hasComposition) {
                    check(guard < 64) {
                        "composition stuck reading=${composition.previewReading}"
                    }
                    // ZhuyinStateController sends backspace here, not to onKey.
                    check(composition.onBackspace()) { "backspace was not consumed" }
                    guard += 1
                }
            }

            fun typePhrase(phrase: String, kind: String, keepForOnnx: Boolean): List<OnnxCase> {
                clearComposition()
                val cases = ArrayList<OnnxCase>()
                for (ch in phrase) {
                    val label = ch.toString()
                    val action = stroke(label)
                    lookupNanos = -1L
                    val start = System.nanoTime()
                    val consumed = composition.onKey(action)
                    val keyNanos = System.nanoTime() - start
                    check(consumed) { "key not consumed: $label" }
                    val looked = lookupNanos
                    check(looked >= 0L) { "lookup was not timed for $label" }
                    rows += Row(kind, "key_to_first_candidate", keyNanos, "label=$label")
                    rows += Row(kind, "lookup", looked, "label=$label")
                    Log.i(
                        TAG,
                        "latency key-to-first-candidate ns=$keyNanos lookup ns=$looked phase=$kind label=$label",
                    )
                    if (keepForOnnx && shown.size >= ONNX_WINDOW) {
                        cases += OnnxCase(preedit, shown.take(ONNX_WINDOW).map { it.copy() })
                    }
                }
                return cases
            }

            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            val job = IndexJob()
            val started = CountDownLatch(1)
            val finished = CountDownLatch(1)
            Thread({
                var claimed = false
                try {
                    claimed = ChiaKeyRuntime.claimScan()
                    check(claimed) { "claimScan returned false" }
                    started.countDown()
                    var built: PartialLexicon? = null
                    var scanSum = 0L
                    var buildSum = 0L
                    for (syllables in ChiaKeyIndexPlan.ranges()) {
                        val builder = PartialLexicon.Builder()
                        val scanStart = System.nanoTime()
                        ChiaKeyUnigramScan.read(root, syllables) { qstring, text, probability ->
                            builder.add(qstring, text, probability)
                        }
                        val scanSlice = System.nanoTime() - scanStart
                        scanSum += scanSlice
                        val buildStart = System.nanoTime()
                        val index = builder.build()
                        val buildSlice = System.nanoTime() - buildStart
                        buildSum += buildSlice
                        Log.i(
                            TAG,
                            "chiakey scan ${scanSlice / 1_000_000L}ms build ${buildSlice / 1_000_000L}ms words=${index.wordCount}",
                        )
                        built = index
                    }
                    val index = checkNotNull(built) { "scan produced no index" }
                    Log.i(TAG, "chiakey unigram index ready: ${index.wordCount} words")
                    job.scanNanos = scanSum
                    job.buildNanos = buildSum
                    job.lexicon = index
                    ChiaKeyRuntime.offer(index, done = true)
                } catch (error: Throwable) {
                    job.error = error
                    Log.w(TAG, "chiakey unigram index failed", error)
                } finally {
                    if (claimed) ChiaKeyRuntime.finishScan()
                    if (started.count > 0) started.countDown()
                    finished.countDown()
                }
            }, "fskeyboard-chiakey-index").start()

            check(started.await(60, TimeUnit.SECONDS)) { "scan thread did not start" }
            job.error?.let { throw it }
            val firstLabel = CORPUS.first().first().toString()
            val firstAction = stroke(firstLabel)
            val first = onMain(8 * 60) {
                lookupNanos = -1L
                val start = System.nanoTime()
                val consumed = composition.onKey(firstAction)
                val keyNanos = System.nanoTime() - start
                val running = finished.count > 0
                check(consumed) { "first character was not consumed" }
                val looked = lookupNanos
                check(looked >= 0L) { "first character lookup was not timed" }
                FirstChar(keyNanos, looked, running)
            }
            val scanRunning = first.scanRunning
            Log.i(
                TAG,
                "latency startup scan_running_at_first_char_return=$scanRunning " +
                    "first_char_ns=${first.keyNanos} first_char_lookup_ns=${first.lookupNanos}",
            )
            check(finished.await(8, TimeUnit.MINUTES)) { "unigram scan did not finish" }
            job.error?.let { throw it }
            val indexed = checkNotNull(job.lexicon) { "scan finished without an index" }
            check(indexed.wordCount > 0) { "unigram scan indexed no words" }
            header += "words: ${indexed.wordCount}"
            header += "scan_running_at_first_char_return: $scanRunning"
            rows += Row("startup", "startup_scan", job.scanNanos, "words=${indexed.wordCount}")
            rows += Row("startup", "startup_build", job.buildNanos, "words=${indexed.wordCount}")
            rows += Row(
                "startup",
                "first_char",
                first.keyNanos,
                "label=$firstLabel scan_running_at_first_char_return=$scanRunning",
            )
            rows += Row("startup", "first_char_lookup", first.lookupNanos, "label=$firstLabel")
            Log.i(
                TAG,
                "latency startup scan_ns=${job.scanNanos} build_ns=${job.buildNanos} " +
                    "first_char_ns=${first.keyNanos} scan_running_at_first_char_return=$scanRunning " +
                    "words=${indexed.wordCount}",
            )

            onMain(60) { clearComposition() }
            lexicon.replacePartial(indexed)
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()

            val onnxCases = ArrayList<OnnxCase>()
            onMain(10 * 60) {
                repeat(WARMUP_PASSES) {
                    for (phrase in CORPUS) typePhrase(phrase, "warmup", keepForOnnx = false)
                }
                repeat(MEASURED_PASSES) {
                    for (phrase in CORPUS) onnxCases += typePhrase(phrase, "measured", keepForOnnx = true)
                }
                clearComposition()
            }

            if (rerankModel == "present") {
                val model = OnnxRerankModel(
                    store = OnnxModelStore(context),
                    encoder = ContextCandidateEncoder(),
                )
                inferModel = model
                val cases = onnxCases.filter { it.candidates.size == ONNX_WINDOW }
                header += "onnx_cases: ${cases.size}"
                try {
                    model.load()
                    if (cases.isNotEmpty()) {
                        repeat(ONNX_WARMUP) { score(model, cases.first()) }
                        for (case in cases) {
                            val nanos = score(model, case)
                            rows += Row("measured", "onnx_infer", nanos, "window=$ONNX_WINDOW")
                            Log.i(TAG, "latency infer window=$ONNX_WINDOW ns=$nanos")
                        }
                    }
                } catch (error: Throwable) {
                    header += "onnx_error: ${error.javaClass.simpleName}"
                    Log.i(TAG, "latency infer window=$ONNX_WINDOW status=failed ${error.javaClass.simpleName}")
                }
            } else {
                header += "onnx_cases: 0"
                Log.i(TAG, "latency infer window=$ONNX_WINDOW status=absent")
            }
            complete = true
        } finally {
            header += "status: ${if (complete) "complete" else "incomplete"}"
            writeSamples(context, header, rows)
            Phase0Timing.onLookupNanos = null
            pipeline?.close()
            inferModel?.close()
            session?.close()
            worker?.shutdownNow()
            ChiaKeyRuntime.resetForTest()
        }
    }

    /** Wall time of [OnnxRerankModel.score], the call inside NeuralCandidateReranker.infer. */
    private fun score(model: OnnxRerankModel, case: OnnxCase): Long {
        val start = System.nanoTime()
        model.score(
            NeuralRerankInput(
                contextBefore = "",
                preedit = case.preedit,
                candidates = case.candidates,
            ),
        )
        return System.nanoTime() - start
    }

    private fun <T> onMain(timeoutSeconds: Long, block: () -> T): T {
        check(Looper.myLooper() != Looper.getMainLooper()) { "onMain called from the main thread" }
        val done = CountDownLatch(1)
        var result: Result<T>? = null
        Handler(Looper.getMainLooper()).post {
            result = runCatching(block)
            done.countDown()
        }
        check(done.await(timeoutSeconds, TimeUnit.SECONDS)) {
            "main thread timed out after ${timeoutSeconds}s"
        }
        return checkNotNull(result).getOrThrow()
    }

    private fun writeSamples(context: android.content.Context, header: List<String>, rows: List<Row>) {
        val dir = File(context.filesDir, "phase0")
        if (!dir.isDirectory && !dir.mkdirs()) error("cannot create ${dir.absolutePath}")
        val file = File(dir, "samples.tsv")
        val text = buildString {
            for (line in header) {
                append("# ")
                append(line.replace('\n', ' '))
                append('\n')
            }
            append("kind\tmetric\tnanos\textra\n")
            for (row in rows) {
                append(row.kind)
                append('\t')
                append(row.metric)
                append('\t')
                append(row.nanos)
                append('\t')
                append(row.extra.replace('\t', ' ').replace('\n', ' '))
                append('\n')
            }
        }
        FileOutputStream(file).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        Log.i(TAG, "latency phase0 samples bytes=${file.length()} path=${file.absolutePath}")
    }

    private class IndexJob {
        @Volatile var scanNanos: Long = 0
        @Volatile var buildNanos: Long = 0
        @Volatile var lexicon: PartialLexicon? = null
        @Volatile var error: Throwable? = null
    }

    private class FirstChar(val keyNanos: Long, val lookupNanos: Long, val scanRunning: Boolean)

    private class OnnxCase(val preedit: String, val candidates: List<Candidate>)

    private class Row(val kind: String, val metric: String, val nanos: Long, val extra: String)

    companion object {
        private const val TAG = "FsKeyboard"
        private const val LEXICON_BIN = "lexicon/lexicon.bin"
        const val WARMUP_PASSES = 1
        const val MEASURED_PASSES = 3
        const val ONNX_WINDOW = 5
        const val ONNX_WARMUP = 5

        val CORPUS: List<String> = listOf(
            "ㄉㄜ˙",
            "ㄋㄧˇㄏㄠˇ",
            "ㄊㄞˊㄨㄢ",
            "ㄓㄨˋㄧㄣ",
            "ㄐㄧㄣㄊㄧㄢ",
            "ㄎㄜˇㄧˇ",
            "ㄨㄛˇㄇㄣ˙",
            "ㄕㄣˊㄇㄜ˙",
            "ㄘㄜˋㄕˋ",
            "ㄋㄧˇㄏㄠˇㄇㄚ",
            "ㄓㄨˋㄧㄣㄕㄨㄖㄨˋ",
        )

        private val KEY_BY_LABEL: Map<String, Char> = ZhuyinLayout.keys.associate { it.label to it.key }
    }
}
