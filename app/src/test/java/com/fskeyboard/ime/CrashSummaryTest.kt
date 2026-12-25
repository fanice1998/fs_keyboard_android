package com.fskeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CrashSummaryTest {
    private fun summary(error: Throwable) = CrashSummary.format(error, "0.1.7", 1_700_000_000_000L)

    @Test
    fun itSaysWhenWhatAndWhere() {
        val lines = summary(IllegalStateException("field closed", NullPointerException())).lines()
        assertEquals("2023-11-14T22:13:20Z 0.1.7", lines[0])
        assertEquals("java.lang.IllegalStateException", lines[1])
        assertTrue(lines[2], lines[2].startsWith("  at ") && lines[2].contains("com.fskeyboard.ime.CrashSummaryTest.itSaysWhenWhatAndWhere(CrashSummaryTest.kt:"))
        assertTrue("Caused by: java.lang.NullPointerException" in lines)
    }

    @Test
    fun noWordOfAMessageGetsIn() {
        val typed = "明天見 secret\n\tat home.Page.open(Page.kt:3)"
        val error = IllegalArgumentException(typed, IndexOutOfBoundsException(typed))
        error.addSuppressed(IllegalStateException(typed))
        val text = summary(error)
        for (word in listOf("明天", "secret", "home.Page")) assertFalse("$word in\n$text", text.contains(word))
        assertTrue(text.contains("Suppressed: java.lang.IllegalStateException"))
        assertTrue(text.contains("Caused by: java.lang.IndexOutOfBoundsException"))
    }

    @Test
    fun aLongRecordIsCutButKeepsTheCause() {
        val error = IllegalStateException(StackOverflowError())
        val frames = Array(2_000) { StackTraceElement("com.fskeyboard.ime.Loop", "again", "Loop.kt", it + 1) }
        error.stackTrace = frames
        error.cause!!.stackTrace = frames
        val text = summary(error)
        assertEquals(CrashSummary.MAX_FRAMES * 2, text.lines().count { it.startsWith("  at ") })
        assertTrue(text.contains("Caused by: java.lang.StackOverflowError"))
        assertTrue(text.length <= CrashSummary.MAX_CHARS)
    }

    @Test
    fun theLongNameOfAMappingIsShortened() {
        assertEquals("a.b.c(r8-map-id-00f1e9f:12)", CrashSummary.short("a.b.c(r8-map-id-" + "00f1e9fe8a75bad2".repeat(4) + ":12)"))
    }

    @Test
    fun errorsThatCauseEachOtherAreWrittenOnce() {
        val first = IllegalStateException()
        first.initCause(IllegalArgumentException(first))
        assertEquals(1, summary(first).lines().count { it.contains("IllegalStateException") })
    }

    @Test
    fun withoutACrashThereIsNothing() {
        val dir = Files.createTempDirectory("crash-none").toFile()
        assertNull(CrashSummary.read(dir))
        CrashSummary.write(dir, IllegalStateException("x"), "0.1.7", 0L)
        assertTrue(CrashSummary.read(dir)!!.contains("java.lang.IllegalStateException"))
    }
}
