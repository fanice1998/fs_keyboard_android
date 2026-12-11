package com.fskeyboard.ime.lingxi

import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 選字評測基準：逐句把讀音交給 [LingxiEngine.select]，量整句首選率、字準確率與每次 select 的耗時。
 * 沒有 data/lingxi 靈犀包或評測檔時跳過。結果只印出，不做斷言，不改選字行為。
 * JVM 耗時不等於手機實機延遲，只用來前後比較。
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
        val engine = loadLingxiEngine(pack!!)
        try {
            val files = listOf(
                "existing.txt", "homophones.txt", "oov.txt",
                "user-reported.txt", "user-typing.txt", "holdout-2026-10-03/holdout.txt",
            )
            val sb = StringBuilder("\n選字評測基準（JVM，僅供前後比較）\n")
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
            println(sb)
        } finally {
            engine.close()
        }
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
