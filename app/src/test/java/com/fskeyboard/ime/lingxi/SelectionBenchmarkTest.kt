package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.selection.SyllableAlt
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

    private class Variant(val mode: String, val model: Boolean, val alt: Boolean, val open: Boolean = false)

    private fun label(mode: String) = when (mode) {
        "model" -> "模型重排"
        "stat-alt" -> "統計順序＋鄰鍵讀音"
        "model-alt" -> "模型重排＋鄰鍵讀音"
        "stat-open" -> "統計順序（不打聲調）"
        "model-open" -> "模型重排（不打聲調）"
        else -> "統計順序"
    }

    private class Score(var sentences: Int = 0, var exact: Int = 0, var chars: Int = 0, var errors: Int = 0)

    @Test
    fun printBaseline() {
        val pack = findDir("data/lingxi")?.takeIf { File(it, "data/lexicon.bin").isFile }
        assumeTrue("data/lingxi pack missing", pack != null)
        val evalRoot = findDir("data/eval/bopomola")
        assumeTrue("data/eval/bopomola missing", evalRoot != null)
        val typoRoot = findDir("data/eval/typo")
        val alternativesFor = alternativesBuilder()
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
            // 每個檔跑四種：統計／模型，各自不傳與傳入鄰鍵替代讀音。
            val variants = listOf(
                Variant("stat", false, false), Variant("model", true, false),
                Variant("stat-alt", false, true), Variant("model-alt", true, true),
            )
            // bopomola 另外跑兩種「不打聲調」：每個音節都拿掉聲調符號、標成沒打聲調，和手機上只打聲母韻母一樣。
            val openVariants = listOf(Variant("stat-open", false, false, true), Variant("model-open", true, false, true))
            val typoTotals = LinkedHashMap<String, Score>()
            fun runFile(name: String, root: File, into: MutableMap<String, Score>, withOpen: Boolean) {
                val file = File(root, name)
                if (!file.isFile) return
                val cases = load(file)
                for (variant in if (withOpen) variants + openVariants else variants) {
                    fun pick(c: Case): LingxiResult {
                        if (variant.open) {
                            val bare = c.syllables.map { it.trimEnd('ˊ', 'ˇ', 'ˋ', '˙') }
                            return engine.select(
                                bare, c.context, null, useModel = variant.model,
                                openTone = BooleanArray(bare.size) { true },
                            )
                        }
                        return engine.select(
                            c.syllables, c.context, null, useModel = variant.model,
                            alternatives = if (variant.alt) alternativesFor?.invoke(c.syllables) else null,
                        )
                    }
                    // 先暖機，避免第一句把 JIT 計入。
                    cases.take(5).forEach { pick(it) }
                    val score = Score()
                    val times = ArrayList<Long>()
                    for (c in cases) {
                        val t0 = System.nanoTime()
                        val result = pick(c)
                        times += System.nanoTime() - t0
                        val top = result.candidates.firstOrNull().orEmpty()
                        score.sentences++
                        if (top == c.sentence) score.exact++
                        score.chars += c.sentence.length
                        score.errors += minOf(editDistance(top, c.sentence), c.sentence.length)
                    }
                    times.sort()
                    val acc = if (score.chars == 0) 0.0 else 1.0 - score.errors.toDouble() / score.chars
                    into.getOrPut(variant.mode) { Score() }.let {
                        it.sentences += score.sentences
                        it.exact += score.exact
                        it.chars += score.chars
                        it.errors += score.errors
                    }
                    tsv.append(
                        "%s\t%s\t%d\t%d\t%.4f\t%.2f\t%.2f\n".format(
                            name.substringAfterLast('/'), variant.mode, score.sentences, score.exact, acc,
                            pct(times, 0.50) / 1e6, pct(times, 0.95) / 1e6,
                        ),
                    )
                    sb.append(
                        "| %s | %s | %d | %.1f%% | %.1f%% | %.2f | %.2f |\n".format(
                            name.substringAfterLast('/'), label(variant.mode),
                            score.sentences,
                            100.0 * score.exact / maxOf(1, score.sentences),
                            100.0 * acc,
                            pct(times, 0.50) / 1e6,
                            pct(times, 0.95) / 1e6,
                        ),
                    )
                }
            }
            for (name in files) runFile(name, evalRoot!!, totals, withOpen = true)
            if (typoRoot != null) {
                sb.append("| 打錯讀音評測 | | | | | | |\n")
                runFile("typo.txt", typoRoot, typoTotals, withOpen = false)
            }
            for ((mode, t) in totals) {
                sb.append(
                    "| 合計 | %s | %d | %.1f%% | %.1f%% | | |\n".format(
                        label(mode),
                        t.sentences,
                        100.0 * t.exact / maxOf(1, t.sentences),
                        100.0 * (1.0 - t.errors.toDouble() / maxOf(1, t.chars)),
                    ),
                )
            }
            val gate = gateAgainstBaseline(File(evalRoot, "baseline.tsv"), totals)
            sb.append(gate.report)
            val typoGate = gateTypo(typoRoot?.let { File(it, "baseline.tsv") }, typoTotals)
            sb.append(typoGate.report)
            println(sb)
            val out = File(System.getProperty("user.dir") ?: ".", "build/reports/selection-benchmark")
            out.mkdirs()
            File(out, "selection-benchmark.md").writeText(sb.toString().trimStart())
            File(out, "selection-benchmark.tsv").writeText(tsv.toString())
            if (System.getenv("CI") == "true") {
                assertTrue(gate.report, gate.ok)
                assertTrue(typoGate.report, typoGate.ok)
            }
        } finally {
            engine.close()
        }
    }

    /**
     * 掃 altWin × altLambda：每組印 bopomola 兩種模式的首選總數與 typo 首選數。
     * 很慢（18 組 × 四千多次 select），預設不跑；`ALT_SWEEP=1` 才執行，結果寫到 build/reports/selection-benchmark/alt-sweep.md。
     */
    @Test
    fun sweepAlternativeThresholds() {
        assumeTrue("set ALT_SWEEP=1 to run", System.getenv("ALT_SWEEP") == "1")
        val pack = findDir("data/lingxi")?.takeIf { File(it, "data/lexicon.bin").isFile }
        assumeTrue("data/lingxi pack missing", pack != null)
        val evalRoot = findDir("data/eval/bopomola")
        assumeTrue("data/eval/bopomola missing", evalRoot != null)
        val typoRoot = findDir("data/eval/typo")
        val alternativesFor = alternativesBuilder()
        assumeTrue("syllables.tsv missing", alternativesFor != null)
        val rulesDir = findDir("app/src/main/assets/lingxi-rules") ?: findDir("src/main/assets/lingxi-rules")
        fun table(name: String): List<String>? = rulesDir?.let { File(it, name) }?.takeIf { it.isFile }?.readLines()
        val rules = LingxiRules.parse(table("variant-order.tsv"), table("rerank-protect.tsv"), table("word-boost.tsv"))
        val engine = loadLingxiEngine(pack!!, null, {}, rules)
        val savedWin = altWin
        val savedLambda = altLambda
        try {
            val names = listOf(
                "existing.txt", "homophones.txt", "oov.txt",
                "user-reported.txt", "user-typing.txt", "holdout-2026-10-03/holdout.txt",
            )
            val bopomola = names.map { File(evalRoot, it) }.filter { it.isFile }.flatMap { load(it) }
            val typo = typoRoot?.let { File(it, "typo.txt") }?.takeIf { it.isFile }?.let { load(it) }.orEmpty()
            fun exact(cases: List<Case>, model: Boolean, alt: Boolean) = cases.count { c ->
                val top = engine.select(
                    c.syllables, c.context, null, useModel = model,
                    alternatives = if (alt) alternativesFor!!.invoke(c.syllables) else null,
                ).candidates.firstOrNull().orEmpty()
                top == c.sentence
            }
            val baseStat = exact(bopomola, model = false, alt = false)
            val baseModel = exact(bopomola, model = true, alt = false)
            val sb = StringBuilder("基準（不傳替代）：統計 $baseStat、模型 $baseModel\n\n")
            sb.append("| altWin | λ | bopomola 統計 | bopomola 模型 | typo 統計 | typo 模型 | 不少於基準 |\n|---|---|---|---|---|---|---|\n")
            for (win in listOf(3.0, 4.0, 5.0, 6.0, 7.0, 8.0)) {
                for (lambda in listOf(1.0, 1.5, 2.0)) {
                    altWin = win
                    altLambda = lambda
                    val s = exact(bopomola, model = false, alt = true)
                    val m = exact(bopomola, model = true, alt = true)
                    val ts = exact(typo, model = false, alt = true)
                    val tm = exact(typo, model = true, alt = true)
                    val ok = if (s >= baseStat && m >= baseModel) "是" else "否"
                    sb.append("| %.1f | %.1f | %d | %d | %d | %d | %s |\n".format(win, lambda, s, m, ts, tm, ok))
                }
            }
            println(sb)
            val out = File(System.getProperty("user.dir") ?: ".", "build/reports/selection-benchmark")
            out.mkdirs()
            File(out, "alt-sweep.md").writeText(sb.toString())
        } finally {
            altWin = savedWin
            altLambda = savedLambda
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
        for ((base, want) in expected) {
            // 不傳與傳入鄰鍵替代讀音，兩種都不能比基準少。不打聲調的模式沒有鄰鍵版本，只比自己。
            for (mode in if (base.endsWith("-open")) listOf(base) else listOf(base, "$base-alt")) {
                val got = totals[mode]?.exact ?: 0
                val mark = if (got >= want) "OK" else "下降"
                if (got < want) ok = false
                sb.append("- %s：%d → %d（%+d）%s\n".format(label(mode), want, got, got - want, mark))
            }
        }
        return Gate(ok, sb.toString())
    }

    /**
     * 打錯讀音評測：開啟鄰鍵讀音後的整句首選數不得少於關閉時；
     * data/eval/typo/baseline.tsv 有的話（格式同 baseline.tsv），每種模式也不得少於它。
     */
    private fun gateTypo(baseline: File?, totals: Map<String, Score>): Gate {
        if (totals.isEmpty()) return Gate(true, "\n沒有 data/eval/typo，不評打錯讀音。\n")
        val sb = StringBuilder("\n打錯讀音評測（整句首選數）：\n")
        var ok = true
        for (base in listOf("stat", "model")) {
            val off = totals[base]?.exact ?: 0
            val on = totals["$base-alt"]?.exact ?: 0
            val mark = if (on >= off) "OK" else "下降"
            if (on < off) ok = false
            sb.append("- %s：關閉 %d → 開啟 %d（%+d）%s\n".format(label(base), off, on, on - off, mark))
        }
        if (baseline != null && baseline.isFile) {
            val expected = HashMap<String, Int>()
            for (line in baseline.readLines().drop(1)) {
                val cols = line.split('\t')
                if (cols.size >= 4) expected[cols[1]] = (expected[cols[1]] ?: 0) + (cols[3].toIntOrNull() ?: 0)
            }
            for ((mode, want) in expected) {
                val got = totals[mode]?.exact ?: 0
                val mark = if (got >= want) "OK" else "下降"
                if (got < want) ok = false
                sb.append("- 基準 %s：%d → %d（%+d）%s\n".format(label(mode), want, got, got - want, mark))
            }
        }
        return Gate(ok, sb.toString())
    }

    /** 標準注音鍵盤（同 ZhuyinLayout 與直式交錯）的鄰鍵讀音，等於手機上只有幾何混淆的設定。 */
    private fun alternativesBuilder(): ((List<String>) -> List<List<SyllableAlt>>?)? {
        val file = findFile("app/src/main/assets/zhuyin/syllables.tsv") ?: return null
        val table = file.inputStream().use { com.fskeyboard.ime.keyboard.SyllableTable.read(it) }
        val stagger = listOf(0f, 1f / 3f, 2f / 3f, 0f)
        val areas = com.fskeyboard.ime.keyboard.ZhuyinLayout.rows.flatMapIndexed { row, keys ->
            keys.mapIndexed { column, key ->
                com.fskeyboard.ime.keyboard.KeyArea(key.label, column + stagger[row] + 0.5f, row + 0.5f, 1f, 1f)
            }
        }
        val model = com.fskeyboard.ime.keyboard.ConfusionModel(areas)
        val alternatives = com.fskeyboard.ime.keyboard.ReadingAlternatives(table) { model }
        return { syllables ->
            val readings = syllables.map { syllable ->
                val mark = syllable.lastOrNull()?.takeIf { it in "ˊˇˋ˙" }
                val body = if (mark == null) syllable else syllable.dropLast(1)
                val tone = when (mark) {
                    'ˊ' -> com.fskeyboard.ime.keyboard.ZhuyinTone.SECOND
                    'ˇ' -> com.fskeyboard.ime.keyboard.ZhuyinTone.THIRD
                    'ˋ' -> com.fskeyboard.ime.keyboard.ZhuyinTone.FOURTH
                    '˙' -> com.fskeyboard.ime.keyboard.ZhuyinTone.NEUTRAL
                    else -> com.fskeyboard.ime.keyboard.ZhuyinTone.LEVEL
                }
                val nearby = body.map { glyph ->
                    com.fskeyboard.ime.keyboard.TouchModel.withAdjacent(
                        listOf(com.fskeyboard.ime.keyboard.NearbyKey(glyph.toString(), 1f)),
                        glyph.toString(),
                        areas,
                    )
                }
                com.fskeyboard.ime.candidate.SyllableReading(body, tone, nearby)
            }
            alternatives.build(readings)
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

    private fun findFile(relative: String): File? {
        val cwd = File(System.getProperty("user.dir") ?: return null)
        val parent = cwd.parentFile ?: cwd
        return listOf(File(cwd, relative), File(parent, relative)).firstOrNull { it.isFile }
    }

    private fun findDir(relative: String): File? {
        val cwd = File(System.getProperty("user.dir") ?: return null)
        val parent = cwd.parentFile ?: cwd
        return listOf(File(cwd, relative), File(parent, relative)).firstOrNull { it.isDirectory }
    }
}
