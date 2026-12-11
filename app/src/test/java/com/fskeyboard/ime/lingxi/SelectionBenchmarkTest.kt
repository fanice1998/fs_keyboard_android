package com.fskeyboard.ime.lingxi

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 選字評測基準：逐句把讀音交給 [LingxiEngine.select]，量整句首選率、字準確率與每次 select 的耗時。
 * 沒有 data/lingxi 靈犀包或評測檔時跳過。
 * 結果印出，也寫到 build/reports/selection-benchmark/（表格 .md 與逐列 .tsv），CI 會貼到執行摘要。
 * 在 CI 上（CI=true）且有 data/eval/bopomola/baseline.tsv 時，任一模式的整句首選總數比基準少就失敗；
 * 耗時只回報不擋，因為 JVM 耗時不等於手機實機延遲，只用來前後比較。
 */
class SelectionBenchmarkTest {
    private class Case(val context: String, val sentence: String, val syllables: List<String>)

    private class Score(var sentences: Int = 0, var exact: Int = 0, var chars: Int = 0, var errors: Int = 0)

    @Test
    fun printBaseline() {
        val pack = findDir("data/lingxi")?.takeIf { File(it, "data/lexicon.bin").isFile }
        assumeTrue("data/lingxi pack missing", pack != null)
        val evalRoot = findDir("data/eval/bopomola")
        assumeTrue("data/eval/bopomola missing", evalRoot != null)
        val rulesDir = findDir("app/src/main/assets/lingxi-rules") ?: findDir("src/main/assets/lingxi-rules")
        fun table(name: String): List<String>? = rulesDir?.let { File(it, name) }?.takeIf { it.isFile }?.readLines()
        val rules = LingxiRules.parse(
            table("variant-order.tsv"), table("rerank-protect.tsv"), table("word-boost.tsv"),
        )
        val loadLog = ArrayList<String>()
        val engine = loadLingxiEngine(pack!!, null, { loadLog += it }, rules)
        try {
            val files = listOf(
                "existing.txt", "homophones.txt", "oov.txt",
                "user-reported.txt", "user-typing.txt", "holdout-2026-10-03/holdout.txt",
            )
            val tsv = StringBuilder("file\tmode\tsentences\texact\tchar_acc\tp50_ms\tp95_ms\n")
            val totals = LinkedHashMap<String, Score>()
            val sb = StringBuilder("\n選字評測基準（JVM，僅供前後比較）\n")
            sb.append(ruleCoverage(rules, loadLog))
            sb.append("| 檔 | 模式 | 句數 | 整句首選率 | 字準確率 | select p50 ms | select p95 ms |\n")
            sb.append("|---|---|---|---|---|---|---|\n")
            for (name in files) {
                val file = File(evalRoot, name)
                if (!file.isFile) continue
                val cases = load(file)
                for (useModel in listOf(false, true)) {
                    // 先暖機，避免第一句把 JIT 計入。
                    cases.take(5).forEach { engine.select(it.syllables, it.context, null, useModel = useModel) }
                    val score = Score()
                    val times = ArrayList<Long>()
                    for (c in cases) {
                        val t0 = System.nanoTime()
                        val result = engine.select(c.syllables, c.context, null, useModel = useModel)
                        times += System.nanoTime() - t0
                        val top = result.candidates.firstOrNull().orEmpty()
                        score.sentences++
                        if (top == c.sentence) score.exact++
                        score.chars += c.sentence.length
                        score.errors += minOf(editDistance(top, c.sentence), c.sentence.length)
                    }
                    times.sort()
                    val acc = if (score.chars == 0) 0.0 else 1.0 - score.errors.toDouble() / score.chars
                    val mode = if (useModel) "model" else "stat"
                    totals.getOrPut(mode) { Score() }.let {
                        it.sentences += score.sentences
                        it.exact += score.exact
                        it.chars += score.chars
                        it.errors += score.errors
                    }
                    tsv.append(
                        "%s\t%s\t%d\t%d\t%.4f\t%.2f\t%.2f\n".format(
                            name.substringAfterLast('/'), mode, score.sentences, score.exact, acc,
                            pct(times, 0.50) / 1e6, pct(times, 0.95) / 1e6,
                        ),
                    )
                    sb.append(
                        "| %s | %s | %d | %.1f%% | %.1f%% | %.2f | %.2f |\n".format(
                            name.substringAfterLast('/'),
                            if (useModel) "模型重排" else "統計順序",
                            score.sentences,
                            100.0 * score.exact / maxOf(1, score.sentences),
                            100.0 * acc,
                            pct(times, 0.50) / 1e6,
                            pct(times, 0.95) / 1e6,
                        ),
                    )
                }
            }
            for ((mode, t) in totals) {
                sb.append(
                    "| 合計 | %s | %d | %.1f%% | %.1f%% | | |\n".format(
                        if (mode == "model") "模型重排" else "統計順序",
                        t.sentences,
                        100.0 * t.exact / maxOf(1, t.sentences),
                        100.0 * (1.0 - t.errors.toDouble() / maxOf(1, t.chars)),
                    ),
                )
            }
            val gate = gateAgainstBaseline(File(evalRoot, "baseline.tsv"), totals)
            sb.append(gate.report)
            println(sb)
            val out = File(System.getProperty("user.dir") ?: ".", "build/reports/selection-benchmark")
            out.mkdirs()
            File(out, "selection-benchmark.md").writeText(sb.toString().trimStart())
            File(out, "selection-benchmark.tsv").writeText(tsv.toString())
            if (System.getenv("CI") == "true") {
                assertTrue(gate.report, gate.ok)
            }
        } finally {
            engine.close()
        }
    }

