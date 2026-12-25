package com.fskeyboard.ime.ui

import com.fskeyboard.ime.candidate.ReadingCaret
import com.fskeyboard.ime.settings.ThemeEditorRules
import com.fskeyboard.ime.settings.ThemeEdits
import com.fskeyboard.ime.settings.ThemeItem
import com.fskeyboard.ime.settings.ThemeSection
import com.fskeyboard.ime.settings.ThemeTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateLookTest {
    private val paper = ThemeSpec.of(KeyboardTheme.paper())

    // Old saves

    @Test
    fun oldThemeHasTheStockLook() {
        val shape = paper.shape
        assertEquals(CandidateLook.STOCK, shape.candidateLook)
        assertEquals(CandidateStyle.CHIP, shape.candidateStyle)
        assertEquals(CandidateLook.BAR_UNSET, shape.candidateBarDp)
        assertEquals(18, shape.candidateSp)
        assertEquals(8, shape.candidateCornerDp)
        assertEquals(ReadingPlace.BUBBLE, shape.readingPlace)
        assertFalse(shape.bubbleOwn)
        assertTrue(shape.idleTools.isEmpty())
        assertNull(CandidateLook.STOCK.requestedBarDp())
    }

    @Test
    fun saveWithoutTheNewFieldsReadsAsBefore() {
        val keep = setOf(
            "candidateStyle", "candidateBarDp", "candidateSp", "candidateFirstBig", "candidateCornerDp",
            "readingPlace", "bubbleOwn", "idleTools", "l.bubbleFill", "l.bubbleText", "d.bubbleFill", "d.bubbleText",
        )
        val old = ThemeSpecCodec.fields(paper).filterKeys { it !in keep }
        val lines = listOf("v=1") + old.map { "${it.key}=${it.value}" }
        assertEquals(paper, ThemeSpec.decode(lines.joinToString("\n")))
    }

    @Test
    fun bubbleColorsOfAnOldSaveFollowTheCandidateColors() {
        val own = ThemeSpecCodec.fields(paper).filterKeys { !it.endsWith("bubbleFill") && !it.endsWith("bubbleText") }
        val tinted = own.toMutableMap().also { it["l.candidateUnselected"] = "123456"; it["l.candidateText"] = "FEDCBA" }
        val decoded = ThemeSpecCodec.fromFields(tinted, paper)!!
        assertEquals(decoded.light.candidateUnselected, decoded.light.bubbleFill)
        assertEquals(decoded.light.candidateText, decoded.light.bubbleText)
    }

    @Test
    fun newFieldsRoundTrip() {
        val shape = paper.shape.copy(
            candidateStyle = CandidateStyle.LINE,
            candidateBarDp = 52,
            candidateSp = 22,
            candidateFirstBig = true,
            candidateCornerDp = 14,
            readingPlace = ReadingPlace.BAR,
            bubbleOwn = true,
            idleTools = listOf(IdleTool.VOICE, IdleTool.EMOJI, IdleTool.HIDE),
        )
        val spec = paper.copy(
            shape = shape,
            light = paper.light.copy(bubbleFill = 0xFF223344.toInt(), bubbleText = 0xFFEEDDCC.toInt()),
        )
        assertEquals(spec, ThemeSpec.decode(spec.encode()))
    }

    @Test
    fun outOfRangeValuesAreClamped() {
        val shape = paper.shape.copy(
            candidateBarDp = 5,
            candidateSp = 90,
            candidateCornerDp = 99,
            idleTools = IdleTool.values().toList() + IdleTool.values().toList(),
        ).clamped()
        assertEquals(CandidateLook.BAR_MIN_DP, shape.candidateBarDp)
        assertEquals(CandidateLook.SP_MAX, shape.candidateSp)
        assertEquals(CandidateLook.CORNER_MAX_DP, shape.candidateCornerDp)
        assertEquals(IdleTools.MAX, shape.idleTools.size)
        assertEquals(CandidateLook.BAR_UNSET, paper.shape.copy(candidateBarDp = -7).clamped().candidateBarDp)
    }

    // Look

    @Test
    fun firstBigAddsFiveSpAndBold() {
        val look = CandidateLook(firstBig = true, sp = 20)
        assertEquals(25f, look.textSp(0), 0f)
        assertEquals(20f, look.textSp(1), 0f)
        assertTrue(look.bold(0))
        assertFalse(look.bold(1))
        assertFalse(CandidateLook().bold(0))
    }

    @Test
    fun plainStyleBoldsTheFirstWord() {
        assertTrue(CandidateLook(style = CandidateStyle.PLAIN).bold(0))
        assertFalse(CandidateLook(style = CandidateStyle.PLAIN).bold(1))
    }

    @Test
    fun aSetBarHeightAlwaysHoldsTheBiggestText() {
        val look = CandidateLook(barDp = 38, sp = 26, firstBig = true)
        assertTrue(look.requestedBarDp()!! >= CandidateRules.neededBarDp(look))
        assertTrue(look.requestedBarDp()!! > 38)
        assertEquals(50, CandidateLook(barDp = 50).requestedBarDp()!!)
    }

    @Test
    fun barNeverShrinksForTools() {
        val stock = CandidateLook.STOCK
        assertEquals(40, CandidateRules.barMinDp(stock, hasTools = false))
        assertEquals(44, CandidateRules.barMinDp(stock, hasTools = true))
        assertEquals(60, CandidateRules.barMinDp(CandidateLook(barDp = 60), hasTools = true))
    }

    @Test
    fun cellsGrowWithTheText() {
        assertEquals(44, CandidateRules.cellDp(CandidateLook.STOCK))
        assertTrue(CandidateRules.cellDp(CandidateLook(sp = 26)) > 44)
        assertEquals(20f, CandidateRules.panelSp(CandidateLook.STOCK), 0f)
        assertEquals(28f, CandidateRules.panelSp(CandidateLook(sp = 26)), 0f)
    }

    // Text color rules

    @Test
    fun onlyTheChipHasItsOwnBackdrop() {
        val face = 0xFFAA0000.toInt()
        val bar = 0xFF00AA00.toInt()
        assertEquals(face, CandidateRules.textBackdrop(CandidateStyle.CHIP, face, bar))
        for (style in listOf(CandidateStyle.LINE, CandidateStyle.DIVIDER, CandidateStyle.PLAIN)) {
            assertEquals(bar, CandidateRules.textBackdrop(style, face, bar))
        }
    }

    @Test
    fun clearBarUsesTheSamplesBehindIt() {
        val faces = listOf(1, 2)
        assertEquals(faces, CandidateRules.backdrops(CandidateStyle.CHIP, faces, 9, true, listOf(5)))
        assertEquals(listOf(5, 6), CandidateRules.backdrops(CandidateStyle.PLAIN, faces, 9, true, listOf(5, 6)))
        assertEquals(listOf(9), CandidateRules.backdrops(CandidateStyle.PLAIN, faces, 9, false, listOf(5, 6)))
        assertEquals(listOf(9), CandidateRules.backdrops(CandidateStyle.LINE, faces, 9, true, emptyList()))
    }

    @Test
    fun textWithoutABoxIsCheckedAgainstTheBar() {
        // White text on a white bar fails in a box-less style even though the chip face is dark.
        val side = paper.light.copy(
            candidateBar = 0xFFFFFFFF.toInt(),
            candidateText = 0xFFFFFFFF.toInt(),
            candidateUnselected = 0xFF000000.toInt(),
            candidateSelected = 0xFF000000.toInt(),
        )
        val chip = paper.copy(light = side)
        val plain = chip.copy(shape = chip.shape.copy(candidateStyle = CandidateStyle.PLAIN))
        val samples = listOf(0xFFFFFFFF.toInt())
        assertTrue(ThemeLegibility.candidates(chip, false, samples) >= ThemeLegibility.THRESHOLD)
        assertTrue(ThemeLegibility.candidates(plain, false, samples) < ThemeLegibility.THRESHOLD)
    }

    @Test
    fun fixMakesEveryStylePass() {
        val bad = paper.light.copy(
            candidateBar = 0xFF808080.toInt(),
            candidateText = 0xFF858585.toInt(),
            candidateUnselected = 0xFF808080.toInt(),
            candidateSelected = 0xFF808080.toInt(),
        )
        for (style in CandidateStyle.values()) {
            val spec = paper.copy(light = bad, shape = paper.shape.copy(candidateStyle = style))
            val fixed = ThemeLegibility.fix(spec, false, listOf(bad.background))
            assertTrue("style $style", ThemeLegibility.candidates(fixed, false, listOf(bad.background)) >= ThemeLegibility.THRESHOLD)
        }
    }

    @Test
    fun ownBubbleColorsAreChecked() {
        val spec = paper.copy(
            shape = paper.shape.copy(bubbleOwn = true),
            light = paper.light.copy(bubbleFill = 0xFF777777.toInt(), bubbleText = 0xFF787878.toInt()),
        )
        val samples = listOf(paper.light.background)
        assertTrue(ThemeLegibility.candidates(spec, false, samples) < ThemeLegibility.THRESHOLD)
        val fixed = ThemeLegibility.fix(spec, false, samples)
        assertTrue(ThemeLegibility.candidates(fixed, false, samples) >= ThemeLegibility.THRESHOLD)
        // Followed colors are not checked on their own, and neither are bubbles that are not shown.
        val off = spec.copy(shape = spec.shape.copy(bubbleOwn = false))
        assertTrue(ThemeLegibility.candidates(off, false, samples) >= ThemeLegibility.THRESHOLD)
    }

    @Test
    fun bubbleColorsFollowTheCandidateColorsUntilChosen() {
        val edited = ThemeEdits.candidateUnselected(paper, night = false, color = 0xFF334455.toInt())
        assertEquals(0xFF334455.toInt(), edited.light.bubbleFill)
        val chosen = ThemeEdits.bubbleFill(paper, night = false, color = 0xFF112233.toInt())
        val later = ThemeEdits.candidateUnselected(chosen, night = false, color = 0xFF334455.toInt())
        assertEquals(0xFF112233.toInt(), later.light.bubbleFill)
    }

    @Test
    fun bubbleKeepsStockColorsUntilItsSwitchIsOn() {
        val colored = paper.copy(light = paper.light.copy(bubbleFill = 0xFF010203.toInt(), bubbleText = 0xFF040506.toInt()))
        val other = paper.copy(light = paper.light.copy(bubbleFill = 0xFF0A0B0C.toInt(), bubbleText = 0xFF0D0E0F.toInt()))
        assertEquals(colored.panelColors(false), other.panelColors(false))
        val own = colored.copy(shape = colored.shape.copy(bubbleOwn = true))
        assertEquals(0xFF010203.toInt(), own.panelColors(false).bubbleFill and 0xFFFFFF or 0xFF000000.toInt())
        assertEquals(0xFF040506.toInt(), own.panelColors(false).bubbleText)
    }

    // Reading in the bar

    @Test
    fun longReadingKeepsItsEndAndLosesItsStart() {
        assertEquals("ㄋㄧˇ", CandidateRules.readingForBar("ㄋㄧˇ"))
        val long = "ㄨㄛˇㄕˋㄒㄩㄝˊㄕㄥ"
        val cut = CandidateRules.readingForBar(long, max = 5)
        assertEquals(5, cut.length)
        assertTrue(cut.startsWith("…"))
        assertTrue(long.endsWith(cut.drop(1)))
    }

    @Test
    fun aCaretInALongReadingKeepsThePartAroundIt() {
        val long = "ㄨㄛˇㄕˋㄒㄩㄝˊㄕㄥ"
        for (caret in 0..long.length) {
            val (cut, at) = CandidateRules.readingAroundCaret(long, caret)
            assertEquals(CandidateRules.READING_MAX_CHARS, cut.length)
            if (at!! > 0 && cut[at - 1] != '…') assertEquals(long[caret - 1], cut[at - 1])
            if (at < cut.length && cut[at] != '…') assertEquals(long[caret], cut[at])
        }
        assertEquals("…ㄕˋㄒㄩㄝˊ…" to 4, CandidateRules.readingAroundCaret(long, 6))
        assertEquals("ㄋㄧˇ" to 1, CandidateRules.readingAroundCaret("ㄋㄧˇ", 1))
        assertEquals(CandidateRules.readingForBar(long) to null, CandidateRules.readingAroundCaret(long, null))
    }

    @Test
    fun aLongReadingMovesSoTheCaretIsSeen() {
        assertEquals(0f, ReadingCaret.shift(80f, 100f, 80f))
        assertEquals(0f, ReadingCaret.shift(200f, 100f, 0f))
        assertEquals(100f, ReadingCaret.shift(200f, 100f, 190f))
        assertEquals(60f, ReadingCaret.shift(200f, 100f, 120f), 0.01f)
    }

    @Test
    fun readingPlaceDecidesWhoShowsIt() {
        assertTrue(CandidateRules.bubbleShown(ReadingPlace.BUBBLE))
        assertFalse(CandidateRules.bubbleShown(ReadingPlace.BAR))
        assertFalse(CandidateRules.bubbleShown(ReadingPlace.OFF))
        assertTrue(CandidateRules.barReadingShown(ReadingPlace.BAR, "ㄋ"))
        assertFalse(CandidateRules.barReadingShown(ReadingPlace.BAR, ""))
        assertFalse(CandidateRules.barReadingShown(ReadingPlace.BUBBLE, "ㄋ"))
        assertFalse(CandidateRules.barReadingShown(ReadingPlace.OFF, "ㄋ"))
    }

    // Tools

    @Test
    fun toolsAreAddedInOrderAndTakenOutByAnotherTap() {
        var list = emptyList<IdleTool>()
        list = IdleTools.toggle(list, IdleTool.VOICE)
        list = IdleTools.toggle(list, IdleTool.EMOJI)
        assertEquals(listOf(IdleTool.VOICE, IdleTool.EMOJI), list)
        list = IdleTools.toggle(list, IdleTool.VOICE)
        assertEquals(listOf(IdleTool.EMOJI), list)
    }

    @Test
    fun theListStopsAtSix() {
        val all = IdleTool.values().take(IdleTools.MAX)
        assertEquals(IdleTools.MAX, all.size)
        // There are more tools than places. One more does not get in.
        val seventh = IdleTool.values().first { it !in all }
        assertEquals(all, IdleTools.toggle(all, seventh))
        assertEquals(all, all.fold(emptyList<IdleTool>()) { acc, t -> IdleTools.toggle(acc, t) })
        // A full list still lets a tool go, and cleaning never keeps more than six.
        assertEquals(IdleTools.MAX - 1, IdleTools.toggle(all, IdleTool.EMOJI).size)
        assertEquals(IdleTools.MAX, IdleTools.clean(all + all).size)
    }

    @Test
    fun toolsEncodeAndDecode() {
        val list = listOf(IdleTool.HIDE, IdleTool.EMOJI, IdleTool.VOICE)
        assertEquals("HIDE,EMOJI,VOICE", IdleTools.encode(list))
        assertEquals(list, IdleTools.decode(IdleTools.encode(list)))
        assertTrue(IdleTools.decode("").isEmpty())
        assertTrue(IdleTools.decode(null).isEmpty())
        assertEquals(listOf(IdleTool.EMOJI), IdleTools.decode("NOPE, EMOJI ,EMOJI"))
        assertEquals(IdleTools.MAX, IdleTools.decode(IdleTool.values().joinToString(",") { it.name } + ",EMOJI").size)
    }

    @Test
    fun editorToggleAddsAndRemoves() {
        val added = ThemeEdits.toggleIdleTool(paper, IdleTool.CLIPBOARD)
        assertEquals(listOf(IdleTool.CLIPBOARD), added.shape.idleTools)
        assertEquals(paper, ThemeEdits.toggleIdleTool(added, IdleTool.CLIPBOARD))
    }

    @Test
    fun passwordFieldDropsClipboardAndVoice() {
        val all = IdleTool.values().toList()
        val shown = IdleTools.visible(all, password = true, handwritingOn = true)
        assertFalse(shown.contains(IdleTool.CLIPBOARD))
        assertFalse(shown.contains(IdleTool.VOICE))
        assertTrue(shown.contains(IdleTool.EMOJI))
        assertEquals(all, IdleTools.visible(all, password = false, handwritingOn = true))
    }

    @Test
    fun handwritingOffHidesItsTool() {
        val shown = IdleTools.visible(IdleTool.values().toList(), password = false, handwritingOn = false)
        assertFalse(shown.contains(IdleTool.HANDWRITING))
    }

    @Test
    fun toolsShowOnlyWhenTheRowHasNothingElse() {
        val tools = listOf(IdleTool.EMOJI)
        fun show(
            candidatesEmpty: Boolean = true,
            messageEmpty: Boolean = true,
            inline: Boolean = false,
            composing: Boolean = false,
        ) = IdleTools.showing(tools, candidatesEmpty, messageEmpty, inline, composing)
        assertTrue(show())
        assertFalse(show(candidatesEmpty = false))
        assertFalse(show(messageEmpty = false))
        assertFalse(show(inline = true))
        assertFalse(show(composing = true))
        assertFalse(IdleTools.showing(emptyList(), true, true, false, false))
    }

    // Editor

    @Test
    fun styleSectionsShowOnlyWhatApplies() {
        val chip = ThemeEditorRules.items(ThemeSection.CANDIDATES_STYLE, paper.shape)
        assertTrue(chip.contains(ThemeItem.CANDIDATE_CORNER))
        val line = ThemeEditorRules.items(ThemeSection.CANDIDATES_STYLE, paper.shape.copy(candidateStyle = CandidateStyle.LINE))
        assertFalse(line.contains(ThemeItem.CANDIDATE_CORNER))
        assertTrue(line.containsAll(listOf(ThemeItem.CANDIDATE_STYLE, ThemeItem.CANDIDATE_BAR_DP, ThemeItem.CANDIDATE_SP, ThemeItem.CANDIDATE_FIRST_BIG)))
    }

    @Test
    fun bubbleRowsShowOnlyForTheFloatingBubble() {
        fun items(place: ReadingPlace, own: Boolean) =
            ThemeEditorRules.items(ThemeSection.CANDIDATES_READING, paper.shape.copy(readingPlace = place, bubbleOwn = own))
        assertEquals(listOf(ThemeItem.READING_PLACE, ThemeItem.BUBBLE_OWN), items(ReadingPlace.BUBBLE, false))
        assertEquals(
            listOf(ThemeItem.READING_PLACE, ThemeItem.BUBBLE_OWN, ThemeItem.BUBBLE_FILL, ThemeItem.BUBBLE_TEXT),
            items(ReadingPlace.BUBBLE, true),
        )
        assertEquals(listOf(ThemeItem.READING_PLACE), items(ReadingPlace.BAR, true))
        assertEquals(listOf(ThemeItem.READING_PLACE), items(ReadingPlace.OFF, true))
    }

    @Test
    fun previewDropsToIdleOnTheToolsPage() {
        assertTrue(ThemeEditorRules.previewIdle(ThemeTab.CANDIDATES, ThemeSection.CANDIDATES_TOOLS))
        assertFalse(ThemeEditorRules.previewIdle(ThemeTab.CANDIDATES, ThemeSection.CANDIDATES_COLORS))
        assertFalse(ThemeEditorRules.previewIdle(ThemeTab.KEYS, ThemeSection.CANDIDATES_TOOLS))
        assertFalse(ThemeEditorRules.previewIdle(ThemeTab.CANDIDATES, null))
    }

    @Test
    fun chromeCarriesTheLook() {
        assertEquals(CandidateLook.STOCK, paper.candidateChrome(false).look)
        val spec = paper.copy(shape = paper.shape.copy(candidateStyle = CandidateStyle.DIVIDER, candidateSp = 24))
        assertEquals(CandidateStyle.DIVIDER, spec.candidateChrome(true).look.style)
        assertEquals(24, spec.candidateChrome(true).look.sp)
    }
}
