package com.fskeyboard.ime.glide

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.candidate.CandidateController
import com.fskeyboard.ime.candidate.ImeUiState
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.keyboard.ShiftMode
import com.fskeyboard.ime.projectFile
import com.fskeyboard.ime.selection.DecoderContract.Word
import com.fskeyboard.ime.selection.DecoderContract.Words
import com.fskeyboard.ime.selection.feixueOf
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Glides from the path of the finger to what stands in the field. */
class GlideControllerTest {
    private val words = Words(
        listOf(
            Word("今天", "ㄐㄧㄣ ㄊㄧㄢ"), Word("金", "ㄐㄧㄣ"), Word("天", "ㄊㄧㄢ"), Word("晚上", "ㄨㄢˇ ㄕㄤˋ"), Word("晚", "ㄨㄢˇ"),
            Word("上", "ㄕㄤˋ"), Word("我", "ㄨㄛˇ"), Word("窩", "ㄨㄛ"), Word("要", "ㄧㄠˋ"), Word("搖", "ㄧㄠˊ"), Word("好", "ㄏㄠˇ"),
        ),
        mapOf(
            "<s>" to 0.1, "今天" to 0.02, "金" to 0.001, "天" to 0.002, "晚上" to 0.01, "晚" to 0.001, "上" to 0.01, "我" to 0.03,
            "窩" to 0.0001, "要" to 0.02, "搖" to 0.0005, "好" to 0.02,
        ),
    )
    @get:Rule
    val files = TemporaryFolder()

    private var inputType = InputType.TYPE_CLASS_TEXT
    private val states = ArrayList<ImeUiState>()
    private val field = Field()
    private val controller = CandidateController(
        context = object : ContextWrapper(null) {
            override fun getFilesDir() = files.root
        },
        connection = { field.connection },
        editorInfo = { EditorInfo().also { it.inputType = inputType } },
        onUi = { states += it },
        post = { it.run() },
        decoder = feixueOf(words),
        openAsset = { projectFile("src/main/assets/$it").inputStream() },
        glideRunner = { it.run() },
        glideWidth = { it.length.toFloat() },
    )
    private val row get() = states.last().candidates.candidates.map { it.text }
    private val zhuyin = GlideFinger(ZHUYIN_KEYS)
    private val english = GlideFinger(ENGLISH_KEYS)

