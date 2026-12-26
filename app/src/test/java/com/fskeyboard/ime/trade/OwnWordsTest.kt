package com.fskeyboard.ime.trade

import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.decoder.packOf
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnWordsTest {
    private val readings = OwnWordFile.Readings(
        WordPack(
            packOf(
                Words(
                    listOf(
                        Word("銀行", "ㄧㄣˊ ㄏㄤˊ"), Word("行", "ㄒㄧㄥˊ"), Word("銀", "ㄧㄣˊ"), Word("卡", "ㄎㄚˇ"), Word("的", "ㄉㄜ˙"),
                        Word("長", "ㄔㄤˊ"), Word("長", "ㄓㄤˇ"), Word("行長", "ㄏㄤˊ ㄓㄤˇ"),
                    ),
                    mapOf("銀行" to 1e-4, "行" to 1e-3, "銀" to 1e-5, "卡" to 1e-4, "的" to 1e-2, "長" to 1e-3, "行長" to 1e-7),
                ),
            ),
        ),
    )

    private fun read(text: String) = OwnWordFile.read(text, readings)

    private fun OwnWordFile.rows() = words.map { it.text + "=" + it.reading.joinToString(" ") }

    @Test
    fun aWordIsReadByTheWordsInIt() {
        assertEquals(listOf("銀行卡=ㄧㄣˊ ㄏㄤˊ ㄎㄚˇ", "卡行=ㄎㄚˇ ㄒㄧㄥˊ"), read("銀行卡\r\n卡行\n").rows())
    }

    @Test
    fun aWrittenReadingWins() {
        val given = listOf("卡行\tㄎㄚˇ ㄏㄤˊ", "卡行 ㄎㄚˇ-ㄏㄤˊ", "卡行,ㄎㄚˇ ㄏㄤˊ", "卡行　ㄎㄚˇ　ㄏㄤˊ")
        for (line in given) assertEquals(line, listOf("卡行=ㄎㄚˇ ㄏㄤˊ"), read(line).rows())
        assertEquals("the light tone in front", listOf("銀的=ㄧㄣˊ ㄉㄜ˙"), read("銀的 ㄧㄣˊ ˙ㄉㄜ").rows())
        assertEquals("a wrong one is worked out", listOf("卡行=ㄎㄚˇ ㄒㄧㄥˊ"), read("卡行 ㄎㄚˇ").rows())
    }

    @Test
    fun whatIsNoWordIsCounted() {
        val list = read("# 註解\n\n銀行卡\n123\n卡\n銀行卡\n銀行的銀行的銀行的\n鑫銀\n")
        assertEquals(listOf("銀行卡=ㄧㄣˊ ㄏㄤˊ ㄎㄚˇ"), list.rows())
        assertEquals(4, list.left)
        assertNull(readings.of(""))
    }

    @Test
    fun englishWordsAreKeptAsWritten() {
        val list = read("API\n銀行卡\nAzure DevOps\nkubectl, k9s\nAPI\n")
        assertEquals(listOf("API", "Azure", "DevOps", "kubectl", "k9s"), list.english)
        assertEquals(6, list.size)
        assertEquals(0, list.left)
    }

    @Test
    fun everyUsualEncodingIsRead() {
        val text = "銀行卡\n卡行\n"
        assertEquals(text, OwnWordFile.text(text.toByteArray()))
        assertEquals(text, OwnWordFile.text(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray()))
        assertEquals(text, OwnWordFile.text(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)))
        assertEquals(text, OwnWordFile.text(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)))
        assertEquals(text, OwnWordFile.text(text.toByteArray(Charset.forName("Big5"))))
    }
}