    private class Gate(val ok: Boolean, val report: String)

    /** 三張規則表在這份靈犀詞庫裡實際生效幾列（詞庫沒有的列在載入時略過）。 */
    private fun ruleCoverage(rules: LingxiRules, loadLog: List<String>): String {
        fun skipped(kind: String) = loadLog.count { it.startsWith("lingxi $kind skipped") }
        val lowered = loadLog.firstNotNullOfOrNull {
            it.removePrefix("lingxi variant order lowered=").takeIf { rest -> rest != it }?.toIntOrNull()
        } ?: 0
        return "\n規則表生效：異體排序 %d/%d 組（降了 %d 個寫法）、重排保護 %d/%d、指定詞加分 %d/%d\n\n".format(
            rules.variants.size - skipped("variant-order"), rules.variants.size, lowered,
            rules.protects.size - skipped("rerank-protect"), rules.protects.size,
            rules.boostRules.size - skipped("word-boost"), rules.boostRules.size,
        )
    }

    /** 每個模式的整句首選總數不得少於 baseline.tsv 記下的數字。 */
    private fun gateAgainstBaseline(baseline: File, totals: Map<String, Score>): Gate {
        if (!baseline.isFile) return Gate(true, "\n沒有 baseline.tsv，不比較。\n")
        val expected = HashMap<String, Int>()
        for (line in baseline.readLines().drop(1)) {
            val cols = line.split('\t')
            if (cols.size < 4) continue
            expected[cols[1]] = (expected[cols[1]] ?: 0) + (cols[3].toIntOrNull() ?: 0)
        }
        val sb = StringBuilder("\n與基準比較（整句首選總數）：\n")
        var ok = true
        for ((mode, want) in expected) {
            val got = totals[mode]?.exact ?: 0
            val mark = if (got >= want) "OK" else "下降"
            if (got < want) ok = false
            sb.append("- %s：%d → %d（%+d）%s\n".format(if (mode == "model") "模型重排" else "統計順序", want, got, got - want, mark))
        }
        return Gate(ok, sb.toString())
    }

    private fun load(file: File): List<Case> = file.readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 3) return@mapNotNull null
            val syllables = parts[2].trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (syllables.isEmpty()) null else Case(parts[0], parts[1], syllables)
        }

    private fun pct(sorted: List<Long>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val i = minOf(sorted.size - 1, Math.ceil(p * sorted.size).toInt() - 1).coerceAtLeast(0)
        return sorted[i].toDouble()
    }

    private fun editDistance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val sub = prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(sub, prev[j] + 1, cur[j - 1] + 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    private fun findDir(relative: String): File? {
        val cwd = File(System.getProperty("user.dir") ?: return null)
        val parent = cwd.parentFile ?: cwd
        return listOf(File(cwd, relative), File(parent, relative)).firstOrNull { it.isDirectory }
    }
}
