package com.fskeyboard.ime.lingxi

import kotlin.math.ln

/**
 * Viterbi 指定詞加分（自然對數）。BopoMola 的 WORD_BOOST = 2.0（log10，core/src/lm.rs），
 * 約等於自然對數 4.6。靈犀先取一個 log10 單位（ln 10 ≈ 2.3），不到一半，保守起見。
 */
internal val LINGXI_WORD_BOOST: Double = ln(10.0)

/** 異體排序：少用寫法的 prw 至多是常用寫法的這個倍數。 */
internal const val LINGXI_VARIANT_FACTOR = 0.99f

internal class VariantRule(val syllables: List<String>, val rare: String, val common: String)

internal class WordRule(val syllables: List<String>, val word: String)

/** BopoMola 三張 CC0 規則表（見 app/src/main/assets/lingxi-rules/README.md）。 */
internal class LingxiRules(
    val variants: List<VariantRule> = emptyList(),
    val protects: List<WordRule> = emptyList(),
    val boostRules: List<WordRule> = emptyList(),
) {
    private val boostByWord: Map<String, List<List<String>>> =
        boostRules.groupBy({ it.word }, { it.syllables })

    val hasBoost: Boolean get() = boostByWord.isNotEmpty()

    /** [syllables] 的 [at] 起 [len] 個音節用了 [surface]，且是指定詞時回傳加分，否則 0。 */
    fun boostFor(
        syllables: List<String>,
        at: Int,
        len: Int,
        openTone: BooleanArray,
        surface: String,
    ): Double {
        val readings = boostByWord[surface] ?: return 0.0
        for (reading in readings) {
            if (reading.size != len) continue
            var same = true
            for (step in 0 until len) {
                val typed = syllables[at + step]
                val want = reading[step]
                val open = openTone.size == syllables.size && openTone[at + step]
                if (typed != want && !(open && toneless(typed) == toneless(want))) {
                    same = false
                    break
                }
            }
            if (same) return LINGXI_WORD_BOOST
        }
        return 0.0
    }

    /**
     * 統計第一名 [top] 在某段用了保護詞（讀音相同）時，[reordered] 的第一名必須也在同一段保有它。
     * 不成立回傳 false，呼叫端維持統計順序。
     */
    fun keepsProtected(syllables: List<String>, top: String, reordered: String): Boolean {
        for (rule in protects) {
            var from = top.indexOf(rule.word)
            while (from >= 0) {
                val at = top.codePointCount(0, from)
                val len = rule.syllables.size
                if (at + len <= syllables.size && syllables.subList(at, at + len) == rule.syllables) {
                    val to = reordered.offsetOrNull(at)
                    if (to == null || !reordered.startsWith(rule.word, to)) return false
                }
                from = top.indexOf(rule.word, from + 1)
            }
        }
        return true
    }

    /** 只留詞庫裡真有的（讀音, 詞）；沒有的略過並 log。異體排序由詞庫自己略過。 */
    fun presentIn(lexicon: LingxiLexicon, log: (String) -> Unit = {}): LingxiRules {
        fun keep(kind: String, rules: List<WordRule>) = rules.filter {
            val found = lexicon.entriesFor(it.syllables, it.word).isNotEmpty()
            if (!found) log("lingxi $kind skipped ${it.syllables.joinToString("-")} ${it.word}")
            found
        }
        return LingxiRules(variants, keep("rerank-protect", protects), keep("word-boost", boostRules))
    }

    companion object {
        val EMPTY = LingxiRules()

        /** 任一張表壞掉不讓載入失敗：該行略過並 log。 */
        fun parse(
            variantOrder: List<String>?,
            rerankProtect: List<String>?,
            wordBoost: List<String>?,
            log: (String) -> Unit = {},
        ): LingxiRules {
            val variants = ArrayList<VariantRule>()
            for (cols in rows(variantOrder)) {
                if (cols.size < 3 || cols[1] == cols[2]) {
                    log("lingxi rules variant-order bad row skipped")
                    continue
                }
                variants += VariantRule(readingOf(cols[0]), cols[1], cols[2])
            }
            val protects = ArrayList<WordRule>()
            for (cols in rows(rerankProtect)) {
                if (cols.size < 2) continue
                protects += WordRule(readingOf(cols[1]), cols[0])
            }
            val boosts = ArrayList<WordRule>()
            for (cols in rows(wordBoost)) {
                if (cols.size < 2) continue
                boosts += WordRule(readingOf(cols[1]), cols[0])
            }
            return LingxiRules(variants, protects, boosts)
        }

        private fun rows(lines: List<String>?): List<List<String>> {
            if (lines == null) return emptyList()
            return lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        }

        /** BopoMola 的音節以 - 或空白分隔；靈犀的讀音是音節清單。 */
        internal fun readingOf(text: String): List<String> =
            text.split('-', ' ').filter { it.isNotEmpty() }

        private fun toneless(syllable: String): String = syllable.trimEnd('ˊ', 'ˇ', 'ˋ', '˙')
    }
}

private fun String.offsetOrNull(codePoints: Int): Int? {
    if (codePoints > codePointCount(0, length)) return null
    return offsetByCodePoints(0, codePoints)
}
