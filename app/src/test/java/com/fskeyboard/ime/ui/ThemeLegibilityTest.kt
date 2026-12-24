package com.fskeyboard.ime.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeLegibilityTest {
    private val threshold = ThemeLegibility.THRESHOLD

    private fun samplesOf(spec: ThemeSpec, night: Boolean): List<Int> {
        val side = spec.side(night)
        return listOf(side.background, side.backgroundEnd)
    }

    @Test
    fun fivePresetsPassOnBothSides() {
        for (id in PRESET_IMAGE_IDS) {
            val spec = ThemePresets.apply(ThemeSpec.of(KeyboardTheme.paper()), id)
            for (night in listOf(false, true)) {
                val samples = samplesOf(spec, night)
                assertTrue("$id keys night=$night", ThemeLegibility.keys(spec, night, samples) >= threshold)
                assertTrue("$id candidates night=$night", ThemeLegibility.candidates(spec, night, samples) >= threshold)
            }
        }
    }

    @Test
    fun stockThemesPass() {
        for (theme in listOf(KeyboardTheme.paper(), KeyboardTheme.ink())) {
            val spec = ThemeSpec.of(theme)
            for (night in listOf(false, true)) {
                val samples = listOf(spec.side(night).background)
                assertTrue(ThemeLegibility.keys(spec, night, samples) >= threshold)
                assertTrue(ThemeLegibility.candidates(spec, night, samples) >= threshold)
            }
        }
    }

    @Test
    fun lowContrastIsReportedNotBlocked() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val grey = 0xFF777777.toInt()
        val spec = paper.copy(light = paper.light.copy(key = grey, label = grey, candidateText = grey, candidateUnselected = grey))
        val samples = listOf(spec.light.background)
        assertTrue(ThemeLegibility.keys(spec, false, samples) < threshold)
        assertTrue(ThemeLegibility.candidates(spec, false, samples) < threshold)
    }

    private fun randomColor(random: Random): Int = random.nextInt(0x1000000) or 0xFF000000.toInt()

    private fun randomSpec(random: Random): ThemeSpec {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        fun side(): ThemeSide = base.light.copy(
            background = randomColor(random),
            backgroundEnd = randomColor(random),
            key = randomColor(random),
            keyAction = randomColor(random),
            label = randomColor(random),
            spaceLabel = randomColor(random),
            candidateBar = randomColor(random),
            candidateSelected = randomColor(random),
            candidateUnselected = randomColor(random),
            candidateText = randomColor(random),
        )
        val shape = ThemeShape(
            backgroundKind = BackgroundKind.values()[random.nextInt(3)],
            dimPercent = random.nextInt(0, 81),
            keyThroughPercent = random.nextInt(0, 81),
            keyBorderStyle = KeyBorderStyle.values()[random.nextInt(3)],
            candidateBarOwn = random.nextBoolean(),
            candidateThroughPercent = random.nextInt(0, 81),
        ).clamped()
        return ThemeSpec(light = side(), dark = side(), shape = shape)
    }

    @Test
    fun fixAlwaysReachesThresholdAndLeavesPassingThemesAlone() {
        val random = Random(20261224)
        var changed = 0
        repeat(500) {
            val spec = randomSpec(random)
            for (night in listOf(false, true)) {
                val samples = samplesOf(spec, night)
                val passing = ThemeLegibility.keys(spec, night, samples) >= threshold &&
                    ThemeLegibility.candidates(spec, night, samples) >= threshold
                val fixed = ThemeLegibility.fix(spec, night, samples)
                assertTrue(ThemeLegibility.keys(fixed, night, samples) >= threshold)
                assertTrue(ThemeLegibility.candidates(fixed, night, samples) >= threshold)
                if (passing) assertSame(spec, fixed) else changed += 1
            }
        }
        assertTrue(changed > 0)
    }

    @Test
    fun fixLowersTheShareBeforeTouchingColors() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val white = 0xFFFFFFFF.toInt()
        val spec = paper.copy(
            light = paper.light.copy(key = white, keyAction = white, label = 0xFF333333.toInt(), spaceLabel = 0xFF333333.toInt()),
            shape = paper.shape.copy(keyThroughPercent = 80),
        )
        val samples = listOf(0xFF202020.toInt())
        assertTrue(ThemeLegibility.keys(spec, false, samples) < threshold)
        val fixed = ThemeLegibility.fix(spec, false, samples)
        assertEquals(spec.light.label, fixed.light.label)
        assertTrue(fixed.shape.keyThroughPercent < 80)
        assertEquals(0, fixed.shape.keyThroughPercent % 2)
    }

    @Test
    fun theWashIsWhiteByDayAndBlackByNight() {
        val dark = 0xFF202020.toInt()
        val light = 0xFFE0E0E0.toInt()
        val white = 0xFFFFFFFF.toInt()
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE, keyThroughPercent = 60)
        val day = paper.copy(shape = shape)
        val dayWashed = paper.copy(shape = shape.copy(dimPercent = 60))
        // Dark text on light keys over a dark picture: a white wash helps.
        assertTrue(ThemeLegibility.keys(dayWashed, false, listOf(dark)) > ThemeLegibility.keys(day, false, listOf(dark)))
        // White text on dark keys over a light picture: a black wash helps.
        val side = paper.dark.copy(label = white, spaceLabel = white)
        val nightTheme = paper.copy(dark = side, shape = shape)
        val nightWashed = nightTheme.copy(shape = shape.copy(dimPercent = 60))
        assertTrue(
            ThemeLegibility.keys(nightWashed, true, listOf(light)) > ThemeLegibility.keys(nightTheme, true, listOf(light)),
        )
    }

    @Test
    fun aMidToneKeyStillGetsReadableText() {
        // Neither #111111 nor white reaches 4.5 on this grey.
        val grey = 0xFF797979.toInt()
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val spec = paper.copy(light = paper.light.copy(key = grey, label = grey, spaceLabel = grey))
        val fixed = ThemeLegibility.fix(spec, false, listOf(grey))
        assertTrue(ThemeLegibility.keys(fixed, false, listOf(grey)) >= threshold)
    }

    @Test
    fun aWeakSpaceHintDoesNotChangeTheLabel() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val spec = paper.copy(light = paper.light.copy(spaceLabel = 0xFFEEEEEE.toInt()))
        val fixed = ThemeLegibility.fix(spec, false, listOf(paper.light.background))
        assertEquals(paper.light.label, fixed.light.label)
        assertEquals(paper.light.label, fixed.light.spaceLabel)
    }
}
