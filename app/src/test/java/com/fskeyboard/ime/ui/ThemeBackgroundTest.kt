package com.fskeyboard.ime.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeBackgroundTest {
    private val sizes = listOf(
        2048 to 1536, 1536 to 2048, 1000 to 1000, 4000 to 300, 300 to 4000, 1080 to 1500, 2400 to 700,
    )
    private val views = listOf(1080 to 900, 2400 to 800, 500 to 2000, 1 to 1, 1080 to 1500)

    @Test
    fun theCropAlwaysStaysInsideThePictureAndKeepsTheViewShape() {
        for ((sw, sh) in sizes) for ((vw, vh) in views) {
            for (x in listOf(0, 1, 50, 99, 100, -20, 400)) for (y in listOf(0, 50, 100, -5, 250)) {
                for (zoom in listOf(1f, 1.5f, 3f, 0.2f, 9f, Float.NaN)) {
                    val crop = coverCrop(sw, sh, vw, vh, ImagePosition(x, y, zoom))!!
                    val eps = 0.01f
                    assertTrue(crop.left >= -eps && crop.top >= -eps)
                    assertTrue(crop.left + crop.width <= sw + eps)
                    assertTrue(crop.top + crop.height <= sh + eps)
                    assertTrue(crop.width > 0f && crop.height > 0f)
                    // The crop has the view's shape, so scaling it to the view leaves no gap.
                    assertEquals(vw.toFloat() / vh, crop.width / crop.height, vw.toFloat() / vh * 0.001f)
                }
            }
        }
    }

    @Test
    fun theCropCoversAtOneAndShrinksWithZoom() {
        val one = coverCrop(2048, 1536, 1080, 1500, ImagePosition())!!
        assertEquals(1536f, one.height, 0.01f)
        val three = coverCrop(2048, 1536, 1080, 1500, ImagePosition(zoom = 3f))!!
        assertEquals(one.width / 3f, three.width, 0.01f)
        assertEquals(one.height / 3f, three.height, 0.01f)
    }

    @Test
    fun positionSplitsTheLeftoverByPercent() {
        val left = coverCrop(2048, 1536, 1080, 1500, ImagePosition(x = 0, y = 0))!!
        val mid = coverCrop(2048, 1536, 1080, 1500, ImagePosition(x = 50, y = 50))!!
        val right = coverCrop(2048, 1536, 1080, 1500, ImagePosition(x = 100, y = 100))!!
        assertEquals(0f, left.left, 0.01f)
        assertEquals(2048f - right.width, right.left, 0.01f)
        assertEquals((left.left + right.left) / 2f, mid.left, 0.01f)
        // The picture is taller than the view only by a sliver, but zoom makes room.
        val zoomed = coverCrop(2048, 1536, 1080, 1500, ImagePosition(y = 25, zoom = 2f))!!
        assertEquals((1536f - zoomed.height) * 0.25f, zoomed.top, 0.01f)
    }

    @Test
    fun emptySizesGiveNoCrop() {
        assertNull(coverCrop(0, 10, 10, 10, ImagePosition()))
        assertNull(coverCrop(10, 10, 10, 0, ImagePosition()))
    }

    @Test
    fun presetDefaultsFollowTheTable() {
        val snow = ThemeImage.preset("snow")
        assertEquals("preset:snow", snow.image)
        assertEquals(ImagePosition(x = 22, y = 50, zoom = 1f), snow.portrait)
        assertEquals(ImagePosition(x = 50, y = 38, zoom = 1f), snow.landscape)
        assertEquals(34, ThemeImage.preset("coast").portrait.x)
        assertEquals(40, ThemeImage.preset("coast").landscape.y)
        assertEquals(30, ThemeImage.preset("cloudsea").portrait.x)
        assertEquals(46, ThemeImage.preset("cloudsea").landscape.y)
        assertEquals(64, ThemeImage.preset("tea").portrait.x)
        assertEquals(34, ThemeImage.preset("tea").landscape.y)
        assertEquals(50, ThemeImage.preset("bokeh").portrait.x)
        assertEquals(46, ThemeImage.preset("bokeh").landscape.y)
        assertEquals("snow", snow.presetId)
        assertNull(ThemeImage().presetId)
        assertNull(ThemeImage("preset:nope").presetId)
        assertEquals(IMAGE_OWN, ThemeImage.cleanImage("preset:nope"))
    }

    @Test
    fun everyPresetHasBothColorSetsAndBothPictures() {
        val assets = File("src/main/assets")
        assertEquals(5, PRESET_IMAGE_IDS.size)
        for (id in PRESET_IMAGE_IDS) for (night in listOf(false, true)) {
            assertNotNull(ThemePresets.colors(id, night))
            assertTrue("$id $night", File(assets, presetAssetPath(id, night)).isFile)
        }
        assertEquals("themes/snow-day.webp", presetAssetPath("snow", false))
        assertEquals("themes/tea-night.webp", presetAssetPath("tea", true))
    }

    @Test
    fun choosingAPresetSwapsColorsAndGlassLook() {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        val spec = ThemePresets.apply(base, "snow")
        assertEquals(0xFFE4ECF4.toInt(), spec.light.background)
        assertEquals(0xFF0A1024.toInt(), spec.dark.backgroundEnd)
        assertEquals(spec.light.key, spec.light.candidateUnselected)
        assertEquals(spec.light.label, spec.light.candidateText)
        assertEquals(spec.light.background, spec.light.candidateBar)
        assertEquals(spec.light.hint, spec.light.spaceLabel)
        assertEquals(spec.light.key, spec.light.keyPreview)
        assertEquals(pressedFill(spec.light.key), spec.light.keyPressed)
        assertEquals(base.light.text, spec.light.text)
        assertEquals(BackgroundKind.IMAGE, spec.shape.backgroundKind)
        assertEquals(26, spec.shape.keyThroughPercent)
        assertEquals(14, spec.shape.candidateThroughPercent)
        assertEquals(KeyBorderStyle.FULL, spec.shape.keyBorderStyle)
        assertEquals(1f, spec.shape.keyBorderDp, 0f)
        assertEquals(12, spec.shape.keyCornerDp)
        assertEquals(ThemeImage.preset("snow"), spec.lightImage)
        assertEquals(spec, ThemeSpec.decode(spec.encode()))
        assertEquals(base, ThemePresets.apply(base, "missing"))
        // The ink theme carries its own bar color. The picture still runs through the bar.
        val ink = ThemePresets.apply(ThemeSpec.of(KeyboardTheme.ink()), "snow")
        assertEquals(0, ink.candidateChrome(false).barFill)
    }

    @Test
    fun keyThroughLowersOnlyTheFillAlpha() {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        val spec = base.copy(shape = base.shape.copy(keyThroughPercent = 40))
        val resolved = spec.resolved(false, null)
        assertEquals(153, resolved.palette.key ushr 24)
        assertEquals(153, resolved.palette.keyAction ushr 24)
        assertEquals(153, resolved.palette.keyPressed ushr 24)
        assertEquals(0xFF, resolved.labelColor ushr 24)
        assertEquals(0xFF, resolved.borderColor ushr 24)
        assertEquals(base.light.key and 0xFFFFFF, resolved.palette.key and 0xFFFFFF)
        assertEquals(0xFF, base.resolved(false, null).palette.key ushr 24)
    }

    @Test
    fun candidateThroughLowersOnlyTheUnselectedFill() {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        val spec = base.copy(shape = base.shape.copy(candidateThroughPercent = 20))
        val chrome = spec.candidateChrome(false)
        assertEquals(204, chrome.unselected ushr 24)
        assertEquals(0xFF, chrome.selected ushr 24)
        assertEquals(0xFF, chrome.text ushr 24)
    }

    @Test
    fun theBarIsClearOnlyOverAPictureWithoutAnOwnColor() {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        assertEquals(base.light.candidateBar, base.candidateChrome(false).barFill)
        val image = base.copy(shape = base.shape.copy(backgroundKind = BackgroundKind.IMAGE))
        assertEquals(0, image.candidateChrome(false).barFill)
        val own = image.copy(shape = image.shape.copy(candidateBarOwn = true))
        assertEquals(base.light.candidateBar, own.candidateChrome(false).barFill)
    }

    @Test
    fun panelsAreClearOverAPictureEvenWithPaperColors() {
        val base = ThemeSpec.of(KeyboardTheme.paper())
        assertEquals(PanelColors.stock(false), base.panelColors(false))
        val image = base.copy(shape = base.shape.copy(backgroundKind = BackgroundKind.IMAGE))
        val colors = image.panelColors(false)
        assertEquals(0, colors.emojiBackground)
        assertEquals(0, colors.surface)
        assertEquals(base.light.label, colors.text)
    }

    @Test
    fun ownPhotoFilesFollowTheSideAndShareTheOldFile() {
        val dir = File("photos")
        fun pick(night: Boolean, vararg present: String): String =
            ownImageFile(dir, night) { file -> file.name in present }.name
        assertEquals("background-light.webp", pick(false, "background-light.webp", "background-dark.webp"))
        assertEquals("background-dark.webp", pick(true, "background-light.webp", "background-dark.webp"))
        // One side only: the other side shares it.
        assertEquals("background-light.webp", pick(true, "background-light.webp"))
        assertEquals("background-dark.webp", pick(false, "background-dark.webp"))
        // The old single photo is shared by both sides.
        assertEquals("background.webp", pick(false, "background.webp"))
        assertEquals("background.webp", pick(true, "background.webp"))
        // Nothing on disk: the shared name, which the caller finds missing.
        assertEquals("background.webp", pick(false))
    }

    @Test
    fun aMissingPhotoFallsBackWithoutACrash() {
        val dir = File("photos")
        val none: (File) -> Boolean = { false }
        assertFalse(imageAvailable(ThemeImage(), dir, false, none))
        assertFalse(imageAvailable(ThemeImage(), null, false, none))
        assertTrue(imageAvailable(ThemeImage.preset("tea"), dir, false, none))
        assertTrue(imageAvailable(ThemeImage(), dir, true) { it.name == "background.webp" })
        // An unknown preset is not drawable and does not read as a preset.
        assertFalse(imageAvailable(ThemeImage("preset:gone"), dir, false, none))
    }

    @Test
    fun positionsSurviveTheStoredForm() {
        val spec = ThemeSpec.of(KeyboardTheme.paper()).copy(
            lightImage = ThemeImage("preset:coast", ImagePosition(10, 90, 2.5f), ImagePosition(70, 5, 1.25f)),
            darkImage = ThemeImage("own", ImagePosition(0, 100, 3f), ImagePosition(50, 50, 1f)),
        )
        assertEquals(spec, ThemeSpec.decode(spec.encode()))
        val bad = ThemeSpec.decode("v=1\nl.image=preset:zzz\nl.portrait=abc\nd.landscape=500,-4,99")!!
        assertEquals(IMAGE_OWN, bad.lightImage.image)
        assertEquals(ImagePosition(), bad.lightImage.portrait)
        assertEquals(ImagePosition(100, 0, 3f), bad.darkImage.landscape)
    }

    @Test
    fun boxBlurKeepsFlatColorAndSpreadsAnEdge() {
        val flat = IntArray(6 * 5) { 0xFF336699.toInt() }
        boxBlur(flat, 6, 5, 2)
        assertTrue(flat.all { it == 0xFF336699.toInt() })
        val edge = IntArray(8) { if (it < 4) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        boxBlur(edge, 8, 1, 1)
        assertEquals(0xFF000000.toInt(), edge[0])
        assertEquals(0xFFFFFFFF.toInt(), edge[7])
        val middle = edge[3] and 0xFF
        assertTrue(middle in 1..254)
        assertTrue((edge[4] and 0xFF) > middle)
        boxBlur(edge, 8, 1, 0)
    }

    @Test
    fun washAlphasFollowTheSpec() {
        assertEquals(216, systemBarWashAlpha(false))
        assertEquals(175, systemBarWashAlpha(true))
        assertEquals(0, dimAlpha(0))
        assertEquals(204, dimAlpha(80))
        assertEquals(204, dimAlpha(500))
    }
}
