package com.fskeyboard.ime.lingxi

import com.fskeyboard.ime.candidate.BopomofoOrder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic fixtures only. No BopoMola data is stored in this repository. */
class FsModelTest {
    @Test
    fun sjlmReadsHeaderAndRows() {
        val model = readSjlm(sjlm())
        assertEquals(listOf("<s>", "</s>", "你", "好"), model.vocab)
        assertEquals(100L, model.total)
        assertEquals(0.5, model.discount, 0.0)
        assertArrayEquals(intArrayOf(0, 2), model.ctxId)
        assertArrayEquals(intArrayOf(0, 1, 3), model.ctxOff)
        assertArrayEquals(intArrayOf(2, 1, 3), model.nextId)
    }

    @Test
    fun mixJoinsVocabulariesAndWeighsBothSides() {
        val ours = LmColumns(
            words = listOf("<s>", "你", "們"),
            uni = floatArrayOf(0.2f, 0.5f, 0.3f),
            leftStart = intArrayOf(0, 0, 1, 1),
            right = intArrayOf(2),
            q = byteArrayOf(qOf(0.5)),
        )
        val mixed = decodeLmColumns(encodeLm(mixLanguageModels(ours, readSjlm(sjlm()), 0.5)))
        // </s> is dropped; 好 comes from BopoMola only.
        assertEquals(listOf("<s>", "你", "們", "好"), mixed.words)
        val raw = doubleArrayOf(0.5 * 0.2 + 0.5 * 0.1, 0.5 * 0.5 + 0.5 * 0.3, 0.5 * 0.3, 0.5 * 0.5)
        val sum = raw.sum()
        for (index in raw.indices) assertEquals(raw[index] / sum, mixed.uni[index].toDouble(), 1e-6)
        assertArrayEquals(intArrayOf(0, 1, 3, 3, 3), mixed.leftStart)
        assertArrayEquals(intArrayOf(1, 2, 3), mixed.right)
        assertClose(0.5 * (6 - 0.5) / 10, decode(mixed.q[0]))
        assertClose(0.5 * decode(qOf(0.5)), decode(mixed.q[1]))
        assertClose(0.5 * (9 - 0.5) / 12, decode(mixed.q[2]))
    }

    @Test
    fun lmColumnsRoundTrip() {
        val columns = LmColumns(
            words = listOf("<s>", "一", "二"),
            uni = floatArrayOf(0.1f, 0.6f, 0.3f),
            leftStart = intArrayOf(0, 1, 2, 2),
            right = intArrayOf(1, 2),
            q = byteArrayOf(10, 200.toByte()),
        )
        val back = decodeLmColumns(encodeLm(columns))
        assertEquals(columns.words, back.words)
        assertArrayEquals(columns.uni, back.uni, 0f)
        assertArrayEquals(columns.leftStart, back.leftStart)
        assertArrayEquals(columns.right, back.right)
        assertArrayEquals(columns.q, back.q)
    }

    @Test
    fun mergeAddsPrimaryAndSupplementRows() {
        val base = encodeLexicon(
            listOf("ㄋㄧˇ", "ㄏㄠˇ"),
            listOf(LexiconRow(intArrayOf(0), "你", 1f, 0)),
        )
        val tsv = listOf(
            "# header",
            "ㄋㄧˇ-ㄏㄠˇ\t你好\t-3.0\t補詞",
            "ㄋㄧˇ\t你\t-1.0\t補詞",
            "ㄋㄧ\t你\t-1.0\t補詞",
            "ㄏㄠˇ\t好\t-2.0\tbrand",
            "˙ㄇㄜ\t麼\t-2.5\tneutral",
            "ㄋㄧˇ\t妳\t-2.0\t萌典補詞",
            "ㄋㄧˇ-ㄋㄧˇ\t你\t-2.0\tcolloq",
            "ㄋㄧˇ-ㄏㄠˇ\t您\t-2.0\t補詞",
        )
        val merged = mergeBopomolaRows(base, setOf("你好", "你"), tsv.asSequence())
        assertEquals(4, merged.added)
        assertEquals(2, merged.primary)
        assertEquals(2, merged.excluded)
        val copied = decodeLexicon(merged.bytes).copyRows()
        fun row(surface: String, vararg forms: String): LexiconRow = copied.rows.single { candidate ->
            candidate.surface == surface && candidate.reading.map { copied.syllables[it] } == forms.toList()
        }
        assertEquals(1f, row("你好", "ㄋㄧˇ", "ㄏㄠˇ").prw, 0f)
        assertEquals(0, row("你好", "ㄋㄧˇ", "ㄏㄠˇ").flags)
        // A second reading of a word the lexicon already has gets the secondary prior.
        assertEquals(0.2f, row("你", "ㄋㄧ").prw, 0f)
        val brand = row("好", "ㄏㄠˇ")
        assertEquals(LINGXI_SUPPLEMENT_FLAG or 2, brand.flags)
        assertEquals(10.0.pow(-2.0).toFloat(), brand.prw, 1e-9f)
        // The neutral tone mark moves to the end of the syllable.
        assertEquals(LINGXI_SUPPLEMENT_FLAG or 2, row("麼", "ㄇㄜ˙").flags)
        assertTrue(copied.rows.none { it.surface == "妳" || it.surface == "您" })
        assertEquals(1, copied.rows.count { it.surface == "你" && it.reading.map { id -> copied.syllables[id] } == listOf("ㄋㄧˇ") })
    }

