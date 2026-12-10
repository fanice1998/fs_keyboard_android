package com.fskeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CrashLogTest {
    @Test
    fun theRecorderWritesTheStackAndThenCallsThePreviousHandler() {
        val dir = Files.createTempDirectory("crash-log").toFile()
        var chained: Throwable? = null
        val recorder = CrashLog.Recorder(dir, Thread.UncaughtExceptionHandler { _, error ->
            chained = error
        }) { 1_700_000_000_000L }
        val boom = IllegalStateException("field closed")
        recorder.uncaughtException(Thread.currentThread(), boom)
        val text = CrashLog.read(dir)!!
        assertTrue(text.startsWith("${java.time.Instant.ofEpochMilli(1_700_000_000_000L)} thread="))
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("field closed"))
        assertEquals(boom, chained)
        assertFalse(File(dir, "crash/last-crash.txt.partial").exists())
    }

    @Test
    fun aMissingCrashFileReadsAsNothing() {
        val dir = Files.createTempDirectory("crash-empty").toFile()
        assertNull(CrashLog.read(dir))
    }
}
