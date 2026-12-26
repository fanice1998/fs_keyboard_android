package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Nothing typed in a password field, or where the app asks for no learning, may be written to the phone.
 * These files are also part of the phone's backup.
 */
class PrivateFieldTest {
    private val root = Files.createTempDirectory("private-field").toFile()
    private val field = StringBuilder()
    private var composing = ""
    private var info = EditorInfo()
    private lateinit var controller: CandidateController

    private val text = InputType.TYPE_CLASS_TEXT
    private val passwords = listOf(
        InputType.TYPE_TEXT_VARIATION_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
    ).map { text or it }

    @Before
    fun open() {
        File(root, "lexicon").mkdirs()
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getTextBeforeCursor" -> field.toString() + composing
                "getTextAfterCursor" -> ""
                "commitText" -> true.also {
                    composing = ""
                    field.append(args[0])
                }
                "setComposingText" -> true.also { composing = args[0].toString() }
                "finishComposingText" -> true.also {
                    field.append(composing)
                    composing = ""
                }
                "beginBatchEdit", "endBatchEdit" -> true
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        } as InputConnection
        // Until the saved files are read, what is learned waits, and an email waits for ever without the word list.
        val started = CountDownLatch(1)
        controller = CandidateController(
            context = object : ContextWrapper(null) {
                override fun getFilesDir(): File = root
            },
            connection = { connection },
            editorInfo = { info },
            onUi = {},
            post = {
                it.run()
                started.countDown()
            },
            letterMode = { KeyboardMode.LATIN },
        )
        controller.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
    }

    @After
    fun close() {
        controller.close()
        root.deleteRecursively()
    }

    private fun enter(inputType: Int, imeOptions: Int = 0, hint: String? = null) {
        info = EditorInfo().apply {
            hintText = hint
            this.inputType = inputType
            this.imeOptions = imeOptions
        }
        field.setLength(0)
        composing = ""
        controller.onStartInput(false)
    }

    private fun type(keys: String) {
        for (key in keys) controller.onKey(if (key.isLetterOrDigit()) KeyAction.Character(key) else KeyAction.Punctuation(key.toString()))
    }

    /** Saves are queued on one thread, so once this one is there every earlier one is too. */
    private fun stored(): String {
        enter(text)
        field.append("ordinary")
        type("?")
        val symbols = File(root, "lexicon/symbols.tsv")
        for (i in 0 until 250) {
            if (symbols.isFile && symbols.readText().contains("ordinary\t?")) break
            Thread.sleep(20)
        }
        assertTrue("an ordinary field is still learned from", symbols.readText().contains("ordinary\t?"))
        return root.walk().filter { it.isFile }.joinToString("\n") { "${it.name}\n${it.readText()}" }
    }

    @Test
    fun aPasswordIsNotKept() {
        for (inputType in passwords) {
            enter(inputType)
            type("hunter42!")
            assertEquals("hunter42!", field.toString())
        }
        val kept = stored()
        assertFalse(kept, kept.contains("hunter", ignoreCase = true))
        assertFalse(kept, kept.contains("42"))
    }

    /** The type says plain text, only the words beside the field say what it is. */
    @Test
    fun aFieldCalledPasswordOrCardNumberIsNotKept() {
        for (hint in listOf("密碼", "Password", "身分證字號", "Card number", "驗證碼")) {
            enter(text, hint = hint)
            type("hunter42!")
            assertEquals("hunter42!", field.toString())
        }
        val kept = stored()
        assertFalse(kept, kept.contains("hunter", ignoreCase = true))
        assertFalse(kept, kept.contains("42"))
    }

    /** A word and an email address. */
    private fun typeAnywhere(imeOptions: Int): String {
        enter(text, imeOptions)
        type("secretword!")
        enter(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, imeOptions)
        type("someone")
        controller.onKey(KeyAction.Character('@'))
        type("example")
        controller.onKey(KeyAction.Enter)
        return stored()
    }

    @Test
    fun aFieldThatAsksForNoLearningIsNotKept() {
        val kept = typeAnywhere(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        assertFalse(kept, kept.contains("cretword"))
        assertFalse(kept, kept.contains("someone"))
    }

    @Test
    fun anOrdinaryFieldIsLearnedFrom() {
        val kept = typeAnywhere(0)
        assertTrue(kept, kept.contains("secretword\t1"))
        assertTrue(kept, kept.contains("cretword\t!"))
        assertTrue(kept, kept.contains("someone\texample"))
    }

    @Test
    fun whichFieldsMayBeLearnedFrom() {
        fun may(inputType: Int, imeOptions: Int = 0) = EnglishInputPolicy.mayLearn(
            EditorInfo().apply {
                this.inputType = inputType
                this.imeOptions = imeOptions
            },
        )
        assertTrue(EnglishInputPolicy.mayLearn(null))
        assertTrue(may(text))
        for (inputType in passwords) assertFalse(may(inputType))
        assertFalse(may(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(may(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        // Other options beside it do not hide it.
        assertFalse(may(text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_SEARCH))
        assertTrue(may(text, EditorInfo.IME_ACTION_SEARCH))
    }
}