    @Test
    fun chiaKeyMergeKeepsFsModelSupplementBit() {
        val base = encodeLexicon(
            listOf("ㄋㄧˇ", "ㄏㄠˇ"),
            listOf(LexiconRow(intArrayOf(0), "你", 1f, 0)),
        )
        val fs = mergeBopomolaRows(base, emptySet(), sequenceOf("ㄏㄠˇ\t好\t-2.0\tbrand"))
        assertEquals(LINGXI_SUPPLEMENT_FLAG, fs.supplementMask)
        val chia = mergeChiaUnigrams(
            fs.bytes,
            listOf(ChiaUnigram(BopomofoOrder.qstring(listOf("ㄋㄧˇ")) ?: error("qstring"), "妳", -1.0)),
            fs.supplementMask,
        )
        assertEquals(fs.supplementMask, chia.supplementMask)
        val lexicon = decodeLexicon(chia.bytes, chia.supplementMask)
        assertTrue(lexicon.exact(listOf("ㄏㄠˇ")).single { it.surface == "好" }.supplement)
        assertTrue(lexicon.exact(listOf("ㄋㄧˇ")).single { it.surface == "妳" }.supplement)
    }

    private fun assertClose(expected: Double, actual: Double) {
        assertTrue("$actual vs $expected", actual / expected in 0.97..1.03)
    }

    private fun decode(q: Byte): Double = 10.0.pow(-(q.toInt() and 0xFF) / 255.0 * 8.0)

    private fun qOf(p: Double): Byte = Math.round(-kotlin.math.log10(p) * 255.0 / 8.0).toInt().toByte()

    /** <s> → 你 (6 of 10); 你 → </s> (3), 好 (9 of 12). Discount 0.5, 100 tokens. */
    private fun sjlm(): ByteArray {
        val out = ByteArrayOutputStream()
        fun put(size: Int, fill: ByteBuffer.() -> Unit) {
            val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
            buffer.fill()
            out.write(buffer.array())
        }
        out.write("SJLM0001".toByteArray(Charsets.ISO_8859_1))
        put(4 + 8 + 8 + 8) { putInt(4); putLong(100); putLong(10); putDouble(0.5) }
        for (word in listOf("<s>", "</s>", "你", "好")) {
            val bytes = word.toByteArray(Charsets.UTF_8)
            put(2) { putShort(bytes.size.toShort()) }
            out.write(bytes)
        }
        put(4 * 8) { longArrayOf(10, 10, 30, 50).forEach { putLong(it) } }
        put(4) { putInt(2) }
        put(2 * 4) { putInt(0); putInt(2) }
        put(2 * 8) { putLong(10); putLong(12) }
        put(3 * 4) { putInt(0); putInt(1); putInt(3) }
        put(4) { putInt(3) }
        put(3 * 4) { putInt(2); putInt(1); putInt(3) }
        put(3 * 4) { putInt(6); putInt(3); putInt(9) }
        return out.toByteArray()
    }
}
