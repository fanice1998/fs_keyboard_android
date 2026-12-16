package com.fskeyboard.ime.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectionLogTest {
    private fun logWith(capacity: Int = 5000, file: File? = null) =
        SelectionLog(file, capacity).also { it.recording = true }

    private fun add(log: SelectionLog, sentence: String = "你好") =
        log.record("早安", sentence, "ㄋㄧˇ ㄏㄠˇ", "尼好", 1)

    @Test
    fun nothingIsRecordedWhileRecordingIsOff() {
        val log = SelectionLog(null)
        assertFalse(add(log))
        assertEquals(0, log.size())
    }

    @Test
    fun aLineHasTheEvaluationColumns() {
        val log = logWith()
        assertTrue(log.record("早安", "你好", "ㄋㄧˇ ㄏㄠˇ", "尼好", 2))
        assertEquals(listOf("早安|你好|ㄋㄧˇ ㄏㄠˇ|尼好|2"), log.snapshot())
    }

    @Test
    fun contextIsCutToTwentyChars() {
        val log = logWith()
        log.record("一".repeat(30), "你好", "ㄋㄧˇ ㄏㄠˇ", "你好", 0)
        assertEquals("一".repeat(20) + "|你好|ㄋㄧˇ ㄏㄠˇ|你好|0", log.snapshot().single())
    }

    @Test
    fun theOldestLinesAreDroppedAtCapacity() {
        val log = logWith(capacity = 3)
        for (i in 1..5) add(log, sentence = "句$i")
        assertEquals(3, log.size())
        assertTrue(log.snapshot().first().contains("|句3|"))
        assertTrue(log.snapshot().last().contains("|句5|"))
    }

    @Test
    fun separatorsInFieldsAreHandled() {
        val log = logWith()
        assertFalse(log.record("", "你|好", "ㄋㄧˇ", "", 0))
        assertFalse(log.record("", "你好", "ㄋㄧˇ\nㄏㄠˇ", "", 0))
        assertFalse(log.record("", "你好", "ㄋㄧˇ", "尼\r好", 0))
        assertEquals(0, log.size())
        // Context keeps only what follows the last separator.
        assertTrue(log.record("上行\n這行|尾", "你好", "ㄋㄧˇ ㄏㄠˇ", "你好", 0))
        assertEquals("尾|你好|ㄋㄧˇ ㄏㄠˇ|你好|0", log.snapshot().single())
    }

    @Test
    fun writeAndReadComeBack() {
        val file = File.createTempFile("selection", ".txt")
        try {
            val log = logWith(file = file)
            add(log, "你好")
            add(log, "再見")
            log.save()
            val again = SelectionLog(file)
            assertEquals(log.snapshot(), again.snapshot())
            assertEquals(2, SelectionLog.count(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun clearEmptiesMemoryAndFile() {
        val file = File.createTempFile("selection", ".txt")
        try {
            val log = logWith(file = file)
            add(log)
            log.save()
            log.clear()
            assertEquals(0, log.size())
            assertFalse(file.exists())
            assertEquals(0, SelectionLog.count(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun syllablesAreWrittenLikeTheEvaluationFiles() {
        assertEquals("ㄋㄧˇ", SelectionLog.syllableText("ㄋㄧ", ZhuyinTone.THIRD))
        assertEquals("ㄇㄚ", SelectionLog.syllableText("ㄇㄚ", ZhuyinTone.NONE))
        assertEquals("˙ㄇㄚ", SelectionLog.syllableText("ㄇㄚ", ZhuyinTone.NEUTRAL))
    }

    @Test
    fun fieldsThatMustNotBeRecorded() {
        val text = InputType.TYPE_CLASS_TEXT
        assertTrue(SelectionLog.shouldRecord(true, text, 0, false))
        assertFalse(SelectionLog.shouldRecord(false, text, 0, false))
        assertFalse(SelectionLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0, false))
        assertFalse(SelectionLog.shouldRecord(true, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0, false))
        assertFalse(SelectionLog.shouldRecord(true, text, 0, otpField = true))
        assertFalse(SelectionLog.shouldRecord(true, text, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, false))
        assertFalse(SelectionLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, false))
        assertFalse(SelectionLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, 0, false))
        assertFalse(SelectionLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_URI, 0, false))
    }
}
