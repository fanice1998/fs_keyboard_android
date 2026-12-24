package com.fskeyboard.ime.ui

import com.fskeyboard.ime.settings.ThemeEdits
import com.fskeyboard.ime.settings.ThemeEditorRules
import com.fskeyboard.ime.settings.ThemeItem
import com.fskeyboard.ime.settings.ThemeSamples
import com.fskeyboard.ime.settings.ThemeSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundExtrasTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    // Old saves

    @Test
    fun anOldSaveReadsWithEveryNewValueAtItsDefault() {
        val old = ThemeSpecCodec.fields(paper).filterKeys {
            it !in setOf(
                "gradientAngle", "dailyImage", "pattern", "patternPercent", "patternSizeDp",
                "sidePaddingDp", "bottomPaddingDp", "l.patternColor", "d.patternColor",
            )
        }
        val read = ThemeSpecCodec.fromFields(old, paper)!!
        assertEquals(paper, read)
        assertEquals(GradientAngle.VERTICAL, read.shape.gradientAngle)
        assertFalse(read.shape.dailyImage)
        assertEquals(BackgroundPattern.NONE, read.shape.pattern)
        assertEquals(30, read.shape.patternPercent)
        assertEquals(16, read.shape.patternSizeDp)
        assertEquals(0, read.shape.sidePaddingDp)
        assertEquals(0, read.shape.bottomPaddingDp)
        assertEquals(read.light.defaultPattern, read.light.patternColor)
        assertEquals(read.dark.defaultPattern, read.dark.patternColor)
    }

    @Test
    fun newFieldsSurviveTheCodecAndAreClamped() {
        val spec = paper.copy(
            light = paper.light.copy(patternColor = 0xFF123456.toInt()),
            shape = paper.shape.copy(
                gradientAngle = GradientAngle.DIAGONAL,
                dailyImage = true,
                pattern = BackgroundPattern.SNOW,
                patternPercent = 55,
                patternSizeDp = 24,
                sidePaddingDp = 12,
                bottomPaddingDp = 30,
            ),
        )
        assertEquals(spec, ThemeSpec.decode(spec.encode()))
        val wild = paper.shape.copy(
            patternPercent = 900, patternSizeDp = 1, sidePaddingDp = 99, bottomPaddingDp = -4,
        ).clamped()
        assertEquals(100, wild.patternPercent)
        assertEquals(8, wild.patternSizeDp)
        assertEquals(24, wild.sidePaddingDp)
        assertEquals(0, wild.bottomPaddingDp)
        assertEquals(5, paper.shape.copy(patternPercent = 0).clamped().patternPercent)
        assertEquals(48, paper.shape.copy(patternSizeDp = 200).clamped().patternSizeDp)
        assertEquals(40, paper.shape.copy(bottomPaddingDp = 500).clamped().bottomPaddingDp)
    }

    @Test
    fun patternColorFollowsTheAccentUntilChosen() {
        val moved = ThemeEdits.withSide(paper, false) { it.copy(accent = 0xFF00AA00.toInt()) }
        assertEquals(0xFF00AA00.toInt(), moved.light.patternColor)
        val chosen = ThemeEdits.patternColor(paper, false, 0xFF010203.toInt())
        val after = ThemeEdits.withSide(chosen, false) { it.copy(accent = 0xFF00AA00.toInt()) }
        assertEquals(0xFF010203.toInt(), after.light.patternColor)
    }

    // Gradient

    @Test
    fun gradientLineFollowsTheAngle() {
        val v = GradientGeometry.line(GradientAngle.VERTICAL, 10f, 20f, 100f, 50f)
        assertEquals(GradientLine(0f, 20f, 0f, 70f), v)
        val h = GradientGeometry.line(GradientAngle.HORIZONTAL, 10f, 20f, 100f, 50f)
        assertEquals(GradientLine(10f, 0f, 110f, 0f), h)
        val d = GradientGeometry.line(GradientAngle.DIAGONAL, 10f, 20f, 100f, 50f)
        assertEquals(GradientLine(10f, 20f, 110f, 70f), d)
    }

    // Pattern

    @Test
    fun everyPatternTilesWithoutASeam() {
        for (pattern in BackgroundPattern.values()) {
            for (edge in listOf(8, 16, 24, 48, 53)) {
                // The pixel just past the right edge is the first column again.
                for (y in 0 until edge) {
                    assertEquals(
                        BackgroundPatterns.coverage(pattern, 0, y, edge),
                        BackgroundPatterns.coverage(pattern, edge, y, edge),
                        0.001f,
                    )
                }
                for (x in 0 until edge) {
                    assertEquals(
                        BackgroundPatterns.coverage(pattern, x, 0, edge),
                        BackgroundPatterns.coverage(pattern, x, edge, edge),
                        0.001f,
                    )
                }
            }
        }
    }

    @Test
    fun noPatternCoversNothingAndTheOthersCoverSomething() {
        assertEquals(0f, BackgroundPatterns.coverage(BackgroundPattern.NONE, 3, 3, 16), 0f)
        for (pattern in BackgroundPattern.values().filter { it != BackgroundPattern.NONE }) {
            val spec = PatternSpec(pattern, 0xFF336699.toInt(), 50, 24)
            val tile = BackgroundPatterns.tile(spec)
            assertEquals(24 * 24, tile.size)
            assertTrue(tile.any { (it ushr 24) > 0 })
            assertTrue(tile.any { (it ushr 24) == 0 })
            assertTrue(tile.all { (it and 0xFFFFFF) == 0x336699 })
            assertTrue(tile.all { (it ushr 24) <= BackgroundPatterns.alpha(50) })
        }
    }

    @Test
    fun strengthAndSizeAreMeasured() {
        assertTrue(BackgroundPatterns.alpha(100) > BackgroundPatterns.alpha(30))
        assertTrue(BackgroundPatterns.alpha(30) > BackgroundPatterns.alpha(5))
        assertEquals(32, BackgroundPatterns.edgePx(16, 2f))
        assertEquals(8, BackgroundPatterns.edgePx(1, 1f))
        assertEquals(PatternSpec.NONE, PatternSpec.of(paper.shape, paper.light, 2f))
        val on = PatternSpec.of(paper.shape.copy(pattern = BackgroundPattern.DOTS), paper.light, 2f)
        assertTrue(on.active)
        assertEquals(32, on.edgePx)
    }

    @Test
    fun samplesTakeThePatternMixIn() {
        val plain = ThemeSamples.of(paper, false, null)
        assertEquals(listOf(paper.light.background), plain)
        val dotted = ThemeEdits.pattern(paper, BackgroundPattern.DOTS)
        val samples = ThemeSamples.of(dotted, false, null)
        assertEquals(2, samples.size)
        assertEquals(paper.light.background, samples[0])
        assertNotEquals(paper.light.background, samples[1])
        assertEquals(
            BackgroundPatterns.blend(paper.light.background, paper.light.patternColor, 30),
            samples[1],
        )
    }

    @Test
    fun fixingPassesWithAStrongPattern() {
        var spec = ThemeEdits.pattern(paper, BackgroundPattern.STRIPES)
        spec = ThemeEdits.patternPercent(spec, 100)
        spec = ThemeEdits.patternColor(spec, false, 0xFF202020.toInt())
        val fixed = ThemeLegibility.fix(spec, false, ThemeSamples.of(spec, false, null))
        val samples = ThemeSamples.of(fixed, false, null)
        assertTrue(ThemeLegibility.keys(fixed, false, samples) >= ThemeLegibility.THRESHOLD)
        assertTrue(ThemeLegibility.candidates(fixed, false, samples) >= ThemeLegibility.THRESHOLD)
    }

    @Test
    fun aPatternLetsTheCandidateBarShowTheBackground() {
        val dotted = ThemeEdits.pattern(paper, BackgroundPattern.DOTS)
        assertEquals(0x00000000, dotted.candidateChrome(false).barFill)
        assertEquals(paper.light.candidateBar, paper.candidateChrome(false).barFill)
        val own = ThemeEdits.candidateBarOwn(dotted, true)
        assertEquals(own.light.candidateBar, own.candidateChrome(false).barFill)
    }

    @Test
    fun patternRowsAppearOnlyWithAPattern() {
        assertEquals(
            listOf(ThemeItem.PATTERN_KIND),
            ThemeEditorRules.items(ThemeSection.BACKGROUND_PATTERN, paper.shape),
        )
        val on = ThemeEditorRules.items(
            ThemeSection.BACKGROUND_PATTERN,
            paper.shape.copy(pattern = BackgroundPattern.GRID),
        )
        assertTrue(
            on.containsAll(listOf(ThemeItem.PATTERN_COLOR, ThemeItem.PATTERN_PERCENT, ThemeItem.PATTERN_SIZE)),
        )
    }

    @Test
    fun angleAndDailyRowsShowOnlyForTheirKind() {
        val gradient = ThemeEditorRules.items(
            ThemeSection.BACKGROUND_IMAGE,
            paper.shape.copy(backgroundKind = BackgroundKind.GRADIENT),
        )
        assertTrue(gradient.contains(ThemeItem.GRADIENT_ANGLE))
        assertFalse(gradient.contains(ThemeItem.DAILY_IMAGE))
        val image = ThemeEditorRules.items(
            ThemeSection.BACKGROUND_IMAGE,
            paper.shape.copy(backgroundKind = BackgroundKind.IMAGE),
        )
        assertTrue(image.contains(ThemeItem.DAILY_IMAGE))
        assertFalse(image.contains(ThemeItem.GRADIENT_ANGLE))
        val solid = ThemeEditorRules.items(ThemeSection.BACKGROUND_IMAGE, paper.shape)
        assertFalse(solid.contains(ThemeItem.GRADIENT_ANGLE) || solid.contains(ThemeItem.DAILY_IMAGE))
    }

    // Spacing

    @Test
    fun sideSpaceIsNotUsedInLandscape() {
        assertEquals(24, BackgroundSpacing.sidePx(12, 2f, landscape = false))
        assertEquals(0, BackgroundSpacing.sidePx(12, 2f, landscape = true))
        assertEquals(48, BackgroundSpacing.sidePx(99, 2f, landscape = false))
        assertEquals(80, BackgroundSpacing.bottomPx(40, 2f))
        assertEquals(0, BackgroundSpacing.bottomPx(-3, 2f))
    }

    @Test
    fun aFingerOnTheBlankStillHitsTheNearestKey() {
        val width = 1000f
        val first = BackgroundSpacing.hitSpan(40f, 140f, isFirst = true, isLast = false, sidePx = 40, viewWidth = width)
        assertEquals(0f, first.first, 0f)
        assertEquals(140f, first.second, 0f)
        val last = BackgroundSpacing.hitSpan(860f, 960f, isFirst = false, isLast = true, sidePx = 40, viewWidth = width)
        assertEquals(860f, last.first, 0f)
        assertEquals(1000f, last.second, 0f)
        val middle = BackgroundSpacing.hitSpan(400f, 500f, isFirst = false, isLast = false, sidePx = 40, viewWidth = width)
        assertEquals(400f to 500f, middle)
        // Without side space nothing moves.
        assertEquals(3f to 100f, BackgroundSpacing.hitSpan(3f, 100f, true, false, 0, width))
    }

    @Test
    fun spacingRowsAreInTheSpacingSection() {
        val items = ThemeEditorRules.items(ThemeSection.BACKGROUND_SPACING, paper.shape)
        assertTrue(items.containsAll(listOf(ThemeItem.ROW_HEIGHT, ThemeItem.SIDE_PADDING, ThemeItem.BOTTOM_PADDING)))
        val spec = ThemeEdits.bottomPadding(ThemeEdits.sidePadding(paper, 10), 20)
        assertEquals(10, spec.shape.sidePaddingDp)
        assertEquals(20, spec.shape.bottomPaddingDp)
        assertEquals(10, spec.resolved(false, null).sidePaddingDp)
        assertEquals(20, spec.resolved(false, null).bottomPaddingDp)
    }

    // Daily picture

    private val DAY = 86_400_000L

    @Test
    fun dayNumberFollowsTheLocalCalendar() {
        // 2026-01-01 00:30 UTC is still 2025-12-31 in UTC-5.
        val utc = 1_767_227_400_000L
        val newYearUtc = DailyImage.dayNumber(utc, 0L)
        assertEquals(newYearUtc - 1, DailyImage.dayNumber(utc, -5 * 3_600_000L))
        assertEquals(newYearUtc, DailyImage.dayNumber(utc, 8 * 3_600_000L))
        assertEquals(newYearUtc + 1, DailyImage.dayNumber(utc + 23 * 3_600_000L, 8 * 3_600_000L))
        // Before 1970 the day is negative and still counts down.
        assertEquals(-1L, DailyImage.dayNumber(-1L, 0L))
        assertEquals(0L, DailyImage.dayNumber(0L, 0L))
        assertEquals(1L, DailyImage.dayNumber(DAY, 0L))
    }

    @Test
    fun theSceneWalksThroughAllFiveAcrossTheYearEnd() {
        val seen = (0L until 5L).map { DailyImage.sceneOf(20_000L + it) }
        assertEquals(PRESET_IMAGE_IDS.toSet(), seen.toSet())
        assertEquals(5, seen.distinct().size)
        // A year end is only one more day.
        val dec31 = DailyImage.dayNumber(1_767_139_200_000L, 0L)
        assertEquals(DailyImage.sceneOf(dec31 + 1), PRESET_IMAGE_IDS[(Math.floorMod(dec31 + 1, 5L)).toInt()])
        assertNotEquals(DailyImage.sceneOf(dec31), DailyImage.sceneOf(dec31 + 1))
        assertNotNull(DailyImage.sceneOf(-3L))
        assertEquals(DailyImage.sceneOf(-5L), DailyImage.sceneOf(0L))
    }

    @Test
    fun aClockTurnedBackKeepsTheLatestDay() {
        assertEquals(100L, DailyImage.effectiveDay(100L, null))
        assertEquals(100L, DailyImage.effectiveDay(100L, 90L))
        assertEquals(101L, DailyImage.effectiveDay(100L, 101L))
        // A clock that was years ahead and is right again does not freeze the picture.
        assertEquals(100L, DailyImage.effectiveDay(100L, 1_900L))
    }

    @Test
    fun onlyBundledPicturesOfAThemeThatAsksAreSwapped() {
        val snow = ThemePresets.apply(paper, "snow")
        // Off by default: nothing changes.
        assertFalse(DailyImage.applies(snow))
        assertEquals(snow, DailyImage.apply(snow, 3L))
        val daily = ThemeEdits.dailyImage(snow, true)
        assertTrue(DailyImage.applies(daily))
        val swapped = DailyImage.apply(daily, 3L)
        assertEquals(DailyImage.sceneOf(3L), swapped.lightImage.presetId)
        assertEquals(DailyImage.sceneOf(3L), swapped.darkImage.presetId)
        // Key colors are not touched.
        assertEquals(daily.light, swapped.light)
        assertEquals(daily.dark, swapped.dark)
        // The user's own photo is left alone.
        val own = daily.copy(lightImage = ThemeImage(), darkImage = ThemeImage())
        assertFalse(DailyImage.applies(own))
        assertEquals(own, DailyImage.apply(own, 3L))
        // Not an image background: nothing to swap.
        assertFalse(DailyImage.applies(paper.copy(shape = paper.shape.copy(dailyImage = true))))
    }

    @Test
    fun theWashRisesOnlyAsFarAsNeededAndOnlyInTheCopy() {
        val daily = ThemeEdits.dailyImage(ThemePresets.apply(paper, "snow"), true)
        for (day in 0L until 10L) {
            val swapped = DailyImage.apply(daily, day)
            assertTrue(swapped.shape.dimPercent >= daily.shape.dimPercent)
            assertTrue(swapped.shape.dimPercent <= 80)
            for (night in listOf(false, true)) {
                val samples = DailyImage.sceneSamples(swapped, night)
                if (swapped.shape.dimPercent < 80) {
                    assertTrue(ThemeLegibility.keys(swapped, night, samples) >= ThemeLegibility.THRESHOLD)
                    assertTrue(ThemeLegibility.candidates(swapped, night, samples) >= ThemeLegibility.THRESHOLD)
                }
            }
        }
        // The saved theme keeps its own value.
        assertEquals(0, daily.shape.dimPercent)
    }
}
