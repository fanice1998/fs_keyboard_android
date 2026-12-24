package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyTextTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    @Test
    fun systemFontHasNoFile() {
        val pick = KeyText.pick(LabelFont.SANS, 700)
        assertNull(pick.file)
        assertFalse(pick.fakeBold)
        assertEquals(700, pick.weight)
    }

    @Test
    fun fontTakesTheNearestWeight() {
        assertEquals("keys_round_500", KeyText.pick(LabelFont.ROUND, 500).file)
        assertEquals("keys_soft_400", KeyText.pick(LabelFont.SOFT, 500).file)
        assertEquals("keys_kai_400", KeyText.pick(LabelFont.KAI, 500).file)
        assertEquals("keys_serif_700", KeyText.pick(LabelFont.SERIF, 700).file)
    }

    @Test
    fun boldIsFakedOnlyWhenTheFontHasNoBoldFile() {
        assertTrue(KeyText.pick(LabelFont.SOFT, 700).fakeBold)
        assertFalse(KeyText.pick(LabelFont.KAI, 700).fakeBold)
        assertFalse(KeyText.pick(LabelFont.SOFT, 400).fakeBold)
    }

    @Test
    fun storedWeightsSnapToTheThree() {
        assertEquals(400, KeyText.weightOf(0))
        assertEquals(500, KeyText.weightOf(520))
        assertEquals(700, KeyText.weightOf(900))
    }

    @Test
    fun missingGlyphsFallBackToTheSystemFont() {
        assertFalse(KeyText.fontCovers(LabelFont.ROUND, "⇪"))
        assertTrue(KeyText.fontCovers(LabelFont.ROUND, "⇧"))
        assertFalse(KeyText.fontCovers(LabelFont.SOFT, "⇧"))
        assertFalse(KeyText.fontCovers(LabelFont.SOFT, "空␣"))
        assertTrue(KeyText.fontCovers(LabelFont.SOFT, "ㄅ"))
        assertTrue(KeyText.fontCovers(LabelFont.SANS, "⇪"))
    }

    @Test
    fun sizesAreClamped() {
        val shape = ThemeShape(labelSp = 99, toneSp = 3, iconDp = 99).clamped()
        assertEquals(28, shape.labelSp)
        assertEquals(18, shape.toneSp)
        assertEquals(26, shape.iconDp)
        assertEquals(14, ThemeShape(labelSp = 1).clamped().labelSp)
        assertEquals(KeyText.TONE_UNSET, ThemeShape(toneSp = -5).clamped().toneSp)
        assertEquals(KeyText.ICON_UNSET, ThemeShape(iconDp = -5).clamped().iconDp)
    }

    @Test
    fun defaultSizeKeepsEveryStockSize() {
        assertEquals(11f, KeyText.scaled(11f, 20), 0.001f)
        assertEquals(20f, KeyText.scaled(20f, 20), 0.001f)
        assertEquals(28f, KeyText.scaled(20f, 28), 0.001f)
    }

    @Test
    fun aBigTextShrinksToFitTheFace() {
        val fitted = KeyText.fit(
            size = 56f, textWidth = 112f, glyphHeight = 70f,
            faceW = 60f, faceH = 100f, sideMargin = 4f, align = LabelAlign.CENTER,
        )
        // 52 px of width for 112 px of text at 56 px.
        assertEquals(26f, fitted, 0.01f)
    }

    @Test
    fun aTextThatFitsKeepsItsSize() {
        val fitted = KeyText.fit(
            size = 40f, textWidth = 40f, glyphHeight = 48f,
            faceW = 100f, faceH = 100f, sideMargin = 4f, align = LabelAlign.CENTER,
        )
        assertEquals(40f, fitted, 0.001f)
    }

    @Test
    fun heightAlsoLimitsTheSize() {
        val fitted = KeyText.fit(
            size = 40f, textWidth = 30f, glyphHeight = 60f,
            faceW = 100f, faceH = 40f, sideMargin = 4f, align = LabelAlign.CENTER,
        )
        assertEquals(40f * 32f / 60f, fitted, 0.01f)
    }

    @Test
    fun aWideCenteredTextStaysOutOfTheCornerHint() {
        val clear = KeyText.fit(
            size = 40f, textWidth = 50f, glyphHeight = 48f,
            faceW = 60f, faceH = 100f, sideMargin = 4f, align = LabelAlign.CENTER,
        )
        val withHint = KeyText.fit(
            size = 40f, textWidth = 50f, glyphHeight = 48f,
            faceW = 60f, faceH = 100f, sideMargin = 4f, align = LabelAlign.CENTER,
            hintW = 12f, hintBottom = 30f,
        )
        assertEquals(40f, clear, 0.001f)
        // 100 - 2 * 30 = 40 px of height is left clear of the hint, for 48 px of glyph.
        assertEquals(40f * 40f / 48f, withHint, 0.01f)
    }

    @Test
    fun leftTextLeavesRoomForTheHint() {
        val fitted = KeyText.fit(
            size = 20f, textWidth = 100f, glyphHeight = 24f,
            faceW = 60f, faceH = 60f, sideMargin = 2f, align = LabelAlign.TOP_LEFT,
            hintW = 10f, hintBottom = 14f, leftPad = 5f,
        )
        // 60 - 5 left - 10 hint - 2 margin = 43 px.
        assertEquals(20f * 43f / 100f, fitted, 0.01f)
    }

    @Test
    fun fitNeverGrowsAndNeverVanishes() {
        assertEquals(10f, KeyText.fit(10f, 1f, 1f, 100f, 100f, 2f, LabelAlign.CENTER), 0.001f)
        assertTrue(KeyText.fit(10f, 1000f, 1000f, 10f, 10f, 2f, LabelAlign.CENTER) >= 6f)
    }

    @Test
    fun alignmentPlacesTheText() {
        assertEquals(50f, KeyText.baseline(LabelAlign.CENTER, 0f, 50f, -10f, 4f, 3f) - 3f, 0.001f)
        assertEquals(3f + 10f, KeyText.baseline(LabelAlign.TOP, 0f, 50f, -10f, 4f, 3f), 0.001f)
        assertEquals(30f, KeyText.anchorX(LabelAlign.TOP, 10f, 30f, 5f), 0.001f)
        assertEquals(15f, KeyText.anchorX(LabelAlign.TOP_LEFT, 10f, 30f, 5f), 0.001f)
        assertTrue(KeyText.leftAligned(LabelAlign.TOP_LEFT))
        assertFalse(KeyText.leftAligned(LabelAlign.TOP))
    }

    @Test
    fun toneUsesItsGlyphOnlyWhenChosenOrShort() {
        assertFalse(KeyText.toneByGlyph(KeyText.TONE_UNSET, shortKey = false))
        assertTrue(KeyText.toneByGlyph(KeyText.TONE_UNSET, shortKey = true))
        assertTrue(KeyText.toneByGlyph(24, shortKey = false))
    }

    @Test
    fun backingColorFollowsTheSide() {
        assertEquals(0xFFFFFFFF.toInt(), KeyText.backingColor(night = false))
        assertEquals(0xFF000000.toInt(), KeyText.backingColor(night = true))
    }

    @Test
    fun everyZhuyinKeyHasAnEnglishKey() {
        val all = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄧㄨㄩㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦˇˋˊ˙"
        assertEquals(41, all.length)
        for (ch in all) assertNotNull("missing $ch", QwertyHints.of(ch.toString()))
        assertEquals(41, QwertyHints.KEYS.size)
        assertEquals(41, QwertyHints.KEYS.map { QwertyHints.of(it) }.toSet().size)
    }

    @Test
    fun hintTableMatchesTheDaqianKeyboard() {
        assertEquals("1", QwertyHints.of("ㄅ"))
        assertEquals("q", QwertyHints.of("ㄆ"))
        assertEquals("a", QwertyHints.of("ㄇ"))
        assertEquals("z", QwertyHints.of("ㄈ"))
        assertEquals("-", QwertyHints.of("ㄦ"))
        assertEquals(";", QwertyHints.of("ㄤ"))
        assertEquals(",", QwertyHints.of("ㄝ"))
        assertEquals(".", QwertyHints.of("ㄡ"))
        assertEquals("/", QwertyHints.of("ㄥ"))
        assertNull(QwertyHints.of("A"))
        assertNull(QwertyHints.of("ˉ"))
    }

    @Test
    fun spaceTextRoundTripsAnything() {
        val samples = listOf("", "空格", "a=b", "x\ny", "100%", "😀😀", "=\r\n=", "ㄅㄆㄇ", "%41", "a b")
        for (text in samples) {
            val stored = KeyText.encodeSpaceText(text)
            assertFalse("no line break in $stored", stored.contains('\n') || stored.contains('\r'))
            assertFalse("no = in $stored", stored.contains('='))
            // Line breaks are dropped, as the clean step does before saving.
            assertEquals(KeyText.cleanSpaceText(text), KeyText.decodeSpaceText(stored))
        }
    }

    @Test
    fun spaceTextIsLimitedToEightCharacters() {
        assertEquals("12345678", KeyText.cleanSpaceText("1234567890"))
        assertEquals("😀😀😀😀😀😀😀😀", KeyText.cleanSpaceText("😀😀😀😀😀😀😀😀😀"))
        assertEquals("ab", KeyText.cleanSpaceText("a\nb"))
    }

    @Test
    fun badSpaceTextDecodesToNull() {
        assertNull(KeyText.decodeSpaceText("%"))
        assertNull(KeyText.decodeSpaceText("%G1"))
        assertNull(KeyText.decodeSpaceText("%FF"))
        assertNull(KeyText.decodeSpaceText("空"))
    }

    @Test
    fun savedThemeKeepsTheTextSettings() {
        val shape = paper.shape.copy(
            labelFont = LabelFont.KAI,
            labelWeight = 700,
            labelBacking = LabelBacking.OUTLINE,
            labelSp = 24,
            toneSp = 30,
            iconDp = 20,
            labelAlign = LabelAlign.TOP_LEFT,
            cornerHint = CornerHint.QWERTY,
            spaceText = "a=b\n😀",
        ).clamped()
        val spec = paper.copy(shape = shape)
        val decoded = ThemeSpec.decode(spec.encode())!!
        assertEquals(spec, decoded)
        assertEquals("a=b😀", decoded.shape.spaceText)
    }

    @Test
    fun blankSpaceTextIsKeptApartFromTheDefault() {
        val blank = paper.copy(shape = paper.shape.copy(spaceText = ""))
        assertEquals("", ThemeSpec.decode(blank.encode())!!.shape.spaceText)
        assertNull(ThemeSpec.decode(paper.encode())!!.shape.spaceText)
    }

    @Test
    fun oldSavesReadAsBefore() {
        val old = ThemeSpec.decode("v=1\nl.background=112233\ndimPercent=20")!!
        val shape = old.shape
        assertEquals(LabelFont.SANS, shape.labelFont)
        assertEquals(400, shape.labelWeight)
        assertEquals(LabelBacking.NONE, shape.labelBacking)
        assertEquals(20, shape.labelSp)
        assertEquals(KeyText.TONE_UNSET, shape.toneSp)
        assertEquals(KeyText.ICON_UNSET, shape.iconDp)
        assertEquals(LabelAlign.CENTER, shape.labelAlign)
        assertEquals(CornerHint.NONE, shape.cornerHint)
        assertNull(shape.spaceText)
        assertEquals(KeyTextStyle.STOCK.copy(backingColor = KeyText.backingColor(false)), old.resolved(false, null).text)
        assertTrue(old.resolved(false, null).text.isStock)
    }

    @Test
    fun stockThemeDrawsStockText() {
        assertTrue(paper.resolved(false, null).text.isStock)
        assertTrue(paper.resolved(true, null).text.isStock)
        val bold = paper.copy(shape = paper.shape.copy(labelWeight = 700))
        assertFalse(bold.resolved(false, null).text.isStock)
    }

    @Test
    fun unreadableTextFieldsFallBack() {
        val spec = ThemeSpec.decode(
            "v=1\nlabelFont=NOPE\nlabelWeight=abc\nlabelSp=500\ntoneSp=x\nspaceText=%ZZ\nlabelAlign=\ncornerHint=Q",
        )!!
        assertEquals(LabelFont.SANS, spec.shape.labelFont)
        assertEquals(400, spec.shape.labelWeight)
        assertEquals(28, spec.shape.labelSp)
        assertEquals(KeyText.TONE_UNSET, spec.shape.toneSp)
        assertNull(spec.shape.spaceText)
    }
}
