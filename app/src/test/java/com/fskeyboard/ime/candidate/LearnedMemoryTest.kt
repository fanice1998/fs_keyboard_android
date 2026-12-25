package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.emoji.EmojiHistory
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.keyboard.KeyboardMode
import com.fskeyboard.ime.settings.KeyboardPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LearnedMemoryTest {
    private val app = RuntimeEnvironment.getApplication()
    private val prefs = KeyboardPreferences(app)

    private fun files(part: LearnedPart) = part.files.map { File(app.filesDir, it) }

    private fun writeAll() {
        for (part in LearnedPart.entries) for (file in files(part)) {
            file.parentFile?.mkdirs()
            file.writeText("x")
        }
        EmojiHistory(app).record("🎉")
    }

    @Test
    fun onlyTheChosenPartsAreCleared() {
        for (chosen in LearnedPart.entries) {
            writeAll()
            val photo = File(app.filesDir, "appearance/photo.jpg").apply { parentFile?.mkdirs(); writeText("photo") }
            prefs.setRowHeightDp(51, flush = true)
            clearLearned(app, setOf(chosen))
            for (part in LearnedPart.entries) for (file in files(part)) {
                assertEquals("clearing $chosen, ${file.name}", part != chosen, file.exists())
            }
            assertEquals(chosen == LearnedPart.EMOJI, EmojiHistory(app).all().isEmpty())
            assertTrue(photo.exists())
            assertEquals(51, prefs.rowHeightDp())
        }
    }

    @Test
    fun aRunningKeyboardIsToldWhatWasCleared() {
        fun counts() = listOf(
            prefs.learnedClearCount(LearnedPart.WORDS), prefs.learnedClearCount(LearnedPart.TYPING), prefs.touchLogClearCount(),
            prefs.selectionLogClearCount(), prefs.deleteLogClearCount(), prefs.gestureLogClearCount(),
        )
        val before = counts()
        clearLearned(app, setOf(LearnedPart.TYPING))
        assertEquals(listOf(0, 1, 0, 0, 0, 0), counts().zip(before) { now, then -> now - then })
        clearLearned(app, LearnedPart.entries.toSet())
        assertEquals(listOf(1, 2, 1, 1, 1, 1), counts().zip(before) { now, then -> now - then })
    }

    /** A new file of what the user typed has to be in a part too, or 清除記憶 would leave it. */
    @Test
    fun everyLearnedFileInTheBackupBelongsToAPart() {
        val known = LearnedPart.entries.flatMap { it.files.toList() }
        for (rules in listOf("backup_rules.xml", "data_extraction_rules.xml")) {
            val named = Regex("domain=\"file\" path=\"([^\"]+)\"").findAll(File("src/main/res/xml/$rules").readText())
                .map { it.groupValues[1] }.toList()
            assertTrue(named.isNotEmpty())
            for (path in named) assertTrue("$path in $rules", path in known)
        }
    }

    private val field = StringBuilder()

    private fun controller(post: (Runnable) -> Unit): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "commitText" -> { field.append(arguments[0]); true }
                "getTextBeforeCursor" -> field.toString()
                "setComposingText", "finishComposingText", "deleteSurroundingText" -> true
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        } as InputConnection
        return CandidateController(
            context = object : ContextWrapper(app) {},
            connection = { connection },
            editorInfo = { EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT } },
            onUi = {},
            post = post,
            letterMode = { KeyboardMode.LATIN },
        )
    }

    private fun waitFor(what: String, ready: () -> Boolean) {
        for (i in 0 until 250) {
            if (ready()) return
            Thread.sleep(20)
        }
        assertTrue(what, ready())
    }

    private fun read(name: String): String = File(app.filesDir, name).let { if (it.isFile) it.readText() else "" }

    private fun learnSymbol(controller: CandidateController, word: String) {
        field.setLength(0)
        field.append(word)
        controller.onKey(KeyAction.Punctuation("!"))
    }

    @Test
    fun whatIsInMemoryDoesNotComeBackWithTheNextSave() {
        val started = CountDownLatch(1)
        val controller = controller { it.run(); started.countDown() }
        try {
            controller.start()
            assertTrue(started.await(5, TimeUnit.SECONDS))
            learnSymbol(controller, "before")
            controller.adjustCandidate(Candidate(text = "你", reading = "ㄋㄧˇ"), CandidateWeight.PROMOTE)
            waitFor("learned") { "before" in read(LearnedFiles.SYMBOLS) && "你" in read(LearnedFiles.PREFERENCE) }

            clearLearned(app, setOf(LearnedPart.WORDS, LearnedPart.TYPING))
            for (part in listOf(LearnedPart.WORDS, LearnedPart.TYPING)) controller.forgetLearned(part)
            learnSymbol(controller, "after")
            controller.adjustCandidate(Candidate(text = "好", reading = "ㄏㄠˇ"), CandidateWeight.PROMOTE)
            waitFor("learned again") { "after" in read(LearnedFiles.SYMBOLS) && "好" in read(LearnedFiles.PREFERENCE) }
            assertFalse("before" in read(LearnedFiles.SYMBOLS))
            assertFalse("你" in read(LearnedFiles.PREFERENCE))
        } finally {
            controller.close()
        }
    }

    @Test
    fun aClearWhileTheFilesAreStillBeingReadCountsToo() {
        File(app.filesDir, LearnedFiles.SYMBOLS).apply { parentFile?.mkdirs() }.writeText("before\t!\t4\n")
        val reading = CountDownLatch(1)
        val go = CountDownLatch(1)
        val controller = controller {
            if (Thread.currentThread().name == "fskeyboard-english") {
                reading.countDown()
                go.await(5, TimeUnit.SECONDS)
            }
            it.run()
        }
        try {
            controller.start()
            assertTrue(reading.await(5, TimeUnit.SECONDS))
            clearLearned(app, setOf(LearnedPart.TYPING))
            controller.forgetLearned(LearnedPart.TYPING)
            go.countDown()
            // The clear runs on the thread that applies the files. After it, a new word is all there is.
            Thread.sleep(200)
            learnSymbol(controller, "after")
            waitFor("learned") { "after" in read(LearnedFiles.SYMBOLS) }
            assertFalse("before" in read(LearnedFiles.SYMBOLS))
        } finally {
            go.countDown()
            controller.close()
        }
    }
}
