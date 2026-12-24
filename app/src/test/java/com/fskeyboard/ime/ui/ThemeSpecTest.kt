package com.fskeyboard.ime.ui

import com.fskeyboard.ime.candidate.CompositionPreview
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSpecTest {
    private val themes = listOf(KeyboardTheme.paper(), KeyboardTheme.ink())
    private val dir = File("appearance-test")

    private fun sampleOverrides(): List<AppearanceOverrides> {
        val colors = listOf<Int?>(null, 0xFF123456.toInt(), 0xFFFAFAFA.toInt())
        val out = ArrayList<AppearanceOverrides>()
        out += AppearanceOverrides.NONE
        for (fill in colors) for (bar in colors) for (selected in colors) {
            for (unselected in colors) for (text in colors) {
                out += AppearanceOverrides.NONE.copy(
                    keyFill = fill,
                    candidateBar = bar,
                    candidateSelected = selected,
                    candidateUnselected = unselected,
                    candidateText = text,
                )
            }
        }
        for (background in colors) for (label in colors) for (border in colors) {
            for (enabled in listOf<Boolean?>(null, true, false)) {
                for (alpha in listOf<Int?>(null, 0, 40, 100)) {
                    for (animation in listOf<KeyAnimation?>(null, KeyAnimation.POP, KeyAnimation.SINK)) {
                        for (image in listOf<String?>(null, APPEARANCE_IMAGE_FILE)) {
                            out += AppearanceOverrides.NONE.copy(
                                backgroundColor = background,
                                keyLabelColor = label,
                                keyBorderColor = border,
                                keyBorderEnabled = enabled,
                                alphaPercent = alpha,
                                animation = animation,
                                imageName = image,
                            )
                        }
                    }
                }
            }
        }
        return out
    }

    @Test
    fun encodeThenDecodeReturnsTheSameTheme() {
        for (theme in themes) {
            for (overrides in sampleOverrides()) {
                val spec = ThemeSpec.fromLegacy(theme, overrides)
                assertEquals(spec, ThemeSpec.decode(spec.encode()))
            }
        }
        val shaped = ThemeSpec.of(KeyboardTheme.ink()).let {
            it.copy(
                shape = it.shape.copy(
                    backgroundKind = BackgroundKind.GRADIENT,
                    dimPercent = 30,
                    blur = 6,
                    keyThroughPercent = 50,
                    keyBorderStyle = KeyBorderStyle.BOTTOM,
                    keyBorderDp = 2.5f,
                    keyCornerDp = 4,
                    frameEnabled = true,
                    frameDp = 3.5f,
                    frameCornerDp = 20,
                    candidateBarOwn = true,
                    candidateThroughPercent = 70,
                    animation = KeyAnimation.RIPPLE,
                    previewLingerMs = 300,
                ),
            )
        }
        assertEquals(shaped, ThemeSpec.decode(shaped.encode()))
        assertTrue(shaped.encode().startsWith("v=1\n"))
    }

    @Test
    fun missingFieldsTakeTheDefault() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val decoded = ThemeSpec.decode("v=1\nl.background=112233\ndimPercent=20")!!
        assertEquals(0xFF112233.toInt(), decoded.light.background)
        // The effect and pattern colors are worked out against the background, so they move with it.
        val dark = paper.light.copy(background = 0xFF112233.toInt())
        assertEquals(dark.copy(effectColor = dark.defaultEffect, patternColor = dark.defaultPattern), decoded.light)
        assertEquals(paper.dark, decoded.dark)
        assertEquals(paper.shape.copy(dimPercent = 20), decoded.shape)
        assertEquals(paper, ThemeSpec.decode("v=1"))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val decoded = ThemeSpec.decode(
            listOf(
                "v=1",
                "dimPercent=999",
                "blur=-4",
                "windowAlphaPercent=250",
                "keyThroughPercent=81",
                "keyBorderDp=99",
                "keyCornerDp=-3",
                "frameDp=0.01",
                "frameCornerDp=500",
                "candidateThroughPercent=-1",
            ).joinToString("\n"),
        )!!
        val shape = decoded.shape
        assertEquals(80, shape.dimPercent)
        assertEquals(0, shape.blur)
        assertEquals(100, shape.windowAlphaPercent)
        assertEquals(80, shape.keyThroughPercent)
        assertEquals(4f, shape.keyBorderDp, 0f)
        assertEquals(0, shape.keyCornerDp)
        assertEquals(0.5f, shape.frameDp, 0f)
        assertEquals(32, shape.frameCornerDp)
        assertEquals(0, shape.candidateThroughPercent)
    }

    @Test
    fun unreadableContentFallsBackWithoutCrashing() {
        assertNull(ThemeSpec.decode(null))
        assertNull(ThemeSpec.decode(""))
        assertNull(ThemeSpec.decode("   \n "))
        assertNull(ThemeSpec.decode("hello"))
        assertNull(ThemeSpec.decode("{\"light\":1}"))
        assertNull(ThemeSpec.decode("v=2\nblur=3"))
        assertNull(ThemeSpec.decode("v=1\nthis line has no equals sign"))
        assertNull(ThemeSpec.decode("\u0000￿\n\n==="))
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val bad = ThemeSpec.decode(
            "v=1\nl.key=zzzzzz\nd.key=12\nblur=abc\nkeyBorderDp=NaN\nframeDp=Infinity\n" +
                "backgroundKind=WAT\nanimation=???\nframeEnabled=maybe\nunknown=1",
        )
        assertEquals(paper, bad)
    }

    @Test
    fun legacyThemeAndOverridesMoveWithoutAChange() {
        for (theme in themes) {
            for (overrides in sampleOverrides()) {
                val spec = ThemeSpec.fromLegacy(theme, overrides)
                for (night in listOf(false, true)) {
                    val before = resolveKeyboard(theme, night, overrides, dir)
                    val after = spec.resolved(night, dir)
                    assertEquals(before, after)
                    // Only the fill of the bar view changes, and only over a picture: it lets the picture through.
                    val chrome = CandidateChrome.resolve(night, overrides)
                    val clear = spec.shape.backgroundKind == BackgroundKind.IMAGE && !spec.shape.candidateBarOwn
                    assertEquals(chrome.copy(barFill = if (clear) 0 else chrome.bar), spec.candidateChrome(night))
                }
            }
        }
    }

    @Test
    fun theStockThemeKeepsTheOldCandidateLook() {
        val ink = ThemeSpec.of(KeyboardTheme.ink())
        for (night in listOf(false, true)) {
            val paper = KeyboardPalette.of(night)
            assertEquals(paper.background, ink.candidateChrome(night).bar)
            assertEquals(KeyboardTheme.ink().palette(night).background, ink.side(night).background)
        }
    }

    @Test
    fun paperAndInkAreTold() {
        assertTrue(ThemeSpec.of(KeyboardTheme.paper()).isDefaultPaper)
        assertFalse(ThemeSpec.of(KeyboardTheme.ink()).isDefaultPaper)
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        assertTrue(paper.copy(shape = paper.shape.copy(windowAlphaPercent = 50)).isDefaultPaper)
        assertFalse(paper.copy(light = paper.light.copy(label = 0xFF010203.toInt())).isDefaultPaper)
    }

    @Test
    fun stockPanelsKeepTheirOldColors() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        for (night in listOf(false, true)) {
            val colors = paper.panelColors(night)
            val base = KeyboardPalette.of(night)
            assertEquals(PanelColors.stock(night), colors)
            assertEquals(base.background, colors.background)
            assertEquals(base.key, colors.key)
            assertEquals(base.text, colors.text)
            assertEquals(base.hint, colors.hint)
            assertEquals(base.keyAction, colors.keyAction)
            assertEquals(0xFF1A73E8.toInt(), colors.emojiTabSelected)
            assertEquals(if (night) 0xFF1C1C1E.toInt() else 0xFFF2F2F2.toInt(), colors.emojiBackground)
            assertEquals(if (night) 0xFFCCCCCC.toInt() else 0xFF555555.toInt(), colors.emojiTab)
            assertEquals(if (night) 0xFF2C2C2E.toInt() else 0xFFFFFFFF.toInt(), colors.inkPad)
            assertEquals(if (night) 0xFF9BB6E0.toInt() else 0xFF5C7CBA.toInt(), colors.wave)
            assertEquals(CompositionPreview.FILL, colors.bubbleFill)
            assertEquals(CompositionPreview.TEXT, colors.bubbleText)
            assertEquals(CompositionPreview.HINT, colors.bubbleHint)
        }
    }

    @Test
    fun aChangedThemeMovesThePanels() {
        val ink = ThemeSpec.of(KeyboardTheme.ink())
        val colors = ink.panelColors(false)
        assertNotEquals(PanelColors.stock(false), colors)
        assertEquals(ink.light.background, colors.background)
        assertEquals(ink.light.background, colors.emojiBackground)
        // The bubble follows the candidate colors. It never drops below 90% of its color.
        assertEquals(ink.light.candidateUnselected, colors.bubbleFill)
        assertEquals(ink.light.candidateText, colors.bubbleText)
        val clearChips = ink.copy(shape = ink.shape.copy(candidateThroughPercent = 60))
        assertEquals(colorWithAlpha(ink.light.candidateUnselected, 90), clearChips.panelColors(false).bubbleFill)
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val custom = paper.copy(light = paper.light.copy(background = 0xFF010203.toInt()))
        assertEquals(0xFF010203.toInt(), custom.panelColors(false).background)
        assertEquals(paper.dark.background, custom.panelColors(true).background)
    }

    @Test
    fun switchingTheBaseKeepsWhatTheUserPicked() {
        val paper = KeyboardTheme.paper()
        val ink = KeyboardTheme.ink()
        val picked = 0xFF445566.toInt()
        val edited = ThemeSpec.fromLegacy(paper, AppearanceOverrides.NONE.copy(keyFill = picked))
        val moved = edited.rebase(paper, ink)
        val inkSpec = ThemeSpec.of(ink)
        assertEquals(picked, moved.light.key)
        assertEquals(picked, moved.dark.key)
        assertEquals(inkSpec.light.background, moved.light.background)
        assertEquals(inkSpec.shape.keyCornerDp, moved.shape.keyCornerDp)
        assertEquals(inkSpec.shape.keyBorderStyle, moved.shape.keyBorderStyle)
        assertEquals(ThemeSpec.of(ink), ThemeSpec.of(paper).rebase(paper, ink))
        assertEquals(ThemeSpec.of(paper), ThemeSpec.of(ink).rebase(ink, paper))
    }

    @Test
    fun theOverrideViewMatchesWhatWasSet() {
        for (theme in themes) {
            for (night in listOf(false, true)) {
                assertEquals(
                    AppearanceOverrides.NONE.copy(alphaPercent = 100),
                    ThemeSpec.of(theme).toOverrides(theme, night),
                )
            }
        }
        val paper = KeyboardTheme.paper()
        val edited = ThemeSpec.fromLegacy(
            paper,
            AppearanceOverrides.NONE.copy(keyFill = 0xFF010203.toInt(), animation = KeyAnimation.POP, keyBorderEnabled = true),
        )
        val view = edited.toOverrides(paper, night = false)
        assertEquals(0xFF010203.toInt(), view.keyFill)
        assertEquals(KeyAnimation.POP, view.animation)
        assertEquals(true, view.keyBorderEnabled)
        assertNull(view.backgroundColor)
        assertNotNull(editorResolved(view, night = false))
    }

    @Test
    fun newKeyColorsRoundTripAndOldSavesReadTheSame() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val edited = paper.copy(
            light = paper.light.copy(toneKey = 0xFF010203.toInt(), enterLabel = 0xFF0A0B0C.toInt(), zoneFinal = 0xFF111213.toInt()),
            shape = paper.shape.copy(toneOwn = true, enterOwn = true, actionLabelOwn = true, zoneMode = ZoneMode.KEY),
        )
        assertEquals(edited, ThemeSpec.decode(edited.encode()))
        // A save from before these settings has none of the fields.
        val old = paper.encode().lines().filterNot { line ->
            listOf("actionLabel", "toneKey", "toneLabel", "spaceKey", "enterKey", "enterLabel", "zone", "toneOwn", "spaceOwn", "enterOwn", "actionLabelOwn")
                .any { line.contains(it) }
        }.joinToString("\n")
        assertEquals(paper, ThemeSpec.decode(old))
        // The new colors follow a key color the old save did have.
        val picked = ThemeSpec.decode("v=1\nl.key=445566")!!
        assertEquals(0xFF445566.toInt(), picked.light.toneKey)
        assertEquals(0xFF445566.toInt(), picked.light.spaceKey)
        assertEquals(paper.light.label, picked.light.toneLabel)
    }

    @Test
    fun zoneDefaultsAndSwitchesAreOffByDefault() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        assertEquals(ZoneMode.OFF, paper.shape.zoneMode)
        assertFalse(paper.shape.toneOwn || paper.shape.spaceOwn || paper.shape.enterOwn || paper.shape.actionLabelOwn)
        assertEquals(0xFF23417F.toInt(), paper.light.zoneInitial)
        assertEquals(0xFF7A4A00.toInt(), paper.light.zoneTone)
        assertEquals(0xFFB9CCFF.toInt(), paper.dark.zoneInitial)
        assertEquals(0xFFFFD48A.toInt(), paper.dark.zoneTone)
        assertEquals(KeyColoring.EMPTY, paper.resolved(false, null).coloring)
        assertEquals(KeyColoring.EMPTY, paper.resolved(true, null).coloring)
    }

    @Test
    fun resolvedColoringFollowsTheSwitches() {
        val paper = ThemeSpec.of(KeyboardTheme.paper())
        val spec = paper.copy(shape = paper.shape.copy(toneOwn = true, zoneMode = ZoneMode.KEY))
        val coloring = spec.resolved(false, null).coloring
        assertEquals(pressedFill(paper.light.toneKey), coloring.tonePressed)
        // The tone key's own face wins over the tone zone.
        assertEquals(
            coloring.toneFace,
            coloring.face(KeyKind.TONE, KeyGroup.TONE, pressed = false),
        )
        assertNotEquals(KeyColoring.NONE, coloring.face(KeyKind.INITIAL, KeyGroup.LETTER, pressed = false))
        assertEquals(KeyColoring.NONE, coloring.face(KeyKind.LETTER, KeyGroup.LETTER, pressed = false))
        assertEquals(KeyColoring.NONE, coloring.face(KeyKind.SPACE, KeyGroup.SPACE, pressed = false))
    }

    private fun assertNotNull(value: Any?) = org.junit.Assert.assertNotNull(value)
}
