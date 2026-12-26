package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.compose.EnglishCompositionSession
import com.fskeyboard.ime.keyboard.ComputerKey
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

class EnglishCompositionControllerTest {
    @Test
    fun latinAndSymbolPagesKeepTheOpenWord() {
        val field = Field()
        val controller = controller(field)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        type(controller, "hello")

        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        assertEquals("hello", field.composing)
        assertTrue(field.committed.isEmpty())

        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        assertEquals("hello", field.composing)
        assertTrue(field.committed.isEmpty())

        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS_MORE))
        assertEquals("hello", field.composing)
        assertTrue(field.committed.isEmpty())

        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        assertEquals("hello", field.composing)
        assertTrue(field.committed.isEmpty())
    }

    @Test
    fun aTradesEnglishFollowsWhatIsInUse() {
        var words = listOf(EnglishWord("GitHub", 1e-5))
        val states = mutableListOf<ImeUiState>()
        val controller = controller(Field(), states, tradeEnglish = { words })
        fun shown() = states.last().candidates.candidates.map { it.text }
        controller.loadTradeEnglish()
        waitForEnglish()
        openLatinWord(controller, "git")
        assertEquals(listOf("GitHub", "git"), shown())
        words = emptyList()
        controller.onDecoderReady()
        waitForEnglish()
        type(controller, "h")
        assertEquals(listOf("gith"), shown())
    }

    /** The words are read on a thread of the controller. */
    private fun waitForEnglish() = Thread.sleep(300)

    @Test
    fun switchingSymbolPagesCommitsTheWord() {
        val field = Field()
        val controller = controller(field)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        type(controller, "hello")
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))
        assertEquals("hello", field.composing)

        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS_MORE))

        assertEquals(listOf("hello"), field.committed)
        assertEquals("", field.composing)
    }

    @Test
    fun aSymbolPagePeriodFinishesTheWordOnce() {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "hello")
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))

        controller.onKey(KeyAction.Character('.'))

        assertEquals(listOf("hello."), field.committed)
        assertEquals("", field.composing)
    }

    @Test
    fun aSymbolPageHyphenStaysInsideTheWord() {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "hello")
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))

        controller.onKey(KeyAction.Character('-'))

        assertTrue(field.committed.isEmpty())
        assertEquals("hello-", field.composing)
    }

    @Test
    fun aLatinBaseSymbolPageCanStartAWord() {
        val field = Field()
        val controller = controller(field)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))

        controller.onKey(KeyAction.Character('a'))

        assertTrue(field.committed.isEmpty())
        assertEquals("a", field.composing)
    }

    @Test
    fun typingAtAfterAWordShowsEmailDomains() {
        val field = Field()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(field, states)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        type(controller, "user")

        controller.onKey(KeyAction.Character('@'))

        assertEquals(listOf("user@"), field.committed)
        assertEquals("", field.composing)
        assertEquals("gmail.com", states.last().candidates.candidates.first().text)
    }

    @Test
    fun aComputerKeySymbolFinishesTheWordOnce() {
        val hyphen = finishedByComputerKey(ComputerKey.MINUS)
        assertEquals(listOf("hello-"), hyphen.committed)
        assertEquals("", hyphen.composing)

        val bang = finishedByComputerKey(ComputerKey.BANG)
        assertEquals(listOf("hello!"), bang.committed)
        assertEquals("", bang.composing)
    }

    @Test
    fun backspaceAtTheStartOfAWordDeletesTheCharacterBeforeIt() {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "ab")
        parkCaret(controller, 0)
        field.cursor = 3

        controller.onKey(KeyAction.Backspace)

        assertTrue(controller.backspaceProgress())
        assertEquals("xyab", field.text.toString())
        assertEquals("", field.composing)
    }

    @Test
    fun revertingASpaceRestoresTheWord() {
        val field = Field()
        val states = mutableListOf<ImeUiState>()
        val controller = controller(field, states)
        openLatinWord(controller, "hello")

        controller.onKey(KeyAction.Space)
        assertEquals(listOf("hello "), field.committed)
        assertEquals("", field.composing)

        controller.revertLastSpaceTap()

        assertEquals(1, field.deleteCalls)
        assertEquals("hello ".length, field.deletedBefore)
        assertEquals("hello", field.composing)
        assertTrue(states.last().hasUnconfirmedText)
    }

    @Test
    fun anEnglishCaretAtZeroDoesNotStopBackspace() {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "ab")
        parkCaret(controller, 0)
        field.cursor = 3
        controller.onKey(KeyAction.Backspace)
        assertTrue(controller.backspaceProgress())

        controller.onKey(KeyAction.SetMode(KeyboardMode.ZHUYIN))
        // The word ended as plain text and the character before it is gone.
        assertEquals("xyab", field.text.toString())
        assertEquals("", field.composing)
        controller.onKey(KeyAction.Bopomofo("ㄅ", '1'))
        val deletesBeforeZhuyin = field.deleteCalls

        controller.onKey(KeyAction.Backspace)

        assertTrue(controller.backspaceProgress())
        assertEquals(deletesBeforeZhuyin, field.deleteCalls)
    }

    @Test
    fun backspaceAtTheFieldEndOfAWordDeletesTheLastComposedLetter() {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "ab")
        val start = field.text.length
        val end = start + 2
        controller.onUpdateSelection(end, end, end, end, start, end)
        parkCaret(controller, 0)

        controller.onKey(KeyAction.Backspace)

        assertEquals("a", field.composing)
        assertTrue(controller.backspaceProgress())
        assertEquals(0, field.deleteCalls)
        assertEquals("xyz", field.text.toString())
    }

    @Test
    fun backspaceAtTheFieldStartOfAWordDeletesTheCharacterBeforeIt() {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "ab")
        val start = field.text.length
        controller.onUpdateSelection(start, start, start, start, start, start + 2)
        parkCaret(controller, 0)
        field.cursor = 3

        controller.onKey(KeyAction.Backspace)

        assertEquals("", field.composing)
        assertTrue(controller.backspaceProgress())
        assertEquals("xyab", field.text.toString())
    }

    @Test
    fun latinMidWordBackspaceFollowsTheFieldCaret() {
        midWordBackspaceFollowsTheFieldCaret(KeyboardMode.LATIN, parkedCaret = 0)
        midWordBackspaceFollowsTheFieldCaret(KeyboardMode.LATIN, parkedCaret = 4)
    }

    @Test
    fun symbolsMidWordBackspaceFollowsTheFieldCaret() {
        midWordBackspaceFollowsTheFieldCaret(KeyboardMode.SYMBOLS, parkedCaret = 0)
        midWordBackspaceFollowsTheFieldCaret(KeyboardMode.SYMBOLS, parkedCaret = 4)
    }

    @Test
    fun symbolsMoreMidWordBackspaceFollowsTheFieldCaret() {
        midWordBackspaceFollowsTheFieldCaret(KeyboardMode.SYMBOLS_MORE, parkedCaret = 0)
        midWordBackspaceFollowsTheFieldCaret(KeyboardMode.SYMBOLS_MORE, parkedCaret = 4)
    }

    @Test
    fun backspaceInAnEmptyFieldDoesNotCallDeleteSurroundingText() {
        val field = Field()
        val controller = controller(field)
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))

        controller.onKey(KeyAction.Backspace)

        assertFalse(controller.backspaceProgress())
        assertEquals(0, field.deleteCalls)
    }

    @Test
    fun backspacingTheOnlyComposedLetterClearsTheUnderline() {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "a")

        controller.onKey(KeyAction.Backspace)

        assertEquals("", field.composing)
        assertTrue(controller.backspaceProgress())
        assertEquals(0, field.deleteCalls)
        assertEquals("xyz", field.text.toString())
    }

    @Test
    fun latinBackspaceWithASelectionClearsOnlyTheSelection() {
        selectionBackspaceClearsOnlyTheSelection(KeyboardMode.LATIN)
    }

    @Test
    fun symbolsBackspaceWithASelectionClearsOnlyTheSelection() {
        selectionBackspaceClearsOnlyTheSelection(KeyboardMode.SYMBOLS)
    }

    @Test
    fun symbolsMoreBackspaceWithASelectionClearsOnlyTheSelection() {
        selectionBackspaceClearsOnlyTheSelection(KeyboardMode.SYMBOLS_MORE)
    }

    @Test
    fun backspaceAtTheComposingEndDeletesExactlyOneLetter() {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "abc")
        val start = field.text.length
        val end = start + 3
        controller.onUpdateSelection(end, end, end, end, start, end)

        controller.onKey(KeyAction.Backspace)

        assertEquals("ab", field.composing)
        assertTrue(controller.backspaceProgress())
        assertEquals(0, field.deleteCalls)
        assertEquals("xyz", field.text.toString())
    }

    @Test
    fun onUpdateSelectionInsideTheComposingSpanUpdatesTheEnglishCaret() {
        val inner = Field().apply { text.append("xyz") }
        val field = CountingField(inner)
        val states = mutableListOf<ImeUiState>()
        val controller = controllerOn(field, states)
        openLatinWord(controller, "ab")
        val start = inner.text.length
        val end = start + 2
        val candidatesBefore = states.last().candidates

        parkCaret(controller, 0)
        field.textBeforeCalls = 0
        controller.onUpdateSelection(start, start, end, end, start, end)
        assertEquals(candidatesBefore, states.last().candidates)
        assertEquals(0, field.textBeforeCalls)
        assertEquals(2, readCaret(controller))

        parkCaret(controller, 0)
        field.textBeforeCalls = 0
        controller.onUpdateSelection(start, start, start + 1, start + 1, start, end)
        assertEquals(candidatesBefore, states.last().candidates)
        assertEquals(0, field.textBeforeCalls)
        assertEquals(1, readCaret(controller))
    }

    @Test
    fun visualCaretReportsTheComposingCaretInsteadOfTheStringEnd() {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "abcd")
        parkCaret(controller, 2)
        assertEquals(2, visualCaretOf(controller, "abcd"))

        val atStart = controller(Field())
        openLatinWord(atStart, "abcd")
        parkCaret(atStart, 0)
        assertEquals(0, visualCaretOf(atStart, "abcd"))
    }

    @Test
    fun pickingASuggestionReplacesTheTypedLetters() {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "fs")

        controller.onCandidate(suggestion("fs-launcher"))

        assertEquals("fs-launcher ", field.text.toString())
        assertEquals("", field.composing)
        assertEquals(null, englishWord(controller))
    }

    /** The app ended the composing region and the keyboard was not told yet. */
    @Test
    fun pickingASuggestionAfterTheAppEndedTheCompositionDoesNotRepeatTheLetters() {
        val field = Field().apply { text.append("run ") }
        val controller = controller(field)
        openLatinWord(controller, "fs")
        field.endComposition()

        controller.onCandidate(suggestion("fs-launcher"))

        assertEquals("run fs-launcher ", field.text.toString())
        assertEquals("", field.composing)
    }

    @Test
    fun pickingASuggestionOnASymbolPageReplacesTheTypedLetters() {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "fs")
        controller.onKey(KeyAction.SetMode(KeyboardMode.SYMBOLS))

        controller.onCandidate(suggestion("fs-launcher"))

        assertEquals("fs-launcher ", field.text.toString())
        assertEquals("", field.composing)
        assertEquals(null, englishWord(controller))
    }

    private fun suggestion(text: String) = Candidate(
        text = text,
        source = CandidateSource.SUGGESTION,
        span = 0,
    )

    private fun finishedByComputerKey(key: ComputerKey): Field {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "hello")
        controller.onKey(KeyAction.Computer(key))
        return field
    }

    private fun openLatinWord(controller: CandidateController, word: String) {
        controller.onKey(KeyAction.SetMode(KeyboardMode.LATIN))
        type(controller, word)
    }

    private fun type(controller: CandidateController, word: String) {
        for (ch in word) controller.onKey(KeyAction.Character(ch))
    }

    /**
     * A space glide is the only public way to park the caret, and unit-test Paint throws.
     * The caret itself is what backspace reads.
     */
    private fun parkCaret(controller: CandidateController, caret: Int) {
        val session = CandidateController::class.java.getDeclaredField("english").apply {
            isAccessible = true
        }.get(controller)
        val field = session.javaClass.getDeclaredField("caret").apply { isAccessible = true }
        field.setInt(session, caret)
    }

    /** Field caret in the middle of "abcd": delete must follow the field caret, not the parked one. */
    private fun midWordBackspaceFollowsTheFieldCaret(mode: KeyboardMode, parkedCaret: Int) {
        val field = Field().apply { text.append("xyz") }
        val controller = controller(field)
        openLatinWord(controller, "abcd")
        if (mode != KeyboardMode.LATIN) controller.onKey(KeyAction.SetMode(mode))
        val start = field.text.length
        val end = start + 4
        val middle = start + 2
        controller.onUpdateSelection(middle, middle, middle, middle, start, end)
        parkCaret(controller, parkedCaret)

        controller.onKey(KeyAction.Backspace)

        assertEquals("acd", field.composing)
        assertTrue(controller.backspaceProgress())
        assertEquals(0, field.deleteCalls)
        assertEquals("xyz", field.text.toString())
    }

    /** A non-collapsed selection from onUpdateSelection: clearSelection wins, nothing else is deleted. */
    private fun selectionBackspaceClearsOnlyTheSelection(mode: KeyboardMode) {
        val field = Field()
        val controller = controller(field)
        openLatinWord(controller, "ab")
        if (mode != KeyboardMode.LATIN) controller.onKey(KeyAction.SetMode(mode))
        val start = field.text.length
        controller.onUpdateSelection(start, start, start, start + 2, start, start + 2)

        controller.onKey(KeyAction.Backspace)

        assertEquals(listOf(""), field.committed)
        assertEquals(0, field.deleteCalls)
        assertTrue(controller.backspaceProgress())
        // The word went with the selection. The next letter must not bring it back.
        assertEquals(null, englishWord(controller))
        assertEquals("", field.text.toString())
    }

    private fun readCaret(controller: CandidateController): Int {
        val session = CandidateController::class.java.getDeclaredField("english").apply {
            isAccessible = true
        }.get(controller)
        val caret = session.javaClass.getDeclaredField("caret").apply { isAccessible = true }
        return caret.getInt(session)
    }

    private fun englishWord(controller: CandidateController): String? {
        val session = CandidateController::class.java.getDeclaredField("english").apply {
            isAccessible = true
        }.get(controller) as EnglishCompositionSession
        return session.caretTarget()?.text
    }

    private fun visualCaretOf(controller: CandidateController, inline: String): Int {
        val method = CandidateController::class.java.getDeclaredMethod("visualCaret", String::class.java)
        method.isAccessible = true
        return method.invoke(controller, inline) as Int
    }

    /** Counts getTextBeforeCursor calls without changing Field's behavior. */
    private class CountingField(private val delegate: Field) : InvocationHandler {
        var textBeforeCalls = 0

        override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
            if (method.name == "getTextBeforeCursor") textBeforeCalls += 1
            return delegate.invoke(proxy, method, args)
        }
    }

    private fun controllerOn(
        handler: InvocationHandler,
        states: MutableList<ImeUiState>,
    ): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
            handler,
        ) as InputConnection
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        return CandidateController(
            context = object : ContextWrapper(null) {},
            connection = { connection },
            editorInfo = { info },
            onUi = { states.add(it) },
            post = { it.run() },
        )
    }

    private class Field : InvocationHandler {
        val committed = ArrayList<String>()
        val text = StringBuilder()
        var composing = ""
        var deleteCalls = 0
        var deletedBefore = 0

        /** When set, the caret sits here in [text] and deletes follow it. Otherwise it is at the end. */
        var cursor: Int? = null

        /** The composing letters stay in the field as plain text, as finishComposingText leaves them. */
        fun endComposition() {
            text.append(composing)
            composing = ""
        }

        override fun invoke(proxy: Any?, method: Method, args: Array<out Any>?): Any? {
            return when (method.name) {
                "commitText" -> {
                    committed += args?.get(0)?.toString().orEmpty()
                    text.append(args?.get(0)?.toString().orEmpty())
                    composing = ""
                    true
                }
                "setComposingText" -> {
                    composing = args?.get(0)?.toString().orEmpty()
                    true
                }
                "getTextBeforeCursor" -> {
                    val limit = (args?.get(0) as? Number)?.toInt() ?: Int.MAX_VALUE
                    val all = text.toString() + composing
                    if (limit >= all.length) all else all.substring(all.length - limit)
                }
                "deleteSurroundingText" -> {
                    deleteCalls += 1
                    val n = (args?.get(0) as? Number)?.toInt() ?: 0
                    deletedBefore = n
                    val at = cursor ?: text.length
                    val drop = n.coerceAtMost(at)
                    if (drop > 0) text.delete(at - drop, at)
                    if (cursor != null) cursor = at - drop
                    true
                }
                "finishComposingText" -> {
                    endComposition()
                    true
                }
                "setSelection", "beginBatchEdit", "endBatchEdit", "sendKeyEvent" -> true
                "getSelectedText" -> null
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        }
    }

    private fun controller(
        field: Field,
        states: MutableList<ImeUiState> = mutableListOf(),
        tradeEnglish: () -> List<EnglishWord> = { emptyList() },
    ): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
            field,
        ) as InputConnection
        val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
        return CandidateController(
            context = object : ContextWrapper(null) {},
            connection = { connection },
            editorInfo = { info },
            onUi = { states.add(it) },
            post = { it.run() },
            tradeEnglish = tradeEnglish,
        )
    }
}