    private fun glide(vararg syllables: String, ended: Boolean = true) = controller.onGlide(GlideStroke(zhuyin.over(*syllables), ZHUYIN_KEYS), ended)
    private fun type(glyphs: String) = glyphs.forEach { controller.onKey(KeyAction.Bopomofo(it.toString(), ' ')) }
    private fun word(letters: String, shift: ShiftMode = ShiftMode.OFF) = controller.onGlide(GlideStroke(english.over(letters), ENGLISH_KEYS, shift = shift), true)
    private fun latin() = controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))

    @Test
    fun severalWordsInOneGlide() {
        glide("ㄐㄧㄣㄊㄧㄢㄨㄢㄕㄤ", ended = false)
        assertEquals("nothing is typed yet", "|", field.marked)
        assertEquals("今天晚上", row.first())
        glide("ㄐㄧㄣㄊㄧㄢㄨㄢㄕㄤ")
        assertEquals("ㄐㄧㄣㄊㄧㄢㄨㄢㄕㄤ|", field.marked)
        assertEquals("今天晚上", row.first())
        controller.onKey(KeyAction.Enter)
        assertEquals("今天晚上|", field.marked)
    }

    @Test
    fun glidesAndKeysMakeOneSentence() {
        type("ㄨㄛˇ")
        glide("ㄧㄠ")
        glide("ㄊㄧㄢ")
        type("ㄏㄠ")
        assertEquals("ㄨㄛˇㄧㄠㄊㄧㄢㄏㄠ|", field.marked)
        assertEquals("我要天好", row.first())
    }

    @Test
    fun aToneAfterAGlideIsForItsLastSyllable() {
        glide("ㄧㄠ")
        assertEquals("要", row.first())
        type("ˊ")
        assertEquals("ㄧㄠˊ|", field.marked)
        assertEquals("搖", row.first())
        // The tone goes first, then the syllable.
        controller.onKey(KeyAction.Backspace)
        assertEquals("ㄧㄠ|", field.marked)
        controller.onKey(KeyAction.Backspace)
        assertEquals("|", field.marked)
        assertFalse(states.last().hasUnconfirmedText)
    }

    @Test
    fun deleteTakesTheLastCharacterOfAGlide() {
        glide("ㄐㄧㄣㄊㄧㄢㄨㄢㄕㄤ")
        controller.onKey(KeyAction.Backspace)
        controller.onKey(KeyAction.Backspace)
        assertEquals("ㄐㄧㄣㄊㄧㄢ|", field.marked)
        assertEquals("今天", row.first())
    }

    @Test
    fun aGlideGoesInAtTheCaret() {
        glide("ㄐㄧㄣ")
        glide("ㄕㄤ")
        assertTrue(controller.beginCursor())
        controller.moveCursor(-2f, 0f)
        controller.endCursor()
        assertEquals("ㄐㄧㄣ|ㄕㄤ", field.marked)
        glide("ㄊㄧㄢ")
        assertEquals("ㄐㄧㄣㄊㄧㄢ|ㄕㄤ", field.marked)
    }

    @Test
    fun aGlideOfNoWordsTypesNothing() {
        type("ㄨㄛˇ")
        val before = row
        controller.onGlide(GlideStroke(GlidePath.of(listOf(Spot(30f, 30f), Spot(35f, 30f))), ZHUYIN_KEYS), true)
        assertEquals("ㄨㄛˇ|", field.marked)
        assertEquals(before, row)
        glide("ㄧㄠ", ended = false)
        controller.onGlideDropped()
        assertEquals("ㄨㄛˇ|", field.marked)
        assertEquals(before, row)
    }

    @Test
    fun englishWordsGetTheirSpaces() {
        latin()
        word("see")
        assertEquals("see|", field.marked)
        word("you")
        assertEquals("see you|", field.marked)
        // Letters start a word of their own, and a mark follows the last one at once.
        controller.onKey(KeyAction.Character('i'))
        assertEquals("see you i|", field.marked)
        word("the")
        controller.onKey(KeyAction.Character('.'))
        assertEquals("see you i the.|", field.marked)
        word("hand", ShiftMode.ONCE)
        assertEquals("see you i the. Hand|", field.marked)
        // The space bar still writes only one.
        controller.onKey(KeyAction.Space)
        assertEquals("see you i the. Hand |", field.marked)
        word("the")
        assertEquals("see you i the. Hand the|", field.marked)
    }

    @Test
    fun anotherWordOfTheRowTakesThePlaceOfTheGlidedOne() {
        latin()
        word("pot")
        val first = row.first()
        val other = row[1]
        assertEquals("$first|", field.marked)
        controller.onCandidate(states.last().candidates.candidates[1])
        assertEquals("$other |", field.marked)
        word("the")
        assertEquals("$other the|", field.marked)
        controller.onKey(KeyAction.Backspace)
        assertEquals("$other |", field.marked)
    }

    @Test
    fun onlySwitchedOnAndNeverInAPassword() {
        assertTrue(controller.canGlideType(zhuyinOn = true, englishOn = false))
        assertFalse(controller.canGlideType(zhuyinOn = false, englishOn = true))
        latin()
        assertTrue(controller.canGlideType(zhuyinOn = false, englishOn = true))
        assertFalse(controller.canGlideType(zhuyinOn = true, englishOn = false))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertFalse(controller.canGlideType(zhuyinOn = true, englishOn = true))
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        assertFalse(controller.canGlideType(zhuyinOn = true, englishOn = true))
        inputType = InputType.TYPE_CLASS_TEXT
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        assertFalse(controller.canGlideType(zhuyinOn = true, englishOn = true))
    }

    private class Field {
        private val text = StringBuilder()
        private var caret = 0
        private var span: IntRange? = null

        val marked get() = StringBuilder(text).insert(caret, '|').toString()

        private fun put(value: String): Int {
            val start = span?.first ?: caret
            text.replace(start, span?.let { it.last + 1 } ?: caret, value)
            caret = start + value.length
            return start
        }

        val connection = Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, method, args ->
            when (method.name) {
                "setComposingText" -> true.also {
                    val value = args[0].toString()
                    val start = put(value)
                    span = if (value.isEmpty()) null else start until start + value.length
                }
                "commitText" -> true.also {
                    put(args[0].toString())
                    span = null
                }
                "finishComposingText" -> true.also { span = null }
                "setSelection" -> true.also { caret = args[0] as Int }
                "deleteSurroundingText" -> true.also {
                    val from = maxOf(0, caret - args[0] as Int)
                    text.delete(from, caret)
                    caret = from
                }
                "getTextBeforeCursor" -> text.substring(0, caret).takeLast(args[0] as Int)
                "getTextAfterCursor" -> text.substring(caret).take(args[0] as Int)
                "getExtractedText" -> android.view.inputmethod.ExtractedText().also {
                    it.text = text.toString()
                    it.selectionStart = caret
                    it.selectionEnd = caret
                }
                "getSelectedText", "getHandler" -> null
                "getCursorCapsMode" -> 0
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> true
            }
        } as InputConnection
    }
}
