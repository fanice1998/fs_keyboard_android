package com.fskeyboard.ime.ui

import com.fskeyboard.ime.settings.ThemeLegibilityCheck
import com.fskeyboard.ime.settings.ThemeSamples
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLayoutSpecTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    private fun shaped(change: (ThemeShape) -> ThemeShape): ThemeSpec = paper.copy(shape = change(paper.shape).clamped())

    private val newKeys = listOf(
        "keyLayout", "cornerKind", "keyGapXDp", "keyGapYDp", "tonePill", "capDepthDp", "keyShadowPercent", "keyGlossPercent",
    )

    @Test
    fun defaultsAreTheLookBeforeThisChange() {
        val s = paper.shape
        assertEquals(KeyLayout.SPLIT, s.keyLayout)
        assertEquals(CornerKind.ROUND, s.cornerKind)
        assertEquals(ThemeShape.GAP_UNSET, s.keyGapXDp)
        assertEquals(ThemeShape.GAP_UNSET, s.keyGapYDp)
        assertFalse(s.tonePill)
        assertEquals(5, s.capDepthDp)
        assertEquals(0, s.keyShadowPercent)
        assertEquals(0, s.keyGlossPercent)
    }

    @Test
    fun anOldSaveReadsAsTheSameTheme() {
        for (theme in listOf(KeyboardTheme.paper(), KeyboardTheme.ink())) {
            val spec = ThemeSpec.of(theme)
            val old = spec.encode().split('\n').filter { line -> newKeys.none { line.startsWith("$it=") } }
            assertEquals(spec.encode().split('\n').size - newKeys.size, old.size)
            assertEquals(spec, ThemeSpec.decode(old.joinToString("\n")))
        }
    }

    @Test
    fun newFieldsComeBackFromANewSave() {
        val spec = shaped {
            it.copy(
                keyLayout = KeyLayout.CAP,
                cornerKind = CornerKind.LEAF,
                keyGapXDp = 3,
                keyGapYDp = 9,
                tonePill = true,
                capDepthDp = 7,
                keyShadowPercent = 40,
                keyGlossPercent = 25,
                keyBorderStyle = KeyBorderStyle.FULL,
            )
        }
        assertEquals(spec, ThemeSpec.decode(spec.encode()))
    }

    @Test
    fun anUnknownLayoutFallsBack() {
        val decoded = ThemeSpec.decode("v=1\nkeyLayout=WAVY\ncornerKind=\nkeyGapXDp=abc")!!
        assertEquals(KeyLayout.SPLIT, decoded.shape.keyLayout)
        assertEquals(CornerKind.ROUND, decoded.shape.cornerKind)
        assertEquals(ThemeShape.GAP_UNSET, decoded.shape.keyGapXDp)
    }

    @Test
    fun valuesAreClamped() {
        val s = ThemeShape(
            keyGapXDp = 99,
            keyGapYDp = -7,
            capDepthDp = 40,
            keyShadowPercent = 500,
            keyGlossPercent = -3,
        ).clamped()
        assertEquals(14, s.keyGapXDp)
        assertEquals(ThemeShape.GAP_UNSET, s.keyGapYDp)
        assertEquals(9, s.capDepthDp)
        assertEquals(100, s.keyShadowPercent)
        assertEquals(0, s.keyGlossPercent)
        assertEquals(2, ThemeShape(capDepthDp = 0).clamped().capDepthDp)
    }

    @Test
    fun theBorderStyleIsKeptButOnlyDrawnForSplitAndJoined() {
        for (layout in KeyLayout.values()) {
            val spec = shaped { it.copy(keyLayout = layout, keyBorderStyle = KeyBorderStyle.FULL) }
            assertEquals(KeyBorderStyle.FULL, spec.shape.keyBorderStyle)
            val drawn = spec.resolved(false, null).borderStyle
            val expected = if (layout == KeyLayout.SPLIT || layout == KeyLayout.JOINED) KeyBorderStyle.FULL else KeyBorderStyle.NONE
            assertEquals("$layout", expected, drawn)
        }
    }

    @Test
    fun gridLinesAreAtLeastSevenTenthsOfADp() {
        val spec = shaped { it.copy(keyLayout = KeyLayout.GRID, keyBorderDp = 0.5f) }
        assertEquals(0.7f, spec.resolved(false, null).borderDp, 0.0001f)
        val thick = shaped { it.copy(keyLayout = KeyLayout.GRID, keyBorderDp = 2f) }
        assertEquals(2f, thick.resolved(false, null).borderDp, 0.0001f)
    }

    @Test
    fun capFacesAreOpaqueAndNightCapsAreDarker() {
        val spec = shaped { it.copy(keyLayout = KeyLayout.CAP, keyThroughPercent = 60) }
        val day = spec.resolved(false, null)
        assertEquals(0xFF, day.palette.key ushr 24)
        assertEquals(0xFF, day.palette.keyAction ushr 24)
        assertEquals(KeyLook.CAP_DARKEN_DAY, day.capDarken, 0f)
        assertEquals(KeyLook.CAP_DARKEN_NIGHT, spec.resolved(true, null).capDarken, 0f)
        assertEquals(5, day.capDepthDp)
    }

    @Test
    fun resolvedCarriesTheNewSettings() {
        val spec = shaped {
            it.copy(keyLayout = KeyLayout.JOINED, cornerKind = CornerKind.CUT, keyGapXDp = 2, tonePill = true, keyShadowPercent = 30)
        }
        val r = spec.resolved(false, null)
        assertEquals(KeyLayout.JOINED, r.layout)
        assertEquals(CornerKind.CUT, r.cornerKind)
        assertEquals(2, r.gapXDp)
        assertEquals(ThemeShape.GAP_UNSET, r.gapYDp)
        assertTrue(r.tonePill)
        assertEquals(30, r.shadowPercent)
    }

    // ---- clarity ----

    private val hardSamples = listOf(0xFF202020.toInt(), 0xFFE8E8E8.toInt())

    @Test
    fun bareKeysAreCheckedAgainstTheBackground() {
        // Black text on a dark background passes on a normal key but not when bare.
        val spec = shaped { it.copy(keyLayout = KeyLayout.BARE) }
        val dark = listOf(0xFF101010.toInt())
        val bare = spec.copy(light = spec.light.copy(label = 0xFF111111.toInt(), spaceLabel = 0xFF111111.toInt()))
        assertTrue(ThemeLegibility.keys(bare, false, dark) < ThemeLegibility.THRESHOLD)
    }

    @Test
    fun fixingMakesEveryLayoutPass() {
        val backgrounds = listOf(
            listOf(0xFF808080.toInt()),
            hardSamples,
            listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt()),
        )
        for (layout in KeyLayout.values()) {
            for (kind in listOf(BackgroundKind.SOLID, BackgroundKind.GRADIENT, BackgroundKind.IMAGE)) {
                for (night in listOf(false, true)) {
                    for (samples in backgrounds) {
                        val base = shaped { it.copy(keyLayout = layout, backgroundKind = kind, keyThroughPercent = 60) }
                        val light = base.light.copy(
                            background = samples.first(),
                            backgroundEnd = samples.last(),
                            label = 0xFF777777.toInt(),
                            spaceLabel = 0xFF777777.toInt(),
                        )
                        val spec = base.copy(light = light, dark = light)
                        val live = if (kind == BackgroundKind.IMAGE) samples else ThemeSamples.of(spec, night, null)
                        val fixed = ThemeLegibilityCheck.fix(spec, night, live, live)
                        val after = if (kind == BackgroundKind.IMAGE) live else ThemeSamples.of(fixed, night, null)
                        assertTrue(
                            "$layout $kind night=$night $samples",
                            ThemeLegibility.keys(fixed, night, after) >= ThemeLegibility.THRESHOLD,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun aBusyPictureIsWashedOutWhenTheTextColorIsNotEnough() {
        val spec = shaped { it.copy(keyLayout = KeyLayout.BARE, backgroundKind = BackgroundKind.IMAGE, dimPercent = 0) }
        val busy = listOf(0xFF303030.toInt(), 0xFFD0D0D0.toInt())
        assertTrue(ThemeLegibility.keys(spec, false, busy) < ThemeLegibility.THRESHOLD)
        val fixed = ThemeLegibility.fix(spec, false, busy)
        assertTrue(ThemeLegibility.keys(fixed, false, busy) >= ThemeLegibility.THRESHOLD)
        assertTrue(fixed.shape.dimPercent > 0)
        assertTrue(fixed.shape.dimPercent <= 80)
    }
}
