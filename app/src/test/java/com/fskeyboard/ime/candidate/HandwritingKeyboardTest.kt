package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.rerank.CandidatePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/** Handwriting as a keyboard of its own: how it is reached, left and remembered. */
class HandwritingKeyboardTest {
    private val states = mutableListOf<ImeUiState>()
    private val committed = mutableListOf<String>()
    private var type = InputType.TYPE_CLASS_TEXT
    private var letters = KeyboardMode.ZHUYIN
    private var chosen = false
    private var keyboardOn = true
    private var penOn = true
    private var clip: ClipOffer? = null

    private val controller = controller(
        states = states,
        committed = committed,
        editorInfo = { EditorInfo().apply { inputType = type } },
        letterMode = { letters },
        onLetterMode = { letters = it },
        clipboard = { clip },
    ).also {
        it.handwritingChosen = { chosen }
        it.onHandwritingChosen = { now -> chosen = now }
        it.handwritingKeyboardOn = { keyboardOn }
        it.penWritingOn = { penOn }
    }

    private val mode: KeyboardMode get() = states.last().mode
    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun open(inputType: Int = InputType.TYPE_CLASS_TEXT) {
        type = inputType
        controller.onStartInput(restarting = false)
    }

    private fun globe() = controller.onKey(KeyAction.NextKeyboard)

    @Test
    fun theGlobeKeyGoesThroughTheThreeAndTheNextFieldKeepsIt() {
        open()
        globe()
        assertEquals(KeyboardMode.LATIN, mode)
        globe()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        assertTrue(chosen)
        open()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        globe()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        assertFalse(chosen)
        open()
        assertEquals(KeyboardMode.ZHUYIN, mode)
    }

    @Test
    fun turnedOffItIsNotReachedByTheGlobeOrTheToolbar() {
        keyboardOn = false
        open()
        globe()
        globe()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        controller.openHandwriting()
        controller.chooseKeyboard(KeyboardMode.HANDWRITING)
        assertEquals(KeyboardMode.ZHUYIN, mode)
        chosen = true
        open()
        assertEquals(KeyboardMode.ZHUYIN, mode)
    }

    @Test
    fun thePenOpensItWhileTheKeyboardIsOffAndTheGlobeLeadsBack() {
        keyboardOn = false
        letters = KeyboardMode.LATIN
        open()
        controller.openHandwritingByPen()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        assertFalse(chosen)
        globe()
        assertEquals(KeyboardMode.LATIN, mode)
    }

    @Test
    fun withThePenSwitchOffThePenDoesNotOpenIt() {
        penOn = false
        open()
        controller.openHandwritingByPen()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        controller.chooseKeyboard(KeyboardMode.HANDWRITING)
        assertEquals(KeyboardMode.HANDWRITING, mode)
    }

    @Test
    fun thePenAndTheToolbarOpenItForOneFieldOnly() {
        open()
        controller.openHandwritingByPen()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        open()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        controller.openHandwriting()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        assertFalse(chosen)
    }

    @Test
    fun aPasswordFieldNeverOpensItButDoesNotForgetTheChoice() {
        chosen = true
        open(password)
        assertEquals(KeyboardMode.ZHUYIN, mode)
        globe()
        assertEquals(KeyboardMode.LATIN, mode)
        globe()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        controller.openHandwritingByPen()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        assertTrue(chosen)
        open()
        assertEquals(KeyboardMode.HANDWRITING, mode)
    }

    @Test
    fun numberAndEmailFieldsKeepTheirOwnKeyboard() {
        chosen = true
        open(InputType.TYPE_CLASS_NUMBER)
        assertEquals(KeyboardMode.NUMBER, mode)
        open(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        assertEquals(KeyboardMode.LATIN, mode)
        open()
        assertEquals(KeyboardMode.HANDWRITING, mode)
        assertTrue(chosen)
    }

    @Test
    fun theSymbolAndEmojiPagesReturnToHandwriting() {
        chosen = true
        open()
        for (page in listOf(KeyboardMode.SYMBOLS, KeyboardMode.EMOJI)) {
            controller.onKey(KeyAction.SetMode(page))
            assertEquals(page, mode)
            assertEquals(KeyboardMode.HANDWRITING, states.last().home)
            controller.onKey(KeyAction.SetMode(states.last().home))
            assertEquals(KeyboardMode.HANDWRITING, mode)
        }
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS_MORE))
        assertEquals(KeyboardMode.HANDWRITING, states.last().home)
        assertTrue(chosen)
        globe()
        assertEquals(KeyboardMode.ZHUYIN, mode)
        assertFalse(chosen)
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        assertEquals(KeyboardMode.ZHUYIN, states.last().home)
    }

    @Test
    fun writtenCandidatesCountAsUnconfirmedAndTheFirstCanBeTaken() {
        chosen = true
        open()
        assertFalse(controller.takeFirstInk())
        controller.showHandwritingCandidates(listOf("永", "水"))
        assertTrue(states.last().hasUnconfirmedText)
        assertTrue(controller.takeFirstInk())
        assertEquals(listOf("永"), committed)
        assertFalse(states.last().hasUnconfirmedText)
        controller.onKey(KeyAction.Character('。'))
        controller.onKey(KeyAction.Space)
        assertEquals(listOf("永", "。", " "), committed)
    }

    @Test
    fun theClipboardChipPastesTheWholeClipThere() {
        clip = ClipOffer(label = "很長的…", text = "很長的文字")
        chosen = true
        open()
        val chip = states.last().candidates.candidates.single()
        assertEquals(CandidateSource.CLIPBOARD, chip.source)
        controller.onCandidate(chip)
        assertEquals(listOf("很長的文字"), committed)
        controller.showHandwritingCandidates(listOf("永"))
        controller.takeFirstInk()
        assertTrue(states.last().candidates.candidates.isEmpty())
    }
}

private fun controller(
    states: MutableList<ImeUiState>,
    committed: MutableList<String> = mutableListOf(),
    editorInfo: () -> EditorInfo? = { EditorInfo() },
    letterMode: () -> KeyboardMode = { KeyboardMode.ZHUYIN },
    onLetterMode: (KeyboardMode) -> Unit = {},
    clipboard: () -> ClipOffer? = { null },
): CandidateController {
    val handler = InvocationHandler { _: Any?, method: Method, args: Array<out Any>? ->
        when (method.name) {
            "commitText" -> {
                committed.add(args?.get(0)?.toString().orEmpty())
                true
            }
            "finishComposingText", "setComposingText", "deleteSurroundingText" -> true
            "getSelectedText", "getTextBeforeCursor" -> null
            "toString" -> "field"
            "hashCode" -> 1
            "equals" -> false
            else -> null
        }
    }
    val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader,
        arrayOf(InputConnection::class.java),
        handler,
    ) as InputConnection
    return CandidateController(
        context = object : ContextWrapper(null) {},
        pipeline = CandidatePipeline(),
        connection = { connection },
        editorInfo = editorInfo,
        onUi = { states.add(it) },
        post = { it.run() },
        letterMode = letterMode,
        clipboard = clipboard,
    ).also { it.onLetterMode = onLetterMode }
}
