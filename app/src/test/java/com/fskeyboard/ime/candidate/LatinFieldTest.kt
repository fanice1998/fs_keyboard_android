package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** Which fields open in English for someone who types in zhuyin, and what that leaves behind. */
class LatinFieldTest {
    private val text = InputType.TYPE_CLASS_TEXT
    private var info = EditorInfo()
    private val states = mutableListOf<ImeUiState>()
    private var saved = KeyboardMode.ZHUYIN
    private var handwriting = false
    private val mode get() = states.last().mode

    private val controller = CandidateController(
        context = object : ContextWrapper(null) {},
        connection = {
            Proxy.newProxyInstance(InputConnection::class.java.classLoader, arrayOf(InputConnection::class.java)) { _, method, _ ->
                if (method.returnType == Boolean::class.javaPrimitiveType) true else null
            } as InputConnection
        },
        editorInfo = { info },
        onUi = { states.add(it) },
        post = { it.run() },
        letterMode = { saved },
        clipboard = { null },
    ).also {
        it.onLetterMode = { next -> saved = next }
        it.handwritingChosen = { handwriting }
        it.onHandwritingChosen = { next -> handwriting = next }
    }

    private fun field(hint: String? = null, type: Int = text, ime: Int = 0, id: Int = 7, app: String = "app") = EditorInfo().apply {
        hintText = hint
        inputType = type
        imeOptions = ime
        fieldId = id
        packageName = app
    }

    private fun open(field: EditorInfo, restarting: Boolean = false) {
        info = field
        controller.onStartInput(restarting)
    }

    @Test
    fun theseOpenInEnglishAndTheNextFieldDoesNot() {
        val fields = listOf(
            field(type = text or InputType.TYPE_TEXT_VARIATION_PASSWORD),
            field(type = text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD),
            field(type = text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD),
            field(ime = EditorInfo.IME_FLAG_FORCE_ASCII),
            field("密碼"), field("Email"), field("手機號碼"), field("身分證字號"), field("簡訊驗證碼"), field("圖形驗證碼"), field("帳號"),
        )
        for (one in fields) {
            open(one)
            assertEquals("${one.hintText}", KeyboardMode.LATIN, mode)
            assertEquals(KeyboardMode.LATIN, states.last().base)
            open(field("姓名"))
            assertEquals(KeyboardMode.ZHUYIN, mode)
        }
        assertEquals(KeyboardMode.ZHUYIN, saved)
    }

    @Test
    fun theseKeepTheKeyboard() {
        val fields = listOf(
            field(), field("姓名"), field("地址"), field("搜尋信箱", ime = EditorInfo.IME_ACTION_SEARCH),
            field("電話", type = text or InputType.TYPE_TEXT_FLAG_MULTI_LINE),
            field("搜尋或輸入網址", type = text or InputType.TYPE_TEXT_VARIATION_URI),
        )
        for (one in fields) {
            open(one)
            assertEquals("${one.hintText}", KeyboardMode.ZHUYIN, mode)
        }
    }

    @Test
    fun aNumberFieldKeepsItsPadWhateverItIsCalled() {
        for (hint in listOf("手機號碼", "驗證碼", "密碼", "Email")) {
            open(field(hint, type = InputType.TYPE_CLASS_NUMBER))
            assertEquals(hint, KeyboardMode.NUMBER, mode)
        }
    }

    @Test
    fun aFieldTheUserSwitchedStaysSwitched() {
        open(field("帳號"))
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        assertEquals(KeyboardMode.ZHUYIN, mode)
        // Some apps restart the field after every character.
        open(field("帳號"), restarting = true)
        assertEquals(KeyboardMode.ZHUYIN, mode)
        open(field("姓名"))
        open(field("帳號"))
        assertEquals(KeyboardMode.ZHUYIN, mode)
        // Another field, and the same words in another app, are not that field.
        open(field("手機號碼"))
        assertEquals(KeyboardMode.LATIN, mode)
        open(field("帳號", app = "other"))
        assertEquals(KeyboardMode.LATIN, mode)
        // Back to English in that field.
        open(field("帳號"))
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        open(field("帳號"))
        assertEquals(KeyboardMode.LATIN, mode)
        assertEquals(KeyboardMode.ZHUYIN, saved)
    }

    /** Every field of a web page looks the same from here. */
    @Test
    fun aFieldWithoutWordsIsOnlyKnownUntilItCloses() {
        val web = text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
        open(field(type = web))
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        open(field(type = web), restarting = true)
        assertEquals(KeyboardMode.ZHUYIN, mode)
        open(field(type = web))
        assertEquals(KeyboardMode.LATIN, mode)
    }

    @Test
    fun switchingThereDoesNotChangeTheKeyboardOfOtherFields() {
        open(field("Email"))
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        assertEquals(KeyboardMode.ZHUYIN, saved)
        saved = KeyboardMode.LATIN
        open(field("帳號"))
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        assertEquals(KeyboardMode.LATIN, saved)
        // An ordinary field still does.
        open(field("姓名"))
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        assertEquals(KeyboardMode.ZHUYIN, saved)
    }

    @Test
    fun handwritingIsLeftAndComesBack() {
        handwriting = true
        open(field("手機號碼"))
        assertEquals(KeyboardMode.LATIN, mode)
        controller.chooseKeyboard(KeyboardMode.HANDWRITING)
        assertEquals(KeyboardMode.HANDWRITING, mode)
        open(field("手機號碼"))
        assertEquals(KeyboardMode.HANDWRITING, mode)
        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        assertTrue(handwriting)
        handwriting = false
        open(field("帳號"))
        controller.chooseKeyboard(KeyboardMode.HANDWRITING)
        assertFalse(handwriting)
        // The pen opens it for one time only.
        open(field("Email"))
        controller.openHandwritingByPen()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        open(field("Email"))
        assertEquals(KeyboardMode.LATIN, mode)
    }
}
