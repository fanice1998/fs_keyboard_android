package com.fskeyboard.ime.compose

import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.keyboard.ZhuyinTone
import com.fskeyboard.ime.selection.KeyReadings
import com.fskeyboard.ime.selection.KeySpan
import com.fskeyboard.ime.selection.SyllableAlt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Glided syllables among typed ones: what an edit leaves of them. */
class OpenReadingGlideTest {
    private val open = OpenReading()

    private fun reading(body: String) = SyllableReading(body, ZhuyinTone.NONE)

    /** Each syllable takes two places, and each can also be ㄚ. */
    private fun glide(at: Int, vararg bodies: String) = open.insertGlide(
        at, bodies.map(::reading),
        KeyReadings(
            IntArray(bodies.size) { it * 2 + 2 },
            bodies.mapIndexed { index, body -> KeySpan(index * 2, index * 2 + 2, listOf(SyllableAlt(reading(body), -1.0), SyllableAlt(reading("ㄚ"), -3.0))) },
        ),
    )

    private fun type(glyphs: String) = glyphs.forEach { open.append(it, emptyList()) }

    /** Ends, then each span with its syllables. */
    private val ways get() = open.glide()?.let { ways ->
        ways.ends.joinToString(",") + " " + ways.spans.joinToString(" ") { span -> "${span.from}-${span.until}:" + span.syllables.joinToString("/") { it.syllable.marked } }
    }

    @Test
    fun typedSyllablesTakeOnePlaceBesideAGlide() {
        type("ㄨㄛ")
        glide(1, "ㄇㄣ", "ㄧㄠ")
        type("ㄑㄩ")
        assertEquals("ㄨㄛㄇㄣㄧㄠㄑㄩ", open.text)
        assertEquals("1,3,5,6 1-3:ㄇㄣ/ㄚ 3-5:ㄧㄠ/ㄚ", ways)
    }

    @Test
    fun aGlideEndsItsSyllableButAToneStillGoesToIt() {
        glide(0, "ㄊㄧ")
        type("ㄢ")
        assertEquals(listOf("ㄊㄧ", "ㄢ"), open.typed().map { it.body })
        open.backspace()
        type("ˊ")
        assertEquals("ㄊㄧˊ", open.text)
        assertEquals("2 0-2:ㄊㄧˊ/ㄚˊ", ways)
        type("ㄢ")
        assertEquals("ㄊㄧˊㄢ", open.text)
    }

    @Test
    fun deleteTakesTheToneAndThenAWholeSyllable() {
        type("ㄨㄛ")
        glide(1, "ㄇㄣ", "ㄧㄠ")
        type("ˋ")
        open.backspace()
        assertEquals("ㄨㄛㄇㄣㄧㄠ", open.text)
        open.backspace()
        assertEquals("ㄨㄛㄇㄣ", open.text)
        assertEquals("1,3 1-3:ㄇㄣ/ㄚ", ways)
        open.backspace()
        assertFalse(open.hasGlide)
        assertNull(ways)
        // Typed syllables go key by key.
        open.backspace()
        assertEquals("ㄨ", open.text)
    }

    @Test
    fun anEditedSyllableIsNoLongerAGuess() {
        glide(0, "ㄊㄧㄢ", "ㄑㄧ", "ㄏㄠ")
        open.replace(listOf("ㄊㄧㄢ", "ㄑㄩ", "ㄏㄠ").map(::reading))
        assertEquals("2,3,5 0-2:ㄊㄧㄢ/ㄚ 3-5:ㄏㄠ/ㄚ", ways)
        open.replace(listOf("ㄊㄧㄢ", "ㄏㄠ").map(::reading))
        assertEquals("2,4 0-2:ㄊㄧㄢ/ㄚ 2-4:ㄏㄠ/ㄚ", ways)
    }

    @Test
    fun aPickTakesTheFrontAwayAndTheRestStaysAGuess() {
        glide(0, "ㄊㄧㄢ", "ㄑㄧ")
        glide(2, "ㄏㄠ")
        assertEquals("2,4,6 0-2:ㄊㄧㄢ/ㄚ 2-4:ㄑㄧ/ㄚ 4-6:ㄏㄠ/ㄚ", ways)
        assertEquals(listOf("ㄊㄧㄢ"), open.dropFront(1).map { it.body })
        assertEquals("2,4 0-2:ㄑㄧ/ㄚ 2-4:ㄏㄠ/ㄚ", ways)
        open.insertFront(listOf(reading("ㄊㄧㄢ")))
        assertEquals("1,3,5 1-3:ㄑㄧ/ㄚ 3-5:ㄏㄠ/ㄚ", ways)
        open.clear()
        assertTrue(open.isEmpty)
        assertFalse(open.hasGlide)
    }

    @Test
    fun aGlideGoesInTheMiddleToo() {
        glide(0, "ㄊㄧㄢ", "ㄏㄠ")
        glide(1, "ㄑㄧ")
        assertEquals("ㄊㄧㄢㄑㄧㄏㄠ", open.text)
        assertEquals("2,4,6 0-2:ㄊㄧㄢ/ㄚ 2-4:ㄑㄧ/ㄚ 4-6:ㄏㄠ/ㄚ", ways)
    }
}
