package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.keyboard.isAbbreviated
import com.fskeyboard.ime.selection.SyllableAlt
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** 只打聲母：每個字只打第一個注音，也要有詞句可選。前半用小詞庫，最後一項用靈犀包（沒有就跳過）。 */
class LingxiAbbreviationTest {
    private val forms = listOf(
        "ㄅ", "ㄅㄚˋ", "ㄅㄚ˙", "ㄅㄨˋ", "ㄅㄧㄥˋ", "ㄓ", "ㄓㄠˇ", "ㄉㄠˋ", "ㄉㄜ˙",
        "ㄋㄧˇ", "ㄋㄧㄢˊ", "ㄏㄠˇ", "ㄏㄡˋ", "ㄨㄛˇ", "ㄨˇ",
    ).sorted()

    private fun row(surface: String, flags: Int, vararg reading: String) =
        LexiconRow(IntArray(reading.size) { forms.indexOf(reading[it]).also { id -> check(id >= 0) } }, surface, 1f, flags)

    /** Word to unigram. The lexicon's own prior is 1 for every row, as it nearly is in the real pack. */
    private val counts = sortedMapOf<String, Float>(
        compareBy { it.toByteArray(Charsets.UTF_8).joinToString("") { b -> "%02x".format(b) } },
    ).apply {
        putAll(
            mapOf(
                "爸爸" to 1e-3f, "不" to 2e-2f, "並" to 1e-3f, "爸" to 1e-4f, "你好" to 1e-3f, "年後" to 1e-5f,
                "知道" to 3e-3f, "不知道" to 1e-3f, "我" to 3e-2f, "五" to 1e-3f, "你" to 1e-2f, "好" to 1e-2f,
                "知" to 1e-5f, "找到" to 1e-4f, "後" to 1e-3f, "年" to 1e-3f, "的" to 5e-2f, "到" to 1e-3f,
            ),
        )
    }

    private val lm: LingxiLm = run {
        val words = counts.keys.toList()
        val bytes = words.map { it.toByteArray(Charsets.UTF_8) }
        val off = IntArray(words.size + 1)
        for (index in bytes.indices) off[index + 1] = off[index] + bytes[index].size
        LingxiLm(
            bytes.fold(ByteArray(0)) { all, next -> all + next }, off,
            FloatArray(words.size) { counts.getValue(words[it]) }, IntArray(words.size + 1), ByteArray(0), ByteArray(0),
        )
    }

    private val lexicon = decodeLexicon(
        encodeLexicon(
            forms,
            listOf(
                // The real pack has rows like this one: a supplement stored under a bare 聲母.
                row("㧍", LINGXI_SUPPLEMENT_FLAG, "ㄅ"),
                row("爸爸", 0, "ㄅㄚˋ", "ㄅㄚ˙"), row("爸", 0, "ㄅㄚˋ"), row("不", 0, "ㄅㄨˋ"), row("並", 0, "ㄅㄧㄥˋ"),
                row("年後", 0, "ㄋㄧㄢˊ", "ㄏㄡˋ"), row("你好", 0, "ㄋㄧˇ", "ㄏㄠˇ"),
                row("你", 0, "ㄋㄧˇ"), row("年", 0, "ㄋㄧㄢˊ"), row("好", 0, "ㄏㄠˇ"), row("後", 0, "ㄏㄡˋ"),
                row("不知道", 0, "ㄅㄨˋ", "ㄓ", "ㄉㄠˋ"), row("知道", 0, "ㄓ", "ㄉㄠˋ"), row("找到", 0, "ㄓㄠˇ", "ㄉㄠˋ"),
                row("知", 0, "ㄓ"), row("到", 0, "ㄉㄠˋ"), row("的", 0, "ㄉㄜ˙"), row("我", 0, "ㄨㄛˇ"), row("五", 0, "ㄨˇ"),
            ),
        ),
    )

    private class Scorer : LingxiScorer {
        val textOnly = ArrayList<Boolean>()
        override val manifest = LingxiManifest(1.0, 1.0, false, emptySet(), emptySet(), "", "", emptyList())
        override fun score(context: String, reading: List<String>, candidates: List<String>, textOnly: Boolean): DoubleArray {
            this.textOnly += textOnly
            return DoubleArray(candidates.size)
        }
        override fun warm() = Unit
    }

    private fun engine(scorer: LingxiScorer? = null) =
        LingxiEngine(LingxiTables(lexicon, lm, LingxiCensus(1, 1, 1, 1, 1, 1)), scorer)

    private fun pick(vararg syllables: String, open: BooleanArray = BooleanArray(syllables.size) { true }) =
        engine().select(syllables.toList(), "", null, openTone = open).candidates

