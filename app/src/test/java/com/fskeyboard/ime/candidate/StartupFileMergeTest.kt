package com.fskeyboard.ime.candidate

import android.content.ContextWrapper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.fskeyboard.ime.keyboard.KeyAction
import com.fskeyboard.ime.rerank.CandidatePipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A learn that lands while startup files are still on the worker must not
 * replace those files with the empty table plus that one row.
 */
class StartupFileMergeTest {
    @Test
    fun aLearnBeforeStartupLoadKeepsTheSavedFile() {
        val root = Files.createTempDirectory("startup-merge").toFile()
        val symbols = File(root, "lexicon/symbol_freq.tsv")
        val preference = File(root, "lexicon/candidate_pref.tsv")
        symbols.parentFile?.mkdirs()
        val originalSymbols = "hello\t!\t4\nworld\t?\t2\n"
        val originalPreference = "ㄋㄧˇ\t你\t2\t0\nㄏㄠˇ\t好\t1\t0\n"
        symbols.writeText(originalSymbols)
        preference.writeText(originalPreference)

        val releaseStartup = CountDownLatch(1)
        val startupQueued = CountDownLatch(1)
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getTextBeforeCursor" -> "hello"
                "commitText", "setComposingText", "finishComposingText", "deleteSurroundingText" -> true
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        } as InputConnection
        val controller = CandidateController(
            context = object : ContextWrapper(null) {
                override fun getFilesDir(): File = root
            },
            pipeline = CandidatePipeline(),
            connection = { connection },
            editorInfo = { EditorInfo() },
            onUi = {},
            post = { runnable ->
                if (Thread.currentThread().name == "fskeyboard-english") {
                    startupQueued.countDown()
                    assertTrue(releaseStartup.await(5, TimeUnit.SECONDS))
                }
                runnable.run()
            },
        )
        try {
            controller.start()
            assertTrue(startupQueued.await(5, TimeUnit.SECONDS))
            assertEquals(originalSymbols, symbols.readText())
            assertEquals(originalPreference, preference.readText())

            controller.onKey(KeyAction.Punctuation("!"))
            controller.adjustCandidate(
                Candidate(text = "你", engineIndex = 0, reading = "ㄋㄧˇ"),
                CandidateWeight.PROMOTE,
            )
            assertEquals(originalSymbols, symbols.readText())
            assertEquals(originalPreference, preference.readText())

            releaseStartup.countDown()
            val symbolsText = waitFor(symbols) { it.contains("hello\t!\t5") && it.contains("world\t?\t2") }
            val preferenceText = waitFor(preference) { it.contains("ㄋㄧˇ\t你\t3\t0") && it.contains("ㄏㄠˇ\t好\t1\t0") }
            assertTrue(symbolsText.contains("hello\t!\t5"))
            assertTrue(symbolsText.contains("world\t?\t2"))
            assertTrue(preferenceText.contains("ㄋㄧˇ\t你\t3\t0"))
            assertTrue(preferenceText.contains("ㄏㄠˇ\t好\t1\t0"))
        } finally {
            releaseStartup.countDown()
            controller.close()
        }
    }

    @Test
    fun closeBeforeStartupLoadStillSavesWhatWasLearned() {
        val root = Files.createTempDirectory("startup-close").toFile()
        val symbols = File(root, "lexicon/symbol_freq.tsv")
        val preference = File(root, "lexicon/candidate_pref.tsv")
        symbols.parentFile?.mkdirs()
        symbols.writeText("hello\t!\t4\nworld\t?\t2\n")
        preference.writeText("ㄋㄧˇ\t你\t2\t0\nㄏㄠˇ\t好\t1\t0\n")

        val release = CountDownLatch(1)
        val blocked = CountDownLatch(1)
        val controller = controller(root) { runnable ->
            if (Thread.currentThread().name == "fskeyboard-english") {
                blocked.countDown()
                assertTrue(release.await(5, TimeUnit.SECONDS))
            }
            runnable.run()
        }
        try {
            controller.start()
            assertTrue(blocked.await(5, TimeUnit.SECONDS))
            controller.onKey(KeyAction.Punctuation("!"))
            controller.adjustCandidate(
                Candidate(text = "你", engineIndex = 0, reading = "ㄋㄧˇ"),
                CandidateWeight.PROMOTE,
            )
            controller.close()
            release.countDown()
            val symbolsText = waitFor(symbols) { it.contains("hello\t!\t5") && it.contains("world\t?\t2") }
            val preferenceText = waitFor(preference) { it.contains("ㄋㄧˇ\t你\t3\t0") && it.contains("ㄏㄠˇ\t好\t1\t0") }
            assertTrue(symbolsText, symbolsText.contains("hello\t!\t5") && symbolsText.contains("world\t?\t2"))
            assertTrue(preferenceText, preferenceText.contains("ㄋㄧˇ\t你\t3\t0") && preferenceText.contains("ㄏㄠˇ\t好\t1\t0"))
        } finally {
            release.countDown()
            controller.close()
        }
    }

    @Test
    fun anUnreadableFileIsNotWrittenButTheOthersAre() {
        val root = Files.createTempDirectory("startup-unreadable").toFile()
        val symbols = File(root, "lexicon/symbol_freq.tsv")
        // A directory where the file should be: it exists, but cannot be read as a file.
        val preference = File(root, "lexicon/candidate_pref.tsv")
        preference.mkdirs()
        symbols.writeText("hello\t!\t4\n")

        val applied = CountDownLatch(1)
        val controller = controller(root) { runnable ->
            runnable.run()
            if (Thread.currentThread().name == "fskeyboard-english") applied.countDown()
        }
        try {
            controller.start()
            assertTrue(applied.await(5, TimeUnit.SECONDS))
            controller.adjustCandidate(
                Candidate(text = "你", engineIndex = 0, reading = "ㄋㄧˇ"),
                CandidateWeight.PROMOTE,
            )
            controller.onKey(KeyAction.Punctuation("!"))
            // The symbol save was queued after the preference save, so seeing it means both ran.
            waitFor(symbols) { it.contains("hello\t!\t5") }
            assertTrue(preference.isDirectory)
            assertTrue(symbols.readText().contains("hello\t!\t5"))
        } finally {
            controller.close()
        }
    }

    private fun controller(root: File, post: (Runnable) -> Unit): CandidateController {
        val connection = Proxy.newProxyInstance(
            InputConnection::class.java.classLoader,
            arrayOf(InputConnection::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getTextBeforeCursor" -> "hello"
                "commitText", "setComposingText", "finishComposingText", "deleteSurroundingText" -> true
                "toString" -> "field"
                "hashCode" -> 1
                "equals" -> false
                else -> null
            }
        } as InputConnection
        return CandidateController(
            context = object : ContextWrapper(null) {
                override fun getFilesDir(): File = root
            },
            pipeline = CandidatePipeline(),
            connection = { connection },
            editorInfo = { EditorInfo() },
            onUi = {},
            post = post,
        )
    }

    private fun waitFor(file: File, ready: (String) -> Boolean): String {
        val deadline = System.nanoTime() + 5_000_000_000L
        var text = ""
        while (System.nanoTime() < deadline) {
            text = if (file.isFile) file.readText() else ""
            if (ready(text)) return text
            Thread.sleep(20)
        }
        return text
    }
}
