package com.fskeyboard.ime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLookTest {
    private val box = KeyBounds(0f, 0f, 100f, 60f)

    private fun cell(index: Int, row: Int = 0, width: Float = 40f) =
        KeyBounds(index * width, row * 60f, (index + 1) * width, (row + 1) * 60f)

    // ---- outlines ----

    @Test
    fun plainRoundNeedsNoPath() {
        assertTrue(KeyLook.isPlain(CornerKind.ROUND, Corners.ALL))
        assertFalse(KeyLook.isPlain(CornerKind.CUT, Corners.ALL))
        assertFalse(KeyLook.isPlain(CornerKind.LEAF, Corners.ALL))
        assertFalse(KeyLook.isPlain(CornerKind.ROUND, Corners(topLeft = false)))
    }

    @Test
    fun cutCornersAreStraightLines() {
        val radii = KeyLook.radii(CornerKind.CUT, 10f, 100f, 60f, 3f)
        val ops = KeyLook.outline(CornerKind.CUT, box, radii)
        assertTrue(ops.none { it is PathOp.Quad })
        assertEquals(PathOp.Move(10f, 0f), ops.first())
        assertEquals(PathOp.Close, ops.last())
        // Four sides and four cuts.
        assertEquals(8, ops.count { it is PathOp.Line })
    }

    @Test
    fun roundCornersUseQuads() {
        val radii = KeyLook.radii(CornerKind.ROUND, 10f, 100f, 60f, 3f)
        val ops = KeyLook.outline(CornerKind.ROUND, box, radii)
        assertEquals(4, ops.count { it is PathOp.Quad })
    }

    @Test
    fun leafRoundsTwoCornersAndKeepsTheOthersSmall() {
        val dp3 = 3f * 2f
        val radii = KeyLook.radii(CornerKind.LEAF, 20f, 100f, 60f, dp3)
        // top left and bottom right are big, top right and bottom left at most 3 dp.
        assertEquals(30f, radii[0], 0.001f)
        assertEquals(30f, radii[2], 0.001f)
        assertEquals(dp3, radii[1], 0.001f)
        assertEquals(dp3, radii[3], 0.001f)
    }

    @Test
    fun radiusNeverPassesHalfTheKey() {
        for (kind in CornerKind.values()) {
            val radii = KeyLook.radii(kind, 500f, 100f, 40f, 6f)
            for (r in radii) assertTrue("$kind $r", r <= 20f + 0.001f)
        }
    }

    @Test
    fun outlinesStayInsideTheBounds() {
        for (kind in CornerKind.values()) {
            val ops = KeyLook.outline(kind, box, KeyLook.radii(kind, 14f, box.width, box.height, 6f))
            for (op in ops) {
                val points = when (op) {
                    is PathOp.Move -> listOf(op.x to op.y)
                    is PathOp.Line -> listOf(op.x to op.y)
                    is PathOp.Quad -> listOf(op.cx to op.cy, op.x to op.y)
                    PathOp.Close -> emptyList()
                }
                for ((x, y) in points) {
                    assertTrue("$kind $x", x >= box.left - 0.001f && x <= box.right + 0.001f)
                    assertTrue("$kind $y", y >= box.top - 0.001f && y <= box.bottom + 0.001f)
                }
            }
        }
    }

    @Test
    fun cornersTheKeyDoesNotShapeStaySquare() {
        val radii = KeyLook.radii(CornerKind.ROUND, 10f, 100f, 60f, 3f, Corners(topRight = false, bottomRight = false))
        assertEquals(10f, radii[0], 0f)
        assertEquals(0f, radii[1], 0f)
        assertEquals(0f, radii[2], 0f)
        assertEquals(10f, radii[3], 0f)
    }

    // ---- zones ----

    @Test
    fun zhuyinKeysSortIntoFourZones() {
        assertEquals(KeyKind.INITIAL, KeyLook.bopomofoKind("ㄅ"))
        assertEquals(KeyKind.INITIAL, KeyLook.bopomofoKind("ㄙ"))
        assertEquals(KeyKind.MEDIAL, KeyLook.bopomofoKind("ㄧ"))
        assertEquals(KeyKind.MEDIAL, KeyLook.bopomofoKind("ㄩ"))
        assertEquals(KeyKind.FINAL, KeyLook.bopomofoKind("ㄚ"))
        assertEquals(KeyKind.FINAL, KeyLook.bopomofoKind("ㄦ"))
        assertEquals(KeyKind.TONE, KeyLook.bopomofoKind("ˇ"))
        assertEquals(KeyKind.FUNCTION, KeyLook.bopomofoKind("?"))
    }

    @Test
    fun lettersDigitsAndSymbolsAreSeparateKinds() {
        assertEquals(KeyKind.LETTER, KeyLook.characterKind('a'))
        assertEquals(KeyKind.DIGIT, KeyLook.characterKind('7'))
        assertEquals(KeyKind.SYMBOL, KeyLook.characterKind('#'))
        assertTrue(KeyKind.FUNCTION.alone)
        assertTrue(KeyKind.SPACE.alone)
        assertTrue(KeyKind.ENTER.alone)
        assertFalse(KeyKind.LETTER.alone)
    }

    @Test
    fun joinedRunsFollowKindAndRow() {
        val cells = listOf(
            JoinCell(KeyKind.LETTER, cell(0)),
            JoinCell(KeyKind.LETTER, cell(1)),
            JoinCell(KeyKind.LETTER, cell(2)),
            JoinCell(KeyKind.FUNCTION, cell(3)),
            JoinCell(KeyKind.FUNCTION, cell(4)),
            JoinCell(KeyKind.LETTER, cell(0, row = 1)),
        )
        val flags = KeyLook.joinFlags(cells)
        assertEquals(JoinFlags(left = false, right = true), flags[0])
        assertEquals(JoinFlags(left = true, right = true), flags[1])
        assertEquals(JoinFlags(left = true, right = false), flags[2])
        // Function keys stand alone, even next to each other.
        assertEquals(JoinFlags(left = false, right = false), flags[3])
        assertEquals(JoinFlags(left = false, right = false), flags[4])
        // A key on another row does not join.
        assertEquals(JoinFlags(left = false, right = false), flags[5])
    }

    @Test
    fun aGapBreaksAJoinedRun() {
        val cells = listOf(
            JoinCell(KeyKind.INITIAL, cell(0)),
            JoinCell(KeyKind.INITIAL, KeyBounds(60f, 0f, 100f, 60f)),
        )
        val flags = KeyLook.joinFlags(cells)
        assertFalse(flags[0].right)
        assertFalse(flags[1].left)
    }

    @Test
    fun differentZhuyinZonesDoNotJoin() {
        val cells = listOf(
            JoinCell(KeyKind.INITIAL, cell(0)),
            JoinCell(KeyKind.MEDIAL, cell(1)),
        )
        val flags = KeyLook.joinFlags(cells)
        assertFalse(flags[0].right)
        assertFalse(flags[1].left)
    }

    @Test
    fun joinedRunOnlyRoundsItsEnds() {
        val first = KeyLook.cornersOf(JoinFlags(left = false, right = true))
        assertTrue(first.topLeft && first.bottomLeft)
        assertFalse(first.topRight || first.bottomRight)
        val middle = KeyLook.cornersOf(JoinFlags(left = true, right = true))
        assertFalse(middle.topLeft || middle.topRight || middle.bottomLeft || middle.bottomRight)
    }

    // ---- gaps ----

    @Test
    fun anUnsetGapKeepsTheDefault() {
        assertEquals(12f, KeyLook.gapPx(-1, 12f, 2f), 0f)
        assertEquals(8f, KeyLook.gapPx(4, 12f, 2f), 0f)
        assertEquals(0f, KeyLook.gapPx(0, 12f, 2f), 0f)
    }

    @Test
    fun theFaceKeepsAtLeastHalfOfItsCell() {
        val face = KeyLook.face(box, KeyLayout.SPLIT, gapXPx = 500f, gapYPx = 500f)
        assertTrue(face.width >= box.width / 2f - 0.001f)
        assertTrue(face.height >= box.height / 2f - 0.001f)
    }

    @Test
    fun theDefaultGapDrawsTheSameFaceAsBefore() {
        val face = KeyLook.face(box, KeyLayout.SPLIT, gapXPx = 12f, gapYPx = 12f)
        assertEquals(KeyBounds(6f, 6f, 94f, 54f), face)
    }

    @Test
    fun gridAndJoinedFacesTouch() {
        assertEquals(box, KeyLook.face(box, KeyLayout.GRID, 12f, 12f))
        val joined = KeyLook.face(box, KeyLayout.JOINED, 12f, 12f, JoinFlags(left = true, right = true))
        assertEquals(0f, joined.left, 0f)
        assertEquals(100f, joined.right, 0f)
        assertEquals(6f, joined.top, 0f)
    }

    // ---- grid ----

    @Test
    fun aSharedGridLineIsDrawnOnce() {
        val cells = listOf(cell(0), cell(1))
        val edges = KeyLook.gridEdges(cells)
        assertTrue(edges[0].right)
        assertTrue(edges[1].left)
        val width = 2f
        val a = KeyLook.gridLines(cells[0], width, edges[0])
        val b = KeyLook.gridLines(cells[1], width, edges[1])
        val shared = cells[0].right
        // Only the left cell has a bar over the shared edge.
        assertEquals(1, a.count { it.left < shared && it.right > shared })
        assertEquals(0, b.count { it.left < shared && it.right > shared && it.width < 3f })
        // The bar over it is as thick as the line, not twice as thick.
        val bar = a.first { it.left < shared && it.right > shared }
        assertEquals(width, bar.width, 0.001f)
    }

    @Test
    fun aCellOverTwoOthersHasASharedBottom() {
        val top = KeyBounds(10f, 0f, 30f, 10f)
        val a = KeyBounds(0f, 10f, 20f, 20f)
        val b = KeyBounds(20f, 10f, 40f, 20f)
        val edges = KeyLook.gridEdges(listOf(top, a, b))
        assertTrue(edges[0].bottom)
        // Half of each lower cell has nothing above it.
        assertFalse(edges[1].top || edges[2].top)
        assertFalse(KeyLook.gridEdges(listOf(top, a))[0].bottom)
    }

    @Test
    fun outerGridLinesStayInsideTheCell() {
        val c = cell(0)
        val lines = KeyLook.gridLines(c, 2f, GridEdges(left = false, top = false, right = false, bottom = false))
        assertEquals(4, lines.size)
        for (line in lines) {
            assertTrue(line.left >= c.left && line.right <= c.right && line.top >= c.top && line.bottom <= c.bottom)
        }
    }

    // ---- depth ----

    @Test
    fun noShadowCostsNothing() {
        assertTrue(KeyLook.shadowLayers(0, 2f).isEmpty())
        assertNull(KeyLook.glossColors(0))
    }

    @Test
    fun shadowStaysWithinItsLimits() {
        val density = 2f
        for (percent in listOf(1, 50, 100)) {
            val layers = KeyLook.shadowLayers(percent, density)
            assertTrue(layers.isNotEmpty())
            val total = layers.sumOf { it.alpha.toDouble() }
            assertTrue(total <= KeyLook.SHADOW_MAX_ALPHA + 0.0001)
            for (layer in layers) {
                assertTrue(layer.dy >= KeyLook.SHADOW_MIN_DY_DP * density - 0.001f)
                assertTrue(layer.dy <= KeyLook.SHADOW_MAX_DY_DP * density + 0.001f)
                assertTrue(layer.grow <= KeyLook.SHADOW_MAX_BLUR_DP * density + 0.001f)
            }
        }
        assertEquals(3.5f * density, KeyLook.shadowLayers(100, density).first().dy, 0.001f)
    }

    @Test
    fun glossGoesWhiteClearBlack() {
        val colors = KeyLook.glossColors(100)!!
        assertEquals(3, colors.size)
        assertEquals(0xE6, colors[0] ushr 24)
        assertEquals(0x00, colors[1] ushr 24)
        assertEquals(0x73, colors[2] ushr 24)
        assertEquals(0x00FFFFFF, colors[0] and 0x00FFFFFF)
        assertEquals(0, colors[2] and 0x00FFFFFF)
        val half = KeyLook.glossColors(50)!!
        assertTrue((half[0] ushr 24) < (colors[0] ushr 24))
    }

    @Test
    fun capSideIsDarkerAndNightIsDarkerStill() {
        val face = 0xFFE0E0E0.toInt()
        val day = KeyLook.capSide(face, KeyLook.CAP_DARKEN_DAY)
        val night = KeyLook.capSide(face, KeyLook.CAP_DARKEN_NIGHT)
        assertTrue(luminance(day) < luminance(face))
        assertTrue(luminance(night) < luminance(day))
        assertNotEquals(face, day)
    }

    @Test
    fun capFaceAndSideFillTheCellExactly() {
        val cell = KeyBounds(0f, 0f, 80f, 50f)
        val l = KeyShape.layers(cell, KeyBorderStyle.BOTTOM, 5f, 10f, 2f, split = false)
        val under = l.under!!
        assertEquals(cell.bottom, under.bottom, 0.001f)
        assertEquals(l.face.bottom + 10f, under.bottom, 0.001f)
        assertEquals(cell.top, l.face.top, 0f)
    }

    @Test
    fun joinedKeysShareOneBorder() {
        val face = KeyBounds(0f, 0f, 40f, 40f)
        val line = KeyBounds(1f, 1f, 39f, 39f)
        val round = floatArrayOf(8f, 8f, 8f, 8f)
        val alone = KeyLook.borderLine(CornerKind.ROUND, line, round, JoinFlags(left = false, right = false), face)
        assertEquals(KeyLook.outline(CornerKind.ROUND, line, round), alone)
        // The first key of a run: nothing is drawn down its right side.
        val first = KeyLook.borderLine(CornerKind.ROUND, line, floatArrayOf(8f, 0f, 0f, 8f), JoinFlags(false, true), face)
        assertEquals(PathOp.Move(40f, 1f), first.first())
        assertEquals(PathOp.Line(40f, 39f), first.last())
        assertTrue(first.contains(PathOp.Quad(1f, 1f, 1f, 9f)))
        // The last key mirrors it.
        val last = KeyLook.borderLine(CornerKind.CUT, line, floatArrayOf(0f, 8f, 8f, 0f), JoinFlags(true, false), face)
        assertEquals(PathOp.Move(0f, 1f), last.first())
        assertEquals(PathOp.Line(0f, 39f), last.last())
        assertTrue(last.contains(PathOp.Line(39f, 9f)))
        // A key in the middle has only a top and a bottom line.
        val middle = KeyLook.borderLine(CornerKind.ROUND, line, FloatArray(4), JoinFlags(true, true), face)
        assertEquals(
            listOf(PathOp.Move(0f, 1f), PathOp.Line(40f, 1f), PathOp.Move(0f, 39f), PathOp.Line(40f, 39f)),
            middle,
        )
    }

    @Test
    fun strongGlossIsFixedForDarkAndLightText() {
        for (night in listOf(false, true)) {
            val base = ThemeSpec.of(KeyboardTheme.paper())
            val spec = base.copy(shape = base.shape.copy(keyGlossPercent = 100))
            val samples = listOf(spec.side(night).background)
            val fixed = ThemeLegibility.fix(spec, night, samples)
            assertTrue(ThemeLegibility.keys(fixed, night, samples) >= ThemeLegibility.THRESHOLD)
        }
        assertEquals(listOf(0xFF123456.toInt()), KeyLook.glossed(0xFF123456.toInt(), 0))
    }
}