    @Test
    fun onlyTheInitialsStillGiveSentences() {
        assertEquals("爸爸爸爸", pick("ㄅ", "ㄅ", "ㄅ", "ㄅ").first())
        assertEquals("不知道", pick("ㄅ", "ㄓ", "ㄉ").first())
    }

    @Test
    fun theCommonWordComesFirst() {
        assertEquals("你好", pick("ㄋ", "ㄏ").first())
        assertTrue("年後" in pick("ㄋ", "ㄏ"))
        assertEquals("不", pick("ㄅ").first())
    }

    @Test
    fun aRowStoredUnderABareInitialDoesNotTakeItOver() {
        assertFalse("㧍" in pick("ㄅ"))
        assertTrue(engine().rankedHits(listOf("ㄅ"), booleanArrayOf(true)).any { it.surface == "並" })
    }

    @Test
    fun finishedSyllablesAndInitialsMix() {
        assertEquals("我不知道", pick("ㄨㄛ", "ㄅ", "ㄓ", "ㄉ").first())
        assertEquals("我不知道", pick("ㄨ", "ㄅ", "ㄓ", "ㄉ").first())
        assertEquals("你好", pick("ㄋㄧ", "ㄏ").first())
        // ㄅㄨ is finished, so it is 不 and never ㄅㄧㄥ.
        assertTrue(pick("ㄅㄨ", "ㄏ").all { it.startsWith("不") })
    }

    @Test
    fun aChosenToneStillFilters() {
        val rows = pick("ㄋ", "ㄏˋ", open = booleanArrayOf(true, false))
        assertTrue(rows.toString(), "年後" in rows)
        assertFalse(rows.toString(), "你好" in rows)
    }

    @Test
    fun aSyllabicInitialMeansItselfWithoutALoneInitial() {
        assertEquals(listOf("知"), pick("ㄓ"))
        assertFalse(isAbbreviated(listOf("ㄓ", "ㄕ")))
        assertTrue(isAbbreviated(listOf("ㄓ", "ㄉ")))
    }

    @Test
    fun neighbourKeysAreOnlyTriedForOneLoneInitial() {
        fun rows(vararg syllables: String) = engine().select(
            syllables.toList(), "", null, openTone = BooleanArray(syllables.size) { true },
            alternatives = List(syllables.size) { if (it == 0) listOf(SyllableAlt("ㄨㄛ", -0.1)) else emptyList() },
        )
        assertTrue(rows("ㄅ", "ㄏㄠ").candidates.any { it.startsWith("我") })
        assertTrue(rows("ㄅ", "ㄏ").altReadings.isEmpty())
    }

    @Test
    fun theKeyPathLeavesTheModelToTheBackground() {
        val scorer = Scorer()
        val engine = engine(scorer)
        val result = engine.select(
            listOf("ㄋ", "ㄏ"), "", null,
            deadlineNs = System.nanoTime() + 60_000_000_000L, openTone = booleanArrayOf(true, true),
        )
        assertTrue(scorer.textOnly.isEmpty())
        assertNotNull(result.deferred)
        assertEquals("你好", result.candidates.first())
        engine.rerankDeferred(result.deferred!!)
        assertEquals(listOf(true), scorer.textOnly)
    }

    @Test
    fun theShippedPackGuessesEverydayPhrases() {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        val pack = listOf(File(cwd, "data/lingxi"), File(cwd.absoluteFile.parentFile ?: cwd, "data/lingxi"))
            .firstOrNull { File(it, "data/lexicon.bin").isFile }
        assumeTrue("data/lingxi pack missing", pack != null)
        val engine = loadLingxiEngine(pack!!)
        try {
            fun rows(vararg syllables: String) = engine.select(
                syllables.toList(), "", null, useModel = false, openTone = BooleanArray(syllables.size) { true },
            ).candidates
            assertTrue(rows("ㄅ", "ㄅ", "ㄅ", "ㄅ").size >= 3)
            assertTrue("你好" in rows("ㄋ", "ㄏ"))
            assertTrue("對不起" in rows("ㄉ", "ㄅ", "ㄑ").take(3))
            assertTrue("沒關係" in rows("ㄇ", "ㄍ", "ㄒ").take(3))
            assertTrue("謝謝你" in rows("ㄒ", "ㄒ", "ㄋ").take(3))
            assertTrue("我不知道" in rows("ㄨㄛ", "ㄅ", "ㄓ", "ㄉ").take(3))
            assertTrue(rows("ㄐ", "ㄊ", "ㄊ", "ㄑ", "ㄏ", "ㄏ").first().startsWith("今天天氣"))
        } finally {
            engine.close()
        }
    }
}
