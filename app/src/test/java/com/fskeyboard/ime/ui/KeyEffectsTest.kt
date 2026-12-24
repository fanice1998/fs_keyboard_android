package com.fskeyboard.ime.ui

import com.fskeyboard.ime.settings.ThemeEdits
import com.fskeyboard.ime.settings.ThemeEditorRules
import com.fskeyboard.ime.settings.ThemeSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class KeyEffectsTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    @Test
    fun durationsDivideBySpeed() {
        for (speed in listOf(50, 100, 200)) {
            assertEquals(800 * 100 / speed, KeyEffects.durationMs(KeyAnimation.SNOW, speed))
            assertEquals(480 * 100 / speed, KeyEffects.durationMs(KeyAnimation.GLOW, speed))
            assertEquals(160 * 100 / speed, KeyEffects.durationMs(KeyAnimation.RIPPLE, speed))
        }
        assertEquals(0, KeyEffects.durationMs(KeyAnimation.NONE, 100))
        assertEquals(1600, KeyEffects.durationMs(KeyAnimation.SNOW, 10))
    }

    @Test
    fun snowTableStaysInRange() {
        assertEquals(8, KeyEffects.SNOW.size)
        for (flake in KeyEffects.SNOW) {
            assertTrue(abs(flake.dx) <= 1f && abs(flake.dy) <= 1f)
            assertTrue(flake.sizeDp in 3f..7f)
            for (step in 0..10) {
                val t = step / 10f
                assertTrue(abs(KeyEffects.flakeX(flake, t)) <= 2f)
                assertTrue(abs(KeyEffects.flakeY(flake, t)) <= 2.6f)
            }
        }
        assertEquals(1f, KeyEffects.snowAlpha(0f), 0.001f)
        assertEquals(0f, KeyEffects.snowAlpha(1f), 0.001f)
    }

    @Test
    fun atMostThreeGroupsAlive() {
        var starts = emptyList<Long>()
        for (i in 0 until 6) starts = KeyEffects.admit(starts, 100L + i, 800)
        assertEquals(listOf(103L, 104L, 105L), starts)
        // Finished groups leave first.
        assertEquals(listOf(5000L), KeyEffects.admit(listOf(100L, 200L), 5000L, 800))
    }

    @Test
    fun wavesAreShortAndQuietAtTheEdges() {
        val expected = mapOf(KeySound.WOOD to 50, KeySound.DROP to 120, KeySound.TYPEWRITER to 30)
        for ((sound, ms) in expected) {
            val wave = KeyEffects.wave(sound)
            assertEquals(KeyEffects.SAMPLE_RATE * ms / 1000, wave.size)
            assertTrue(abs(wave.first().toInt()) < 300)
            assertTrue(abs(wave.last().toInt()) < 300)
            val peak = wave.maxOf { abs(it.toInt()) }
            assertTrue(peak in 1000..Short.MAX_VALUE.toInt())
        }
        assertEquals(0, KeyEffects.wave(KeySound.NONE).size)
    }

    @Test
    fun silentRingerStaysQuiet() {
        assertTrue(KeyEffects.audible(KeySound.WOOD, KeyEffects.RINGER_NORMAL))
        assertFalse(KeyEffects.audible(KeySound.WOOD, KeyEffects.RINGER_VIBRATE))
        assertFalse(KeyEffects.audible(KeySound.WOOD, KeyEffects.RINGER_SILENT))
        assertFalse(KeyEffects.audible(KeySound.NONE, KeyEffects.RINGER_NORMAL))
    }

    @Test
    fun newAnimationsStoreAndOldReadersFallBack() {
        assertEquals(KeyAnimation.SNOW, KeyAnimation.of(KeyAnimation.SNOW.stored()))
        assertEquals(KeyAnimation.GLOW, KeyAnimation.of(KeyAnimation.GLOW.stored()))
        assertEquals(KeyAnimation.NONE, KeyAnimation.of("confetti"))
        assertEquals(KeySound.NONE, KeySound.of("gong"))
    }

    @Test
    fun oldSaveReadsAsBefore() {
        val old = paper.encode().lines().filterNot {
            it.startsWith("effectSpeedPercent") || it.startsWith("keySound") ||
                it.contains(".effectColor")
        }.joinToString("\n")
        val back = ThemeSpec.decode(old)!!
        assertEquals(paper, back)
        assertEquals(paper.light.defaultEffect, back.light.effectColor)
        assertEquals(null, back.resolved(false, null).effectColor)
    }

    @Test
    fun newFieldsRoundTripAndClamp() {
        val spec = paper.copy(
            light = paper.light.copy(effectColor = 0xFF123456.toInt()),
            shape = paper.shape.copy(
                animation = KeyAnimation.SNOW,
                effectSpeedPercent = 150,
                keySound = KeySound.DROP,
                keySoundVolume = 40,
            ),
        )
        val back = ThemeSpec.decode(spec.encode())!!
        assertEquals(spec, back)
        assertEquals(0xFF123456.toInt(), back.resolved(false, null).effectColor)
        val wild = spec.shape.copy(effectSpeedPercent = 900, keySoundVolume = 0).clamped()
        assertEquals(200, wild.effectSpeedPercent)
        assertEquals(10, wild.keySoundVolume)
    }

    @Test
    fun editorShowsOnlyRowsThatDoSomething() {
        val none = ThemeEditorRules.items(ThemeSection.FEEL_ANIMATION, paper.shape)
        assertFalse(none.any { it.name == "EFFECT_SPEED" || it.name == "EFFECT_COLOR" })
        val snow = ThemeEdits.animation(paper, KeyAnimation.SNOW).shape
        val names = ThemeEditorRules.items(ThemeSection.FEEL_ANIMATION, snow).map { it.name }
        assertTrue("EFFECT_SPEED" in names && "EFFECT_COLOR" in names)
        val pop = ThemeEdits.animation(paper, KeyAnimation.POP).shape
        val popNames = ThemeEditorRules.items(ThemeSection.FEEL_ANIMATION, pop).map { it.name }
        assertTrue("EFFECT_SPEED" in popNames && "EFFECT_COLOR" !in popNames)
        assertEquals(1, ThemeEditorRules.items(ThemeSection.FEEL_SOUND, paper.shape).size)
        val wood = ThemeEdits.keySound(paper, KeySound.WOOD).shape
        assertEquals(2, ThemeEditorRules.items(ThemeSection.FEEL_SOUND, wood).size)
    }
}
