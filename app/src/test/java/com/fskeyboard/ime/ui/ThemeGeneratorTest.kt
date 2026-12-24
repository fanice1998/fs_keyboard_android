package com.fskeyboard.ime.ui

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeGeneratorTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    private fun assertLegible(spec: ThemeSpec, note: String) {
        for (night in listOf(false, true)) {
            val side = spec.side(night)
            val samples = if (spec.shape.backgroundKind == BackgroundKind.GRADIENT) {
                listOf(side.background, side.backgroundEnd)
            } else {
                listOf(side.background)
            }
            assertTrue("$note keys night=$night", ThemeLegibility.keys(spec, night, samples) >= ThemeLegibility.THRESHOLD)
            assertTrue("$note candidates night=$night", ThemeLegibility.candidates(spec, night, samples) >= ThemeLegibility.THRESHOLD)
        }
    }

    @Test
    fun hslMatchesKnownColors() {
        assertEquals(0xFFFF0000.toInt(), ThemeGenerator.hsl(0f, 1f, 0.5f))
        assertEquals(0xFF00FF00.toInt(), ThemeGenerator.hsl(120f, 1f, 0.5f))
        assertEquals(0xFF0000FF.toInt(), ThemeGenerator.hsl(240f, 1f, 0.5f))
        assertEquals(0xFFFFFFFF.toInt(), ThemeGenerator.hsl(10f, 0.5f, 1f))
        assertEquals(0xFF000000.toInt(), ThemeGenerator.hsl(10f, 0.5f, 0f))
        assertEquals(0xFF808080.toInt(), ThemeGenerator.hsl(10f, 0f, 0.5f))
    }

    @Test
    fun hslOfFindsTheHue() {
        assertEquals(0f, ThemeGenerator.hslOf(0xFFFF0000.toInt())[0], 0.5f)
        assertEquals(120f, ThemeGenerator.hslOf(0xFF00FF00.toInt())[0], 0.5f)
        assertEquals(240f, ThemeGenerator.hslOf(0xFF0000FF.toInt())[0], 0.5f)
        assertEquals(0f, ThemeGenerator.hslOf(0xFF808080.toInt())[1], 0.001f)
    }

    @Test
    fun anyColorMakesAThemeThatReadsOnBothSides() {
        val random = Random(20260101)
        repeat(3000) { i ->
            val color = 0xFF000000.toInt() or random.nextInt(0x1000000)
            val spec = ThemeGenerator.fromColor(paper, color)
            assertLegible(spec, "color #${Integer.toHexString(color)} (#$i)")
        }
    }

    @Test
    fun theExtremeColorsRead() {
        for (color in listOf(0xFF000000, 0xFFFFFFFF, 0xFF808080, 0xFFFF0000, 0xFF00FF00, 0xFF0000FF, 0xFFFFFF00, 0xFF00FFFF)) {
            assertLegible(ThemeGenerator.fromColor(paper, color.toInt()), "#${java.lang.Long.toHexString(color)}")
        }
    }

    @Test
    fun theHueDecidesTheColors() {
        val red = ThemeGenerator.fromColor(paper, 0xFFD03030.toInt())
        val blue = ThemeGenerator.fromColor(paper, 0xFF3030D0.toInt())
        assertNotEquals(red.light.background, blue.light.background)
        assertNotEquals(red.dark.key, blue.dark.key)
        // The shape is not touched.
        assertEquals(paper.shape, red.shape)
        // Light stays light and dark stays dark whatever color was picked.
        assertTrue(luminance(red.light.background) > 0.5)
        assertTrue(luminance(red.dark.background) < 0.2)
    }

    @Test
    fun aQuickColorKeepsEveryOwnColorOnTheKeyItFollows() {
        val spec = ThemeGenerator.fromColor(paper, 0xFF2E8B57.toInt())
        assertEquals(spec.light.key, spec.light.toneKey)
        assertEquals(spec.dark.keyAction, spec.dark.enterKey)
        assertEquals(spec.light.label, spec.light.actionLabel)
    }

    @Test
    fun randomThemesReadOnBothSides() {
        val random = Random(77)
        repeat(1000) { i ->
            val spec = ThemeGenerator.random(paper, random)
            assertLegible(spec, "random #$i")
            assertTrue(spec.shape.backgroundKind != BackgroundKind.IMAGE)
        }
    }

    @Test
    fun randomThemesVary() {
        val random = Random(5)
        val specs = (0 until 30).map { ThemeGenerator.random(paper, random) }
        assertTrue(specs.map { it.light.background }.toSet().size > 10)
        assertTrue(specs.map { it.shape.keyLayout }.toSet().size > 1)
        assertTrue(specs.map { it.shape.labelFont }.toSet().size > 1)
    }

    @Test
    fun randomIsTheSameForTheSameSeed() {
        assertEquals(ThemeGenerator.random(paper, Random(9)), ThemeGenerator.random(paper, Random(9)))
    }

    @Test
    fun randomLeavesThePhotoAndThePicturesAlone() {
        val image = ThemePresets.apply(paper, "snow")
        val spec = ThemeGenerator.random(image, Random(3))
        assertEquals(image.lightImage, spec.lightImage)
        assertEquals(image.shape.idleTools, spec.shape.idleTools)
    }

    @Test
    fun mirrorCopiesOneSideToTheOther() {
        val ink = ThemeSpec.of(KeyboardTheme.ink())
        val lightToDark = ThemeGenerator.mirror(ink, fromNight = false)
        assertEquals(ink.light.background, lightToDark.dark.background)
        assertEquals(ink.light.label, lightToDark.dark.label)
        assertEquals(ink.light, lightToDark.light)
        val darkToLight = ThemeGenerator.mirror(ink, fromNight = true)
        assertEquals(ink.dark.key, darkToLight.light.key)
        assertEquals(ink.dark, darkToLight.dark)
        assertLegible(lightToDark, "light to dark")
        assertLegible(darkToLight, "dark to light")
    }

    @Test
    fun pictureColorOfNothingIsNull() {
        assertNull(ThemeGenerator.pictureColor(IntArray(0)))
    }

    @Test
    fun pictureColorIsTheAverageOfAColorfulPicture() {
        val red = 0xFFC83232.toInt()
        val got = ThemeGenerator.pictureColor(IntArray(100) { red })!!
        assertEquals(red, got)
    }

    @Test
    fun aGrayPictureTakesItsMostVividGroup() {
        val gray = 0xFF808080.toInt()
        val teal = 0xFF1FA39A.toInt()
        val pixels = IntArray(1000) { if (it < 40) teal else gray }
        val got = ThemeGenerator.pictureColor(pixels)!!
        val hsl = ThemeGenerator.hslOf(got)
        assertTrue("hue ${hsl[0]}", hsl[0] in 160f..190f)
        assertTrue(hsl[1] > 0.3f)
    }

    @Test
    fun aPurelyGrayPictureStillGivesAColor() {
        val got = ThemeGenerator.pictureColor(IntArray(50) { 0xFF777777.toInt() })
        assertEquals(0xFF777777.toInt(), got)
    }
}
