package com.fskeyboard.ime.keyboard

import android.text.InputType
import com.fskeyboard.ime.candidate.SyllableReading
import com.fskeyboard.ime.selection.KeySwap
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchLearningTest {
    // ㄢ ㄠ ㄣ in a row, one key wide. ㄢ and ㄠ are neighbours; ㄢ and ㄣ are not.
    private val areas = listOf("ㄢ", "ㄠ", "ㄣ").mapIndexed { index, label ->
        KeyArea(label, centerX = index.toFloat(), centerY = 0f, width = 1f, height = 1f)
    }

    private fun touches(count: Int, key: String, intended: String = key) =
        List(count) { TouchSample(key, 0.4f, 0f, deleted = false, intended = intended) }

    /** Presses [keys], then takes a candidate that reads them as [meant]. */
    private fun TouchLog.choose(keys: String, meant: String = keys) {
        for (key in keys) record(key.toString(), 0f, 0f)
        resolve(keys, meant)
    }

    private val slip = KeySwap(meant = 'ㄢ', typed = 'ㄠ')

    @Test
    fun rightTouchesDoNotMakeASlipLookRarer() {
        val fresh = ConfusionModel(areas)
        val used = ConfusionModel(areas, touches(5_000, "ㄠ") + touches(5_000, "ㄢ"))
        assertEquals(fresh.logScore("ㄢ", "ㄠ"), used.logScore("ㄢ", "ㄠ"), 0.0)
        assertEquals(emptySet<KeySwap>(), used.habits)
    }

    @Test
    fun aSlipMadeAgainAndAgainIsAHabit() {
        assertEquals(emptySet<KeySwap>(), ConfusionModel(areas, touches(2, "ㄠ", intended = "ㄢ")).habits)
        assertEquals(setOf(slip), ConfusionModel(areas, touches(3, "ㄠ", intended = "ㄢ")).habits)
        assertEquals("not neighbours", emptySet<KeySwap>(), ConfusionModel(areas, touches(9, "ㄣ", intended = "ㄢ")).habits)
    }

    private fun habitsAfter(typed: String, again: String): Set<KeySwap> {
        val log = TouchLog(null)
        log.recording = true
        repeat(3) {
            for (key in typed) log.record(key.toString(), 0f, 0f)
            repeat(typed.length) { log.markDeleted() }
            log.choose(again)
        }
        return ConfusionModel(areas, log.snapshot()).habits
    }

    @Test
    fun aKeyDeletedAndPressedNextToItIsASlip() {
        assertEquals(setOf(slip), habitsAfter("ㄠ", "ㄢ"))
        assertEquals("the key behind it was deleted with it", setOf(slip), habitsAfter("ㄠㄣ", "ㄢㄣ"))
        assertEquals("the same keys again", emptySet<KeySwap>(), habitsAfter("ㄠㄣ", "ㄠㄣ"))
        assertEquals("two other keys are another word", emptySet<KeySwap>(), habitsAfter("ㄠㄣ", "ㄢㄠ"))
        assertEquals("too few keys to compare", emptySet<KeySwap>(), habitsAfter("ㄠㄣㄣㄣ", "ㄢ"))
    }

    @Test
    fun aWordSentAndTypedAgainShowsTheSlipToo() {
        val log = TouchLog(null)
        log.recording = true
        fun send(keys: String, meant: String = keys, deleted: Int = 0) {
            log.choose(keys, meant)
            log.sent(listOf(1, keys.length - 1), deleted)
        }
        fun habits() = ConfusionModel(areas, log.snapshot()).habits
        repeat(3) {
            send("ㄣㄠ")
            send("ㄣㄢ")
        }
        assertEquals("nothing was deleted in between", emptySet<KeySwap>(), habits())
        repeat(3) {
            send("ㄣㄠ")
            send("ㄣㄢ", deleted = 2)
        }
        assertEquals(setOf(slip), habits())
        log.clear()
        repeat(3) {
            send("ㄣㄠ", meant = "ㄣㄢ")
            send("ㄣㄠ", deleted = 2)
        }
        assertEquals("a wrong correction that was undone teaches nothing", emptySet<KeySwap>(), habits())
    }

    @Test
    fun clearingTheRecordForgetsTheHabits() {
        val log = TouchLog(null)
        log.recording = true
        repeat(3) { log.choose("ㄠ", "ㄢ") }
        val learning = TouchLearning(log, SyllableTable.parse(sequenceOf("ㄊㄧㄢ\t1", "ㄊㄧㄠ\t1")), { areas })
        val typed = SyllableReading(
            "ㄊㄧㄠ", ZhuyinTone.NONE,
            listOf(emptyList(), emptyList(), listOf(NearbyKey("ㄠ", 1f), NearbyKey("ㄢ", 0f))),
        )
        fun found() = learning.slips(listOf(typed))!!
        fun cost() = found().spans.single { it.from == 0 && it.until == 3 }.syllables.single { it.syllable.body == "ㄊㄧㄢ" }.log
        assertEquals(setOf(slip), found().habits)
        val before = cost()
        log.clear()
        assertEquals(0, log.size())
        assertEquals(emptySet<KeySwap>(), found().habits)
        assertEquals("what a slip costs does not hang on the record", cost(), before, 0.0)
        assertEquals(SlipCosts().swap * ConfusionModel(areas).logScore("ㄢ", "ㄠ"), before, 1e-5)
    }

    @Test
    fun aPasswordFieldIsNotRecorded() {
        val text = InputType.TYPE_CLASS_TEXT
        assertTrue(TouchLog.shouldRecord(true, text))
        assertFalse(TouchLog.shouldRecord(false, text))
        assertFalse(TouchLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertFalse(TouchLog.shouldRecord(true, text, android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        assertFalse(TouchLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertFalse(TouchLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertFalse(TouchLog.shouldRecord(true, InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        val log = TouchLog(null)
        log.recording = TouchLog.shouldRecord(true, text or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        assertFalse(log.record("ㄅ", 0f, 0f))
        assertEquals(0, log.size())
    }

    @Test
    fun theRecordKeepsOnlyTheNewestSamples() {
        val log = TouchLog(null, capacity = 100)
        log.recording = true
        for (index in 0 until 250) log.record("ㄅ", index.toFloat(), 0f)
        assertEquals(100, log.size())
        assertEquals(150f, log.snapshot().first().dx, 0f)
        assertEquals(20_000, TouchLog.CAPACITY)
    }

    @Test
    fun theRecordSurvivesARestartAndLearnsWhichKeyWasMeant() {
        val file = File.createTempFile("touch-log", ".tsv")
        try {
            val log = TouchLog(file)
            log.recording = true
            log.record("ㄠ", 0.3f, 0.1f)
            log.record("ㄅ", 0f, 0f)
            log.markDeleted()
            log.resolve("ㄠ", "ㄢ")
            log.save()
            assertEquals(2, TouchLog.count(file))
            val again = TouchLog(file).snapshot()
            assertEquals(listOf("ㄠ", "ㄅ"), again.map { it.key })
            assertEquals("ㄢ", again[0].intended)
            assertTrue(again[1].deleted)
        } finally {
            file.delete()
        }
    }
}
