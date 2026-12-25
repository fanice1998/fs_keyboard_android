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
    fun aFullRecordSurvivesARestart() {
        val file = File.createTempFile("selection-log", ".txt")
        try {
            file.writeText((1..5000).joinToString("") { "早安|句$it|ㄐㄩˋ|句$it|0\n" })
            val log = logWith(capacity = SelectionLog.CAPACITY, file = file)
            assertEquals(5000, log.size())
            for (i in 5001..20_001) add(log, sentence = "句$i")
            log.save()
            val again = SelectionLog(file)
            assertEquals(20_000, again.size())
            assertTrue(again.snapshot().first().contains("|句2|"))
            assertTrue(again.snapshot().last().contains("|句20001|"))
        } finally {
            file.delete()
        }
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
    fun replaceLastSwapsOnlyAMatchingLastLine() {
        val log = logWith()
        add(log, "你好")
        add(log, "再見")
        val last = log.lastLine()!!
        assertTrue(log.replaceLast(last, "早安", "再健", "ㄗㄞˋ ㄐㄧㄢˋ", "再見", 2))
        assertEquals(2, log.size())
        assertEquals("早安|再健|ㄗㄞˋ ㄐㄧㄢˋ|再見|2", log.lastLine())
        assertTrue(log.snapshot().first().contains("|你好|"))
    }

    @Test
    fun replaceLastAddsALineWhenTheLastOneChanged() {
        val log = logWith()
        add(log, "你好")
        add(log, "再見")
        val stale = log.snapshot().first()
        assertTrue(log.replaceLast(stale, "", "改", "ㄍㄞˇ", "改", 1))
        assertEquals(3, log.size())
        assertEquals(stale, log.snapshot().first())
        assertEquals("|改|ㄍㄞˇ|改|1", log.lastLine())
        val empty = logWith()
        assertTrue(empty.replaceLast("x", "", "改", "ㄍㄞˇ", "改", 1))
        assertEquals(1, empty.size())
    }

    @Test
    fun replaceLastKeepsCapacityAndRefusesWhenNotRecording() {
        val log = logWith(capacity = 2)
        add(log, "一")
        add(log, "二")
        assertTrue(log.replaceLast("none", "", "三", "ㄙㄢ", "三", 0))
        assertEquals(2, log.size())
        assertTrue(log.snapshot().first().contains("|二|"))
        log.recording = false
        assertFalse(log.replaceLast(log.lastLine()!!, "", "四", "ㄙˋ", "四", 0))
        assertTrue(log.lastLine()!!.contains("|三|"))
    }

    @Test
    fun replaceLastWritesAndReadsBack() {
        val file = File.createTempFile("selection", ".txt")
        try {
            val log = logWith(file = file)
            add(log, "你好")
            log.replaceLast(log.lastLine()!!, "早安", "你號", "ㄋㄧˇ ㄏㄠˋ", "你好", 1)
            log.save()
            val again = SelectionLog(file)
            assertEquals(log.snapshot(), again.snapshot())
            assertEquals(1, again.size())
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
