package com.fskeyboard.ime.feixue

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.DecodeQuery
import com.fskeyboard.ime.selection.Decoded
import com.fskeyboard.ime.selection.DecodedWord
import com.fskeyboard.ime.selection.Decoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedDecoderTest {
    private class Opened(val finish: () -> Unit) : Decoder {
        override var ready = false
        var cancels = 0
        var closed = false

        fun open() {
            ready = true
            finish()
        }

        override fun decode(query: DecodeQuery, better: (Decoded) -> Unit) = Decoded(listOf(DecodedWord("好", "ㄏㄠˇ")))
        override fun words(reading: List<SyllableReading>, context: String) = listOf("好")
        override fun nextGlyphs(reading: List<SyllableReading>, context: String): Map<Char, Float>? = null
        override fun readingsOf(word: String) = listOf("ㄏㄠˇ")
        override fun isSyllable(syllable: SyllableReading) = true
        override fun cancel() {
            cancels += 1
        }

        override fun close() {
            closed = true
        }
    }

    private val opened = ArrayList<Opened>()
    private val shared = SharedDecoder { ready -> Opened(ready).also { opened += it } }

    private fun Decoder.answers() = decode(DecodeQuery(emptyList(), "")) {}.sentences.isNotEmpty()

    @Test
    fun theNextServiceGetsTheDecoderThatIsOpen() {
        val first = shared.attach {}
        opened.single().open()
        first.close()
        assertFalse(opened.single().closed)
        assertFalse("a closed one gets nothing any more", first.answers())

        val second = shared.attach {}
        assertEquals(1, opened.size)
        assertTrue(second.ready)
        assertTrue(second.answers())
    }

    @Test
    fun closingDropsAnAnswerStillOnItsWay() {
        shared.attach {}.close()
        assertEquals(1, opened.single().cancels)
    }

    @Test
    fun everyServiceHearsWhenWordsCanBeAskedFor() {
        var heard = 0
        val gone = shared.attach { heard += 10 }
        shared.attach { heard += 1 }
        gone.close()
        assertEquals(0, heard)
        opened.single().open()
        assertEquals(1, heard)
    }

    @Test
    fun aReleasedOneOpensAgainForTheSameService() {
        var heard = 0
        val user = shared.attach { heard += 1 }
        opened[0].open()
        shared.release()
        assertTrue(opened[0].closed)
        assertFalse(user.ready)
        assertFalse(user.answers())

        shared.load()
        shared.load()
        assertEquals(2, opened.size)
        opened[1].open()
        assertEquals(2, heard)
        assertTrue(user.answers())
    }

    @Test
    fun aReleaseWhileOpeningIsNotReportedAsReady() {
        var heard = 0
        shared.attach { heard += 1 }
        shared.release()
        opened.single().open()
        assertEquals(0, heard)
    }
}
