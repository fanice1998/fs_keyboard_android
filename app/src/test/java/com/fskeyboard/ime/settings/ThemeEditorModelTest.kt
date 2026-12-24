package com.fskeyboard.ime.settings

import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BackgroundPattern
import com.fskeyboard.ime.ui.CornerHint
import com.fskeyboard.ime.ui.CropRect
import com.fskeyboard.ime.ui.ImagePosition
import com.fskeyboard.ime.ui.KeyAnimation
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.KeySound
import com.fskeyboard.ime.ui.KeyGroup
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.LabelFont
import com.fskeyboard.ime.ui.ThemeImage
import com.fskeyboard.ime.ui.ThemePresets
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.coverCrop
import com.fskeyboard.ime.ui.ZoneMode
import com.fskeyboard.ime.ui.pressedFill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeEditorModelTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    private fun withDim(spec: ThemeSpec, dim: Int): ThemeSpec =
        spec.copy(shape = spec.shape.copy(dimPercent = dim))

    private fun withKind(kind: BackgroundKind): ThemeSpec =
        paper.copy(shape = paper.shape.copy(backgroundKind = kind))

    // Undo

    @Test
    fun undoKeepsAtLeastThirtySteps() {
        val stack = ThemeUndoStack()
        for (i in 1..40) stack.record(withDim(paper, i - 1), withDim(paper, i))
        assertEquals(40, stack.size)
        var popped = 0
        while (stack.undo() != null) popped++
        assertEquals(40, popped)
        assertTrue(ThemeUndoStack.DEFAULT_LIMIT >= 30)
    }

    @Test
    fun undoDropsTheOldestStepsPastTheLimit() {
        val stack = ThemeUndoStack()
        for (i in 1..80) stack.record(withDim(paper, i % 80), withDim(paper, (i + 1) % 80))
        assertEquals(ThemeUndoStack.DEFAULT_LIMIT, stack.size)
    }

    @Test
    fun undoGoesBackOneStepAtATime() {
        val s0 = withDim(paper, 0)
        val s1 = withDim(paper, 10)
        val s2 = withDim(paper, 20)
        val stack = ThemeUndoStack()
        stack.record(s0, s1)
        stack.record(s1, s2)
        assertEquals(s1, stack.undo())
        assertEquals(s0, stack.undo())
        assertNull(stack.undo())
        assertFalse(stack.canUndo())
    }

    @Test
    fun aWholeSliderDragIsOneStep() {
        val stack = ThemeUndoStack()
        stack.begin(withDim(paper, 0))
        // The moves in between are not recorded. Only the end counts.
        stack.end(withDim(paper, 37))
        assertEquals(1, stack.size)
        assertEquals(withDim(paper, 0), stack.undo())
    }

    @Test
    fun aStepThatChangedNothingIsNotKept() {
        val stack = ThemeUndoStack()
        stack.record(paper, paper)
        stack.begin(paper)
        stack.end(paper)
        assertEquals(0, stack.size)
    }

    // Which rows each tab shows

    @Test
    fun backgroundTabFollowsTheKind() {
        val solid = ThemeEditorRules.items(ThemeSection.BACKGROUND_IMAGE, withKind(BackgroundKind.SOLID).shape)
        assertEquals(
            listOf(ThemeItem.BACKGROUND_KIND, ThemeItem.BACKGROUND_COLOR, ThemeItem.KEY_THROUGH, ThemeItem.WINDOW_ALPHA),
            solid,
        )
        val gradient = ThemeEditorRules.items(ThemeSection.BACKGROUND_IMAGE, withKind(BackgroundKind.GRADIENT).shape)
        assertTrue(gradient.containsAll(listOf(ThemeItem.GRADIENT_TOP, ThemeItem.GRADIENT_BOTTOM)))
        assertFalse(gradient.contains(ThemeItem.BACKGROUND_COLOR))
        assertFalse(gradient.contains(ThemeItem.BLUR))
        val image = ThemeEditorRules.items(ThemeSection.BACKGROUND_IMAGE, withKind(BackgroundKind.IMAGE).shape)
        assertTrue(
            image.containsAll(
                listOf(ThemeItem.BACKGROUND_THUMBS, ThemeItem.BACKGROUND_ADJUST, ThemeItem.DIM, ThemeItem.BLUR),
            ),
        )
        assertFalse(image.contains(ThemeItem.BACKGROUND_COLOR))
        assertFalse(image.contains(ThemeItem.GRADIENT_TOP))
    }

    @Test
    fun frameTabHidesTheDetailsWhileTheFrameIsOff() {
        val off = ThemeEditorRules.items(ThemeSection.BACKGROUND_FRAME, paper.shape.copy(frameEnabled = false))
        assertEquals(listOf(ThemeItem.FRAME_STYLE), off)
        val on = ThemeEditorRules.items(ThemeSection.BACKGROUND_FRAME, paper.shape.copy(frameEnabled = true))
        assertEquals(
            listOf(ThemeItem.FRAME_STYLE, ThemeItem.FRAME_THICKNESS, ThemeItem.FRAME_CORNER, ThemeItem.FRAME_COLOR),
            on,
        )
    }

    @Test
    fun keyBorderSectionHidesTheDetailsWithoutABorder() {
        val none = ThemeEditorRules.items(ThemeSection.KEYS_BORDER, paper.shape.copy(keyBorderStyle = KeyBorderStyle.NONE))
        assertEquals(listOf(ThemeItem.KEY_BORDER_STYLE), none)
        for (style in listOf(KeyBorderStyle.FULL, KeyBorderStyle.BOTTOM)) {
            val some = ThemeEditorRules.items(ThemeSection.KEYS_BORDER, paper.shape.copy(keyBorderStyle = style))
            assertEquals(
                listOf(ThemeItem.KEY_BORDER_STYLE, ThemeItem.KEY_BORDER_THICKNESS, ThemeItem.KEY_BORDER_COLOR),
                some,
            )
        }
        assertEquals(
            listOf(
                ThemeItem.START_STYLE,
                ThemeItem.KEY_LAYOUT,
                ThemeItem.KEY_CORNER,
                ThemeItem.KEY_CORNER_KIND,
                ThemeItem.KEY_GAP_X,
                ThemeItem.KEY_GAP_Y,
                ThemeItem.TONE_PILL,
            ),
            ThemeEditorRules.items(ThemeSection.KEYS_STYLE, paper.shape),
        )
        assertEquals(
            listOf(ThemeItem.KEY_SHADOW, ThemeItem.KEY_GLOSS),
            ThemeEditorRules.items(ThemeSection.KEYS_DEPTH, paper.shape),
        )
        assertEquals(
            listOf(ThemeItem.KEY_GROUP, ThemeItem.KEY_COLOR, ThemeItem.KEY_TEXT_COLOR),
            ThemeEditorRules.items(ThemeSection.KEYS_COLORS, paper.shape),
        )
    }

    @Test
    fun everyItemIsInExactlyOneSection() {
        val shapes = listOf(BackgroundKind.IMAGE, BackgroundKind.SOLID, BackgroundKind.GRADIENT).flatMap { kind ->
            listOf(true, false).flatMap { on ->
                KeyBorderStyle.values().flatMap { border ->
                    KeyLayout.values().map { layout ->
                        paper.shape.copy(
                            backgroundKind = kind,
                            frameEnabled = on,
                            candidateBarOwn = on,
                            keyBorderStyle = border,
                            keyLayout = layout,
                            animation = if (on) KeyAnimation.SNOW else KeyAnimation.NONE,
                            keySound = if (on) KeySound.WOOD else KeySound.NONE,
                            pattern = if (on) BackgroundPattern.SNOW else BackgroundPattern.NONE,
                        )
                    }
                }
            }
        }
        val seen = HashSet<ThemeItem>()
        for (base in shapes) {
            for (own in listOf(true, false)) {
                val shape = base.copy(
                    actionLabelOwn = own,
                    toneOwn = own,
                    spaceOwn = own,
                    enterOwn = own,
                    bubbleOwn = own,
                    zoneMode = if (own) ZoneMode.KEY else ZoneMode.OFF,
                )
                for (group in KeyGroup.values()) {
                    val all = ThemeSection.values().flatMap { ThemeEditorRules.items(it, shape, group) }
                    assertEquals(all.size, all.toSet().size)
                    seen += all
                }
            }
        }
        assertEquals(ThemeItem.values().toSet(), seen)
    }

    @Test
    fun tabsWithoutItemsAreNotShown() {
        val tabs = ThemeEditorRules.tabs(paper.shape)
        assertEquals(
            listOf(ThemeTab.THEME, ThemeTab.BACKGROUND, ThemeTab.KEYS, ThemeTab.TEXT, ThemeTab.CANDIDATES, ThemeTab.FEEL),
            tabs,
        )
        assertEquals(
            listOf(ThemeSection.THEME_SHELF, ThemeSection.THEME_QUICK, ThemeSection.THEME_SHARE),
            ThemeEditorRules.sections(ThemeTab.THEME, paper.shape),
        )
        assertEquals(
            listOf(ThemeSection.TEXT_FONT, ThemeSection.TEXT_SIZE, ThemeSection.TEXT_ZONES, ThemeSection.TEXT_HINTS),
            ThemeEditorRules.sections(ThemeTab.TEXT, paper.shape),
        )
    }

    @Test
    fun sectionsFollowTheirTab() {
        assertEquals(
            listOf(
                ThemeSection.BACKGROUND_IMAGE,
                ThemeSection.BACKGROUND_PATTERN,
                ThemeSection.BACKGROUND_FRAME,
                ThemeSection.BACKGROUND_SPACING,
            ),
            ThemeEditorRules.sections(ThemeTab.BACKGROUND, paper.shape),
        )
        assertEquals(
            listOf(ThemeSection.KEYS_STYLE, ThemeSection.KEYS_DEPTH, ThemeSection.KEYS_COLORS, ThemeSection.KEYS_BORDER),
            ThemeEditorRules.sections(ThemeTab.KEYS, paper.shape),
        )
        assertEquals(
            listOf(
                ThemeSection.CANDIDATES_STYLE,
                ThemeSection.CANDIDATES_COLORS,
                ThemeSection.CANDIDATES_READING,
                ThemeSection.CANDIDATES_TOOLS,
            ),
            ThemeEditorRules.sections(ThemeTab.CANDIDATES, paper.shape),
        )
        assertEquals(
            listOf(ThemeSection.FEEL_VIBRATION, ThemeSection.FEEL_ANIMATION, ThemeSection.FEEL_SOUND),
            ThemeEditorRules.sections(ThemeTab.FEEL, paper.shape),
        )
    }

    @Test
    fun eachTabRemembersItsSection() {
        val nav = ThemeEditorNav()
        nav.select(ThemeSection.KEYS_BORDER)
        nav.selectTab(ThemeTab.FEEL)
        assertEquals(ThemeSection.FEEL_VIBRATION, nav.section(paper.shape))
        nav.select(ThemeSection.FEEL_SOUND)
        nav.selectTab(ThemeTab.KEYS)
        assertEquals(ThemeSection.KEYS_BORDER, nav.section(paper.shape))
        nav.selectTab(ThemeTab.FEEL)
        assertEquals(ThemeSection.FEEL_SOUND, nav.section(paper.shape))
    }

    @Test
    fun thePagesOpenFromTheHomeAndReturnToIt() {
        val nav = ThemeEditorNav()
        assertTrue(nav.home)
        nav.selectTab(ThemeTab.KEYS)
        assertTrue(!nav.home)
        nav.goHome()
        assertTrue(nav.home)
        nav.select(ThemeSection.THEME_QUICK)
        assertTrue(!nav.home)
    }

    @Test
    fun thePlaceInTheEditorComesBack() {
        val nav = ThemeEditorNav()
        nav.select(ThemeSection.KEYS_BORDER)
        nav.select(ThemeSection.FEEL_VIBRATION)
        nav.selectTab(ThemeTab.KEYS)
        nav.keyGroup = KeyGroup.SPACE
        val place = ThemeEditorPlace(
            tab = nav.tab.name,
            sections = nav.remembered().map { it.name },
            keyGroup = nav.keyGroup.name,
            panel = PreviewPanel.EMOJI.name,
            night = true,
            expanded = false,
            scroll = 120,
            positionOpen = true,
        )
        val read = ThemeEditorPlace.decode(place.encode())
        assertEquals(place, read)
        val back = ThemeEditorNav()
        back.restore(read!!)
        assertEquals(ThemeTab.KEYS, back.tab)
        assertEquals(ThemeSection.KEYS_BORDER, back.section(paper.shape))
        assertEquals(KeyGroup.SPACE, back.keyGroup)
        back.selectTab(ThemeTab.FEEL)
        assertEquals(ThemeSection.FEEL_VIBRATION, back.section(paper.shape))
        assertEquals(null, ThemeEditorPlace.decode(null))
        assertEquals(null, ThemeEditorPlace.decode("KEYS|nonsense"))
    }

    @Test
    fun tappingThePreviewJumpsToTheMatchingSection() {
        assertEquals(ThemeSection.KEYS_COLORS, PreviewJump.section(PreviewTarget.KEY, ThemeTab.BACKGROUND))
        assertEquals(ThemeSection.CANDIDATES_COLORS, PreviewJump.section(PreviewTarget.CANDIDATE, ThemeTab.KEYS))
        assertEquals(ThemeSection.BACKGROUND_IMAGE, PreviewJump.section(PreviewTarget.GAP, ThemeTab.KEYS))
        // In the feel tab a key only plays its animation.
        assertNull(PreviewJump.section(PreviewTarget.KEY, ThemeTab.FEEL))
    }

    @Test
    fun candidateTabOffersTheBarChoiceOnlyOverAnImageOrGradient() {
        val solid = ThemeEditorRules.items(ThemeSection.CANDIDATES_COLORS, withKind(BackgroundKind.SOLID).shape)
        assertFalse(solid.contains(ThemeItem.CANDIDATE_BAR_MODE))
        assertTrue(solid.contains(ThemeItem.CANDIDATE_BAR_COLOR))
        val follow = ThemeEditorRules.items(
            ThemeSection.CANDIDATES_COLORS,
            withKind(BackgroundKind.IMAGE).shape.copy(candidateBarOwn = false),
        )
        assertTrue(follow.contains(ThemeItem.CANDIDATE_BAR_MODE))
        assertFalse(follow.contains(ThemeItem.CANDIDATE_BAR_COLOR))
        val own = ThemeEditorRules.items(
            ThemeSection.CANDIDATES_COLORS,
            withKind(BackgroundKind.GRADIENT).shape.copy(candidateBarOwn = true),
        )
        assertTrue(own.containsAll(listOf(ThemeItem.CANDIDATE_BAR_MODE, ThemeItem.CANDIDATE_BAR_COLOR)))
        for (items in listOf(solid, follow, own)) {
            assertTrue(
                items.containsAll(
                    listOf(
                        ThemeItem.CANDIDATE_SELECTED,
                        ThemeItem.CANDIDATE_UNSELECTED,
                        ThemeItem.CANDIDATE_TEXT,
                        ThemeItem.CANDIDATE_THROUGH,
                    ),
                ),
            )
        }
    }

    // Edits

    @Test
    fun keyColorMovesThePressedFaceAndPreviewWithIt() {
        val color = 0xFF123456.toInt()
        val edited = ThemeEdits.keyColor(paper, night = false, color = color)
        assertEquals(color, edited.light.key)
        assertEquals(pressedFill(color), edited.light.keyPressed)
        assertEquals(color, edited.light.keyPreview)
        assertEquals(paper.light.keyAction, edited.light.keyAction)
        assertEquals(paper.dark, edited.dark)
    }

    @Test
    fun keyTextColorMovesTheSpaceLabelToo() {
        val color = 0xFF654321.toInt()
        val edited = ThemeEdits.keyTextColor(paper, night = true, color = color)
        assertEquals(color, edited.dark.label)
        assertEquals(color, edited.dark.spaceLabel)
        assertEquals(paper.light, edited.light)
    }

    @Test
    fun candidateFaceColorRecomputesThePressedFill() {
        val color = 0xFF2468AC.toInt()
        val edited = ThemeEdits.candidateUnselected(paper, night = false, color = color)
        assertEquals(color, edited.light.candidateUnselected)
        assertEquals(pressedFill(color), edited.light.candidatePressed)
    }

    @Test
    fun onlyTheModeTurnsTheOwnBarOn() {
        val colored = ThemeEdits.candidateBarColor(paper, night = false, color = 0xFF010203.toInt())
        assertEquals(paper.shape.candidateBarOwn, colored.shape.candidateBarOwn)
        assertTrue(ThemeEdits.candidateBarOwn(paper, true).shape.candidateBarOwn)
        assertFalse(ThemeEdits.candidateBarOwn(paper.copy(shape = paper.shape.copy(candidateBarOwn = true)), false).shape.candidateBarOwn)
    }

    @Test
    fun editedColorsStayOpaque() {
        val edited = ThemeEdits.keyColor(paper, night = false, color = 0x00123456)
        assertEquals(0xFF, (edited.light.key ushr 24) and 0xFF)
    }

    @Test
    fun aGradientDoesNotStartFlat() {
        val flat = paper.copy(light = paper.light.copy(backgroundEnd = paper.light.background))
        val gradient = ThemeEdits.setKind(flat, night = false, kind = BackgroundKind.GRADIENT, imageReady = false)
        assertEquals(BackgroundKind.GRADIENT, gradient.shape.backgroundKind)
        assertNotEquals(gradient.light.background, gradient.light.backgroundEnd)
    }

    @Test
    fun anImageWithoutAPictureTakesABundledOne() {
        val picked = ThemeEdits.setKind(paper, night = false, kind = BackgroundKind.IMAGE, imageReady = false)
        assertEquals(BackgroundKind.IMAGE, picked.shape.backgroundKind)
        assertEquals("snow", picked.lightImage.presetId)
        val kept = ThemeEdits.setKind(paper, night = false, kind = BackgroundKind.IMAGE, imageReady = true)
        assertEquals(BackgroundKind.IMAGE, kept.shape.backgroundKind)
        assertEquals(paper.light, kept.light)
    }

    @Test
    fun aBundledPicturePlaceIsSharedAndAnOwnPhotoPlaceIsNot() {
        val place = ImagePosition(10, 20, 1.5f)
        val preset = ThemePresets.apply(paper, "snow")
        val moved = ThemeEdits.position(preset, night = true, landscape = false, position = place)
        assertEquals(place, moved.lightImage.portrait)
        assertEquals(place, moved.darkImage.portrait)
        assertEquals(preset.lightImage.landscape, moved.lightImage.landscape)

        val own = paper.copy(lightImage = ThemeImage(), darkImage = ThemeImage())
        val ownMoved = ThemeEdits.position(own, night = true, landscape = true, position = place)
        assertEquals(place, ownMoved.darkImage.landscape)
        assertEquals(own.lightImage, ownMoved.lightImage)
    }

    @Test
    fun startingStylesAreRecognised() {
        assertEquals(StartingStyle.PAPER, ThemeEdits.matchingStyle(paper))
        val ink = ThemeEdits.startingStyle(paper, StartingStyle.INK)
        assertEquals(StartingStyle.INK, ThemeEdits.matchingStyle(ink))
        assertEquals(KeyBorderStyle.FULL, ink.shape.keyBorderStyle)
        val back = ThemeEdits.startingStyle(ink, StartingStyle.PAPER)
        assertEquals(StartingStyle.PAPER, ThemeEdits.matchingStyle(back))
        val touched = ThemeEdits.keyColor(ink, night = false, color = 0xFF010101.toInt())
        assertNull(ThemeEdits.matchingStyle(touched))
    }

    @Test
    fun aStartingStyleKeepsAPictureBackground() {
        val image = ThemePresets.apply(paper, "tea")
        val ink = ThemeEdits.startingStyle(image, StartingStyle.INK)
        assertEquals(image.light.background, ink.light.background)
        assertEquals(BackgroundKind.IMAGE, ink.shape.backgroundKind)
        assertEquals(image.shape.candidateBarOwn, ink.shape.candidateBarOwn)
    }

    // Clarity

    private fun samples(spec: ThemeSpec, night: Boolean) = listOf(spec.side(night).background)

    @Test
    fun theDefaultThemeReadsClearly() {
        assertEquals(LegibilityIssue.NONE, ThemeLegibilityCheck.issue(paper, false, samples(paper, false)))
        assertEquals(LegibilityIssue.NONE, ThemeLegibilityCheck.issue(paper, true, samples(paper, true)))
    }

    @Test
    fun aKeyLabelTheColorOfItsKeyIsReported() {
        val bad = ThemeEdits.keyTextColor(paper, night = false, color = paper.light.key)
        val issue = ThemeLegibilityCheck.issue(bad, false, samples(bad, false))
        assertEquals(LegibilityIssue.KEYS, issue)
        // Only the editing side is judged.
        assertEquals(LegibilityIssue.NONE, ThemeLegibilityCheck.issue(bad, true, samples(bad, true)))
    }

    @Test
    fun fixingEndsClearAndLeavesAClearOtherSideClear() {
        val bad = ThemeEdits.keyTextColor(paper, night = false, color = paper.light.key)
        val fixed = ThemeLegibilityCheck.fix(bad, false, samples(bad, false), samples(bad, true))
        assertTrue(ThemeLegibilityCheck.issue(fixed, false, samples(fixed, false)).ok)
        assertTrue(ThemeLegibilityCheck.issue(fixed, true, samples(fixed, true)).ok)
    }

    @Test
    fun fixingKeepsAPassingThemeAsItIs() {
        val fixed = ThemeLegibilityCheck.fix(paper, false, samples(paper, false), samples(paper, true))
        assertEquals(paper, fixed)
    }

    @Test
    fun fixingTheSharedShareDoesNotBreakTheOtherSide() {
        // A see-through share of 60% over a picture whose samples are mid gray.
        val gray = 0xFF808080.toInt()
        val glass = paper.copy(
            shape = paper.shape.copy(backgroundKind = BackgroundKind.IMAGE, keyThroughPercent = 60),
        )
        val day = listOf(gray, gray)
        val night = listOf(0xFF202020.toInt(), 0xFF303030.toInt())
        val fixed = ThemeLegibilityCheck.fix(glass, false, day, night)
        assertTrue(ThemeLegibilityCheck.issue(fixed, false, day).ok)
        if (ThemeLegibilityCheck.issue(glass, true, night).ok) {
            assertTrue(ThemeLegibilityCheck.issue(fixed, true, night).ok)
        }
    }

    @Test
    fun backgroundSamplesFollowTheKind() {
        val solid = withKind(BackgroundKind.SOLID)
        assertEquals(listOf(solid.light.background), ThemeSamples.of(solid, false, listOf(1, 2)))
        val gradient = withKind(BackgroundKind.GRADIENT)
        assertEquals(
            listOf(gradient.light.background, gradient.light.backgroundEnd),
            ThemeSamples.of(gradient, false, null),
        )
        val image = withKind(BackgroundKind.IMAGE)
        assertEquals(listOf(5, 6), ThemeSamples.of(image, false, listOf(5, 6)))
        assertEquals(listOf(image.light.background), ThemeSamples.of(image, false, null))
        assertEquals(listOf(image.light.background), ThemeSamples.of(image, false, emptyList()))
    }

    @Test
    fun percentilesPickTheSecondAndNinetyEighth() {
        val pixels = IntArray(100) { i ->
            val g = i * 2
            (0xFF shl 24) or (g shl 16) or (g shl 8) or g
        }.reversedArray()
        val samples = ThemeSamples.percentiles(pixels)
        assertEquals(2, samples.size)
        assertEquals(0xFF040404.toInt(), samples[0])
        assertEquals(0xFFC2C2C2.toInt(), samples[1])
        assertTrue(ThemeSamples.percentiles(IntArray(0)).isEmpty())
    }

    // Moving the picture

    @Test
    fun draggingMovesTheCropTheOtherWay() {
        val start = ImagePosition(50, 50, 2f)
        val moved = ImageGesture.moved(2000, 1000, 400, 200, start, dxPx = 40f, dyPx = 0f)
        assertEquals(ImagePosition(40, 50, 2f), moved)
    }

    @Test
    fun draggingPastTheEdgeStopsAtTheEdge() {
        val start = ImagePosition(50, 50, 2f)
        assertEquals(100, ImageGesture.moved(2000, 1000, 400, 200, start, -10000f, 0f).x)
        assertEquals(0, ImageGesture.moved(2000, 1000, 400, 200, start, 10000f, 0f).x)
        assertEquals(0, ImageGesture.moved(2000, 1000, 400, 200, start, 0f, 10000f).y)
    }

    @Test
    fun zoomingKeepsTheCenterAndStaysInRange() {
        val zoomed = ImageGesture.moved(2000, 1000, 400, 200, ImagePosition(), 0f, 0f, zoomBy = 2f)
        assertEquals(ImagePosition(50, 50, 2f), zoomed)
        val tooFar = ImageGesture.moved(2000, 1000, 400, 200, ImagePosition(50, 50, 2f), 0f, 0f, zoomBy = 10f)
        assertEquals(3f, tooFar.zoom, 0f)
        val tooSmall = ImageGesture.moved(2000, 1000, 400, 200, ImagePosition(), 0f, 0f, zoomBy = 0.1f)
        assertEquals(1f, tooSmall.zoom, 0f)
    }

    @Test
    fun aSmallDragMovesThePictureBeforeItMovesAPercent() {
        val start = ImagePosition(50, 50, 3f)
        val from = coverCrop(2000, 1000, 400, 200, start)!!
        val to = ImageGesture.movedCrop(2000, 1000, 400, 200, start, dxPx = 1f, dyPx = 0f)!!
        assertEquals(from.left - from.width / 400f, to.left, 0.01f)
        assertEquals(start, ImageGesture.moved(2000, 1000, 400, 200, start, dxPx = 1f, dyPx = 0f))
        val edge = ImageGesture.movedCrop(2000, 1000, 400, 200, start, dxPx = 10000f, dyPx = -10000f)!!
        assertEquals(0f, edge.left, 0f)
        assertEquals(1000f, edge.top + edge.height, 0.01f)
    }

    @Test
    fun aSizeThatCannotBeUsedChangesNothing() {
        val start = ImagePosition(30, 60, 1.5f)
        assertEquals(start, ImageGesture.moved(0, 1000, 400, 200, start, 10f, 10f))
    }

    @Test
    fun theLiveTransformShowsTheNewCropOnTheOldBitmap() {
        val from = CropRect(0f, 0f, 1000f, 500f)
        val to = CropRect(500f, 0f, 500f, 250f)
        val live = ImageGesture.live(from, to, 400, 200)!!
        assertEquals(2f, live.scaleX, 0.0001f)
        assertEquals(-400f, live.offsetX, 0.0001f)
        assertEquals(2f, live.scaleY, 0.0001f)
        assertEquals(0f, live.offsetY, 0.0001f)
        assertNull(ImageGesture.live(from, CropRect(0f, 0f, 0f, 10f), 400, 200))
    }

    // Colors for each kind of key

    @Test
    fun keyColorsShowOnlyTheChosenKind() {
        val shape = paper.shape
        assertEquals(
            listOf(ThemeItem.KEY_GROUP, ThemeItem.TONE_OWN),
            ThemeEditorRules.items(ThemeSection.KEYS_COLORS, shape, KeyGroup.TONE),
        )
        assertEquals(
            listOf(ThemeItem.KEY_GROUP, ThemeItem.TONE_OWN, ThemeItem.TONE_KEY_COLOR, ThemeItem.TONE_TEXT_COLOR),
            ThemeEditorRules.items(ThemeSection.KEYS_COLORS, shape.copy(toneOwn = true), KeyGroup.TONE),
        )
        assertEquals(
            listOf(ThemeItem.KEY_GROUP, ThemeItem.ACTION_KEY_COLOR, ThemeItem.ACTION_LABEL_OWN),
            ThemeEditorRules.items(ThemeSection.KEYS_COLORS, shape, KeyGroup.ACTION),
        )
        assertEquals(
            listOf(ThemeItem.KEY_GROUP, ThemeItem.ENTER_OWN, ThemeItem.ENTER_KEY_COLOR, ThemeItem.ENTER_TEXT_COLOR),
            ThemeEditorRules.items(ThemeSection.KEYS_COLORS, shape.copy(enterOwn = true), KeyGroup.ENTER),
        )
    }

    @Test
    fun zoneRowsAppearOnlyWhenZonesAreOn() {
        assertEquals(listOf(ThemeItem.ZONE_MODE), ThemeEditorRules.items(ThemeSection.TEXT_ZONES, paper.shape))
        assertEquals(
            listOf(ThemeItem.ZONE_MODE, ThemeItem.ZONE_INITIAL, ThemeItem.ZONE_MEDIAL, ThemeItem.ZONE_FINAL, ThemeItem.ZONE_TONE),
            ThemeEditorRules.items(ThemeSection.TEXT_ZONES, paper.shape.copy(zoneMode = ZoneMode.LABEL)),
        )
    }

    @Test
    fun tappingAKeySelectsItsKind() {
        assertEquals(KeyGroup.ENTER, PreviewJump.keyGroup(PreviewTarget.KEY, KeyGroup.ENTER))
        assertNull(PreviewJump.keyGroup(PreviewTarget.GAP, KeyGroup.ENTER))
        assertNull(PreviewJump.keyGroup(PreviewTarget.CANDIDATE, null))
        assertEquals(KeyGroup.LETTER, ThemeEditorNav().keyGroup)
    }

    @Test
    fun turningOwnColorsOnForTheFirstTimeShows() {
        val spec = ThemeEdits.enterOwn(paper, true)
        assertTrue(spec.shape.enterOwn)
        assertEquals(paper.light.accent, spec.light.enterKey)
        assertNotEquals(paper.light.keyAction, spec.light.enterKey)
        val tone = ThemeEdits.toneOwn(paper, true)
        assertNotEquals(paper.light.key, tone.light.toneKey)
        val space = ThemeEdits.spaceOwn(paper, true)
        assertNotEquals(paper.dark.key, space.dark.spaceKey)
    }

    @Test
    fun aColorTheUserChoseIsKeptWhenTheSwitchComesBack() {
        val chosen = 0xFF123456.toInt()
        var spec = ThemeEdits.toneOwn(paper, true)
        spec = ThemeEdits.toneKeyColor(spec, false, chosen)
        spec = ThemeEdits.toneOwn(spec, false)
        spec = ThemeEdits.toneOwn(spec, true)
        assertEquals(chosen, spec.light.toneKey)
    }

    @Test
    fun ownColorsThatWereNeverSetFollowTheKey() {
        val blue = 0xFF3366CCL.toInt()
        val spec = ThemeEdits.keyColor(paper, false, blue)
        assertEquals(blue, spec.light.toneKey)
        assertEquals(blue, spec.light.spaceKey)
        // A kind that was given its own color does not follow.
        val own = ThemeEdits.toneKeyColor(paper, false, 0xFF112233.toInt())
        assertEquals(0xFF112233.toInt(), ThemeEdits.keyColor(own, false, blue).light.toneKey)
    }

    @Test
    fun pickingAStartingStyleTurnsTheKindSwitchesOff() {
        var spec = ThemeEdits.toneOwn(ThemeEdits.enterOwn(paper, true), true)
        spec = ThemeEdits.zoneMode(ThemeEdits.actionLabelOwn(spec, true), ZoneMode.KEY)
        val styled = ThemeEdits.startingStyle(spec, StartingStyle.PAPER)
        assertFalse(styled.shape.toneOwn)
        assertFalse(styled.shape.enterOwn)
        assertFalse(styled.shape.actionLabelOwn)
        assertEquals(ZoneMode.OFF, styled.shape.zoneMode)
        assertEquals(StartingStyle.PAPER, ThemeEdits.matchingStyle(styled))
        assertNull(ThemeEdits.matchingStyle(spec))
    }

    @Test
    fun textSectionsHaveTheirRows() {
        assertEquals(
            listOf(ThemeItem.LABEL_FONT, ThemeItem.LABEL_WEIGHT, ThemeItem.LABEL_BACKING),
            ThemeEditorRules.items(ThemeSection.TEXT_FONT, paper.shape),
        )
        assertEquals(
            listOf(ThemeItem.LABEL_SP, ThemeItem.TONE_SP, ThemeItem.ICON_DP, ThemeItem.LABEL_ALIGN),
            ThemeEditorRules.items(ThemeSection.TEXT_SIZE, paper.shape),
        )
        assertEquals(
            listOf(ThemeItem.CORNER_HINT, ThemeItem.SPACE_TEXT),
            ThemeEditorRules.items(ThemeSection.TEXT_HINTS, paper.shape),
        )
    }

    @Test
    fun textEditsChangeOnlyTheShapeAndCanBeUndone() {
        val stack = ThemeUndoStack()
        val font = ThemeEdits.labelFont(paper, LabelFont.KAI)
        stack.record(paper, font)
        val hint = ThemeEdits.cornerHint(font, CornerHint.QWERTY)
        stack.record(font, hint)
        val space = ThemeEdits.spaceText(hint, "")
        stack.record(hint, space)
        assertEquals(paper.light, space.light)
        assertEquals(paper.dark, space.dark)
        assertEquals("", space.shape.spaceText)
        assertEquals(hint, stack.undo())
        assertEquals(font, stack.undo())
        assertEquals(paper, stack.undo())
    }

    @Test
    fun aSliderDragOnTheTextSizeIsOneStep() {
        val stack = ThemeUndoStack()
        stack.begin(paper)
        var now = paper
        for (v in 21..26) now = ThemeEdits.withShape(now) { it.copy(labelSp = v) }
        stack.end(now)
        assertEquals(1, stack.size)
        assertEquals(26, now.shape.labelSp)
        assertEquals(paper, stack.undo())
    }

    @Test
    fun editedTextSizeIsClamped() {
        val big = ThemeEdits.withShape(paper) { it.copy(labelSp = 90, toneSp = 99, iconDp = 1) }
        assertEquals(28, big.shape.labelSp)
        assertEquals(38, big.shape.toneSp)
        assertEquals(14, big.shape.iconDp)
    }
}
