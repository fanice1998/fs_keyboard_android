package com.fskeyboard.ime.keyboard

import android.text.InputType
import com.fskeyboard.ime.candidate.SyllableReading
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchLearningTest {
    // ㄢ ㄠ ㄣ in a row, one key wide. ㄢ and ㄠ are neighbours; ㄢ and ㄣ are not.
    private val areas = listOf("ㄢ", "ㄠ", "ㄣ").mapIndexed { index, label ->
        KeyArea(label, centerX = index.toFloat(), centerY = 0f, width = 1f, height = 1f)
    }

    private fun mistakes(count: Int, intended: String, key: String) =
        List(count) { TouchSample(key, 0.4f, 0f, deleted = false, intended = intended) }

    @Test
    fun theRecordRaisesTheChanceOfTheKeyThatIsOftenPressedByMistake() {
        val geometric = ConfusionModel(areas)
        val learned = ConfusionModel(areas, mistakes(30, intended = "ㄢ", key = "ㄠ"))
        assertTrue(geometric.geometric("ㄢ", "ㄠ") > 0.0)
        assertEquals(geometric.geometric("ㄢ", "ㄠ"), geometric.probability("ㄢ", "ㄠ"), 1e-9)
        assertTrue(learned.probability("ㄢ", "ㄠ") > geometric.probability("ㄢ", "ㄠ"))
        // A key the record never mentions keeps its geometric value.
        assertEquals(geometric.probability("ㄠ", "ㄢ"), learned.probability("ㄠ", "ㄢ"), 1e-9)
        assertEquals(0.0, learned.probability("ㄢ", "ㄣ"), 0.0)
    }

    @Test
    fun clearingTheRecordGoesBackToTheGeometricValue() {
        val log = TouchLog(null)
        log.recording = true
        repeat(30) { log.record("ㄠ", 0.4f, 0f) }
        log.resolve("ㄠ".repeat(30), "ㄢ".repeat(30))
        val geometric = ConfusionModel(areas).probability("ㄢ", "ㄠ")
        assertTrue(ConfusionModel(areas, log.snapshot()).probability("ㄢ", "ㄠ") > geometric)
        val table = SyllableTable.parse(sequenceOf("ㄊㄧㄢ\t1", "ㄊㄧㄠ\t1"))
        val learning = TouchLearning(log, table, { areas })
        val typed = SyllableReading(
            "ㄊㄧㄠ", ZhuyinTone.NONE,
            listOf(emptyList(), emptyList(), listOf(NearbyKey("ㄠ", 1f), NearbyKey("ㄢ", 0f))),
        )
        val learned = learning.alternatives(listOf(typed))!!.single().single().log
        log.clear()
        assertEquals(0, log.size())
        val cleared = learning.alternatives(listOf(typed))!!.single().single().log
        assertTrue(learned > cleared)
        assertEquals(ConfusionModel(areas).logScore("ㄢ", "ㄠ"), cleared, 1e-9)
    }

    @Test
    fun aKeyCloseToTheTypedOneBecomesAReplacementOnlyWhenItIsLegal() {
        val table = SyllableTable.parse(sequenceOf("ㄊㄧㄢ\t1", "ㄊㄧㄠ\t1"))
        val model = ConfusionModel(areas)
        val alternatives = ReadingAlternatives(table) { model }
        val near = listOf(
            listOf(NearbyKey("ㄊ", 1f)),
            listOf(NearbyKey("ㄧ", 1f)),
            listOf(NearbyKey("ㄠ", 1f), NearbyKey("ㄢ", 0f)),
        )
        val typed = SyllableReading("ㄊㄧㄠ", ZhuyinTone.NONE, near)
        val built = alternatives.build(listOf(typed))
        assertNotNull(built)
        val found = built!!.single()
        assertEquals(listOf("ㄊㄧㄢ"), found.map { it.syllable })
        assertTrue(found[0].log > ALT_MIN_LOG && found[0].log < 0.0)

        // ㄣ is not a neighbour and ㄊㄧㄣ is not a syllable: nothing to offer.
        val far = SyllableReading(
            "ㄊㄧㄠ", ZhuyinTone.NONE,
            listOf(emptyList(), emptyList(), listOf(NearbyKey("ㄠ", 1f), NearbyKey("ㄣ", 0f))),
        )
        assertNull(alternatives.build(listOf(far)))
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
