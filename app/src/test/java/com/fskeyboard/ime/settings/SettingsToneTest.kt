package com.fskeyboard.ime.settings

import com.fskeyboard.ime.ui.BuiltinThemes
import com.fskeyboard.ime.ui.ColorSet
import com.fskeyboard.ime.ui.ColorSets
import com.fskeyboard.ime.ui.ThemeGenerator
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.contrastRatio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The settings can be read in the colors of any theme, whatever part of the photo is behind the text. */
class SettingsToneTest {
    private fun themes(): List<ThemeSpec> {
        val paper = BuiltinThemes.all().first()
        val random = Random(7)
        return BuiltinThemes.all() + ColorSet.values().map { ColorSets.apply(paper, it) } +
            List(200) { ThemeGenerator.random(paper, random) }
    }

    private fun least(color: Int, backs: List<Int>): Double = backs.minOf { contrastRatio(color, it) }

    @Test
    fun everyTextReadsInEveryTheme() {
        for (spec in themes()) for (night in listOf(false, true)) {
            val tone = SettingsTone.of(spec, night)
            val photo = SettingsTone.photoRange(night, tone.photoDark, tone.photoLight)
            val card = photo.map { SettingsTone.over(tone.glass, it) }
            val tonal = card.map { SettingsTone.over(tone.tonal, it) }
            assertTrue("text", least(tone.text, tone.backs()) >= 7.0)
            assertTrue("soft", least(tone.soft, tone.backs()) >= 4.5)
            assertTrue("accent", least(tone.accent, card) >= 4.5)
            assertTrue("danger", least(tone.danger, card) >= 4.5)
            assertTrue("on tonal", least(tone.onTonal, tonal) >= 4.5)
            assertTrue("on accent", contrastRatio(tone.onAccent, tone.accent) >= 4.5)
            assertTrue("switch", least(tone.switchOff, card) >= 3.0)
        }
    }

    /** A theme can be black by day or white at night. The settings follow the phone, not the theme. */
    @Test
    fun dayStaysLightAndNightStaysDark() {
        val paper = BuiltinThemes.all().first()
        val upsideDown = paper.copy(light = paper.dark, dark = paper.light)
        for (spec in themes() + upsideDown) {
            val day = SettingsTone.of(spec, night = false)
            val night = SettingsTone.of(spec, night = true)
            assertTrue(contrastRatio(day.page, 0xFF000000.toInt()) > contrastRatio(day.page, 0xFFFFFFFF.toInt()))
            assertTrue(contrastRatio(night.page, 0xFFFFFFFF.toInt()) > contrastRatio(night.page, 0xFF000000.toInt()))
        }
    }

    @Test
    fun everySetLooksDifferent() {
        val paper = BuiltinThemes.all().first()
        for (night in listOf(false, true)) {
            val tones = ColorSet.values().map { SettingsTone.of(ColorSets.apply(paper, it), night) }
            assertEquals(tones.size, tones.map { it.page }.toSet().size)
            assertEquals(tones.size, tones.map { it.accent }.toSet().size)
        }
    }
}
