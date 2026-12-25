package com.fskeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CrashSummaryTest {
    private fun summary(error: Throwable) = CrashSummary.of(CrashLog.format("main", error, 1_700_000_000_000L).lineSequence())!!

    @Test
    fun itSaysWhenWhatAndWhere() {
        val lines = summary(IllegalStateException("field closed", NullPointerException())).lines()
        assertEquals("2023-11-14T22:13:20Z", lines[0])
        assertEquals("java.lang.IllegalStateException", lines[1])
        assertTrue(lines[2], lines[2].startsWith("  at ") && lines[2].contains("com.fskeyboard.ime.CrashSummaryTest.itSaysWhenWhatAndWhere(CrashSummaryTest.kt:"))
        assertTrue("Caused by: java.lang.NullPointerException" in lines)
    }

    /** A message can be any text, over more lines, also one that looks like a part of the record. */
    @Test
    fun noWordOfAMessageGetsIn() {
        val typed = "明天見 secret\nfanice.com\nmy.PasswordError: hunter2\n\tat home (晚上)\nat 台北.車站(東門:3)\nCaused by: 我.的Exception\n2023-11-14T22:13:20Z thread=x"
        val error = IllegalArgumentException(typed, IndexOutOfBoundsException(typed))
        error.addSuppressed(IllegalStateException(typed))
        val text = summary(error)
        for (word in listOf("明天", "secret", "fanice", "Password", "hunter2", "home", "台北", "東門", "我", "thread")) {
            assertFalse("$word in\n$text", text.contains(word))
        }
        assertTrue(text.contains("Suppressed: java.lang.IllegalStateException"))
        assertTrue(text.contains("Caused by: java.lang.IndexOutOfBoundsException"))
    }

    @Test
    fun framesOfAndroidAndOfMadeCodeAreKept() {
        val frames = listOf(
            "android.os.Handler.dispatchMessage(Handler.java:110)",
            "java.lang.reflect.Method.invoke(Native Method)",
            "com.fskeyboard.ime.Foo\$\$ExternalSyntheticLambda0.run(D8\$\$SyntheticClass:0)",
            "com.fskeyboard.ime.Foo.<init>(Unknown Source:12)",
        )
        val text = CrashSummary.of((listOf("x", "java.lang.StackOverflowError: stack size 8192KB") + frames.map { "\tat $it" }).asSequence())
        assertEquals("java.lang.StackOverflowError\n" + frames.joinToString("\n") { "  at $it" }, text)
    }

    @Test
    fun aLongRecordIsCutButKeepsTheCause() {
        val error = IllegalStateException(StackOverflowError())
        val frames = Array(2_000) { StackTraceElement("com.fskeyboard.ime.Loop", "again$it", "Loop.kt", it + 1) }
        error.stackTrace = frames
        error.cause!!.stackTrace = frames.reversedArray()
        val text = summary(error)
        assertEquals(CrashSummary.MAX_FRAMES * 2, text.lines().count { it.startsWith("  at ") })
        assertTrue(text.contains("Caused by: java.lang.StackOverflowError"))
        assertTrue(text.length <= CrashSummary.MAX_CHARS)
    }

    @Test
    fun withoutACrashThereIsNothing() {
        val dir = Files.createTempDirectory("crash-none").toFile()
        assertNull(CrashSummary.read(dir))
        CrashLog.appendNote(dir, "a note")
        assertNull(CrashSummary.read(dir))
        CrashLog.write(dir, "main", IllegalStateException("x"))
        assertTrue(CrashSummary.read(dir)!!.contains("java.lang.IllegalStateException"))
    }
}
