package com.fskeyboard.ime.rerank

import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fskeyboard.ime.candidate.Candidate
import com.fskeyboard.ime.rerank.onnx.OnnxModelStore
import com.fskeyboard.ime.rerank.onnx.OnnxRerankModel
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

/**
 * Minimal stand-in for the phase 0 ONNX measurement. Phase 0 is not on main
 * (PR #15). This test times the same call: [OnnxRerankModel.score], window 5,
 * empty contextBefore, five warmup calls dropped, nearest-rank off device.
 *
 * It does not drive ChiaKey. The five strings are fixed, so this is not the
 * phase 0 keystroke corpus. Session options are the production ones: one
 * thread, all graph opts, sequential.
 */
@RunWith(AndroidJUnit4::class)
class OnnxRerankTimingTest {
    @Test(timeout = 15 * 60 * 1000)
    fun onnxInferWindow5() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val header = ArrayList<String>()
        val rows = ArrayList<Row>()
        var model: OnnxRerankModel? = null
        var complete = false
        try {
            header += "label: CI 模擬器數據，僅供前後比較"
            header += "method: minimal-equivalent"
            header += "sdk_int: ${Build.VERSION.SDK_INT}"
            header += "abis: ${Build.SUPPORTED_ABIS.joinToString(",")}"
            header += "fingerprint: ${Build.FINGERPRINT}"
            header += "onnx_window: $WINDOW"
            header += "onnx_warmup: $WARMUP"
            header += "onnx_measured: $MEASURED"
            header += "context_before: empty"
            header += "threads: 1"
            val store = OnnxModelStore(context)
            val present = store.hasModel()
            header += "rerank_model: ${if (present) "present" else "absent"}"
            check(present) { "assets/rerank/model.onnx is missing" }
            val loaded = OnnxRerankModel(store = store, encoder = ContextCandidateEncoder())
            model = loaded
            loaded.load()
            val cases = cases()
            check(cases.all { it.candidates.size == WINDOW })
            repeat(WARMUP) {
                val nanos = score(loaded, cases.first())
                rows += Row("warmup", "onnx_infer", nanos, "window=$WINDOW")
            }
            repeat(MEASURED) { index ->
                val nanos = score(loaded, cases[index % cases.size])
                rows += Row("measured", "onnx_infer", nanos, "window=$WINDOW")
                Log.i(TAG, "latency infer window=$WINDOW ns=$nanos")
            }
            complete = true
        } finally {
            header += "status: ${if (complete) "complete" else "incomplete"}"
            writeSamples(context, header, rows)
            model?.close()
        }
    }

    private fun score(model: OnnxRerankModel, case: Case): Long {
        val start = System.nanoTime()
        val scores = model.score(
            NeuralRerankInput(
                contextBefore = "",
                preedit = case.preedit,
                candidates = case.candidates,
            ),
        )
        val nanos = System.nanoTime() - start
        check(scores.size == case.candidates.size) { "score length ${scores.size}" }
        check(scores.all { it.isFinite() }) { "non-finite score" }
        return nanos
    }

    private fun writeSamples(context: android.content.Context, header: List<String>, rows: List<Row>) {
        val dir = File(context.filesDir, "rerank-timing")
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
                append(row.extra)
                append('\n')
            }
        }
        FileOutputStream(file).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        Log.i(TAG, "latency rerank samples bytes=${file.length()} path=${file.absolutePath}")
    }

    private fun cases(): List<Case> {
        val rows = listOf(
            "ㄉㄜ˙" to listOf("的", "得", "地", "德", "底"),
            "ㄕˋ" to listOf("是", "事", "市", "式", "世"),
            "ㄧˋ" to listOf("一", "以", "已", "意", "義"),
            "ㄐㄧㄣ" to listOf("金", "今", "斤", "津", "筋"),
            "ㄊㄞˊ" to listOf("台", "臺", "抬", "苔", "颱"),
            "ㄨㄛˇ" to listOf("我", "窩", "倭", "萵", "喔"),
            "ㄋㄧˇ" to listOf("你", "妳", "尼", "泥", "呢"),
            "ㄏㄠˇ" to listOf("好", "號", "豪", "毫", "郝"),
            "ㄓㄨˋ" to listOf("住", "注", "著", "助", "祝"),
            "ㄐㄧㄣㄊㄧㄢ" to listOf("今天", "金田", "津天", "斤天", "今田"),
        )
        return rows.map { (preedit, texts) ->
            Case(preedit, texts.mapIndexed { index, text -> Candidate(text, engineIndex = index) })
        }
    }

    private class Case(val preedit: String, val candidates: List<Candidate>)

    private class Row(val kind: String, val metric: String, val nanos: Long, val extra: String)

    companion object {
        private const val TAG = "FsKeyboard"
        const val WINDOW = 5
        const val WARMUP = 5
        const val MEASURED = 100
    }
}
