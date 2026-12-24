package com.fskeyboard.ime.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One step of a key outline. The keyboard turns a list of these into a Path when it lays out. */
internal sealed interface PathOp {
    data class Move(val x: Float, val y: Float) : PathOp
    data class Line(val x: Float, val y: Float) : PathOp
    data class Quad(val cx: Float, val cy: Float, val x: Float, val y: Float) : PathOp
    data object Close : PathOp
}

/** Which corners of a key are shaped. A joined key keeps square corners where it touches the next. */
internal data class Corners(
    val topLeft: Boolean = true,
    val topRight: Boolean = true,
    val bottomRight: Boolean = true,
    val bottomLeft: Boolean = true,
) {
    val all: Boolean get() = topLeft && topRight && bottomRight && bottomLeft

    companion object {
        val ALL = Corners()
    }
}

/** The kind a key has for the joined layout and for zone colors. */
internal enum class KeyKind {
    INITIAL, MEDIAL, FINAL, TONE, LETTER, DIGIT, SYMBOL, FUNCTION, SPACE, ENTER;

    /** Keys that never join with a neighbor. */
    val alone: Boolean get() = this == FUNCTION || this == SPACE || this == ENTER
}

internal data class JoinCell(val kind: KeyKind, val bounds: KeyBounds)

internal data class JoinFlags(val left: Boolean, val right: Boolean)

internal data class GridEdges(val left: Boolean, val top: Boolean, val right: Boolean, val bottom: Boolean)

/** One soft layer of a key shadow: the shape grows by [grow] px, moves down [dy] px, and has [alpha]. */
internal data class ShadowLayer(val dy: Float, val grow: Float, val alpha: Float)

/** No Android types, so the unit tests run it on the JVM. */
internal object KeyLook {
    /** The gap the keyboard has always drawn between two keys. */
    const val DEFAULT_GAP_DP = 6
    const val GRID_MIN_LINE_DP = 0.7f
    const val CAP_DARKEN_DAY = 0.28f
    const val CAP_DARKEN_NIGHT = 0.45f

    /** A joined key's divider is the label color at this share. */
    const val JOIN_LINE_PERCENT = 22

    /** The bare layout shows this much face under a finger. */
    const val BARE_CORNER_DP = 8f
    const val LEAF_SMALL_MAX_DP = 3f
    const val SHADOW_LAYERS = 3
    const val SHADOW_MIN_DY_DP = 1f
    const val SHADOW_MAX_DY_DP = 3.5f
    const val SHADOW_MAX_BLUR_DP = 4f
    const val SHADOW_MAX_ALPHA = 0.45f
    const val GLOSS_TOP_ALPHA = 0.9f
    const val GLOSS_BOTTOM_ALPHA = 0.45f

    private const val EDGE_TOLERANCE = 0.5f

    // ---------------------------------------------------------------
    // Zones
    // ---------------------------------------------------------------

    private const val INITIALS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙ"
    private const val MEDIALS = "ㄧㄨㄩ"
    private const val FINALS = "ㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦ"
    private const val TONES = "˙ˊˇˋˉ"

    /** The kind of a zhuyin key from its glyph. A glyph this does not know is a function key. */
    fun bopomofoKind(label: String): KeyKind {
        val c = label.firstOrNull() ?: return KeyKind.FUNCTION
        return when {
            INITIALS.indexOf(c) >= 0 -> KeyKind.INITIAL
            MEDIALS.indexOf(c) >= 0 -> KeyKind.MEDIAL
            FINALS.indexOf(c) >= 0 -> KeyKind.FINAL
            TONES.indexOf(c) >= 0 -> KeyKind.TONE
            else -> KeyKind.FUNCTION
        }
    }

    /** Letters, digits and symbols each make a row of their own kind. */
    fun characterKind(c: Char): KeyKind = when {
        c.isLetter() -> KeyKind.LETTER
        c.isDigit() -> KeyKind.DIGIT
        else -> KeyKind.SYMBOL
    }

    /**
     * Which keys are joined to their left and right neighbor. A neighbor counts when it is on the
     * same row (same top and bottom), touches this key, has the same kind, and neither is alone.
     */
    fun joinFlags(cells: List<JoinCell>): List<JoinFlags> {
        return cells.mapIndexed { index, cell ->
            var left = false
            var right = false
            if (!cell.kind.alone) {
                for (other in cells.indices) {
                    if (other == index) continue
                    val o = cells[other]
                    if (o.kind != cell.kind) continue
                    if (abs(o.bounds.top - cell.bounds.top) > EDGE_TOLERANCE) continue
                    if (abs(o.bounds.bottom - cell.bounds.bottom) > EDGE_TOLERANCE) continue
                    if (abs(o.bounds.right - cell.bounds.left) <= EDGE_TOLERANCE) left = true
                    if (abs(o.bounds.left - cell.bounds.right) <= EDGE_TOLERANCE) right = true
                }
            }
            JoinFlags(left, right)
        }
    }

    /** The corners a key shapes in the joined layout. */
    fun cornersOf(flags: JoinFlags): Corners = Corners(
        topLeft = !flags.left,
        topRight = !flags.right,
        bottomRight = !flags.right,
        bottomLeft = !flags.left,
    )

    // ---------------------------------------------------------------
    // Space between keys
    // ---------------------------------------------------------------

    /** The gap in px. A negative setting keeps [defaultPx]. */
    fun gapPx(settingDp: Int, defaultPx: Float, density: Float): Float =
        if (settingDp < 0) defaultPx else settingDp * density

    /** What one side gives up for a total gap of [gapPx]. The face keeps at least half of [size]. */
    fun sideInset(gapPx: Float, size: Float): Float = min(max(gapPx, 0f) / 2f, max(size, 0f) * 0.25f)

    /**
     * The visible face of a key whose touch cell is [box]. Only the drawing shrinks, the touch
     * cell does not. A grid key fills its cell. A joined key has no gap on a side it shares.
     */
    fun face(
        box: KeyBounds,
        layout: KeyLayout,
        gapXPx: Float,
        gapYPx: Float,
        flags: JoinFlags = JoinFlags(left = false, right = false),
    ): KeyBounds {
        if (layout == KeyLayout.GRID) return box
        val ix = sideInset(gapXPx, box.width)
        val iy = sideInset(gapYPx, box.height)
        val joined = layout == KeyLayout.JOINED
        return KeyBounds(
            left = if (joined && flags.left) box.left else box.left + ix,
            top = box.top + iy,
            right = if (joined && flags.right) box.right else box.right - ix,
            bottom = box.bottom - iy,
        )
    }

    // ---------------------------------------------------------------
    // Grid
    // ---------------------------------------------------------------

    /** Which sides of each cell have other cells that together cover the whole side. */
    fun gridEdges(cells: List<KeyBounds>): List<GridEdges> {
        return cells.mapIndexed { index, c ->
            val others = cells.filterIndexed { i, _ -> i != index }
            fun rows(touching: List<KeyBounds>) = covered(touching.map { it.top to it.bottom }, c.top, c.bottom)
            fun columns(touching: List<KeyBounds>) = covered(touching.map { it.left to it.right }, c.left, c.right)
            GridEdges(
                left = rows(others.filter { abs(it.right - c.left) <= EDGE_TOLERANCE }),
                top = columns(others.filter { abs(it.bottom - c.top) <= EDGE_TOLERANCE }),
                right = rows(others.filter { abs(it.left - c.right) <= EDGE_TOLERANCE }),
                bottom = columns(others.filter { abs(it.top - c.bottom) <= EDGE_TOLERANCE }),
            )
        }
    }

    /** True when [spans] leave no gap between [from] and [to]. A key can sit over two others. */
    private fun covered(spans: List<Pair<Float, Float>>, from: Float, to: Float): Boolean {
        var reached = from
        for ((start, end) in spans.sortedBy { it.first }) {
            if (start > reached + EDGE_TOLERANCE) break
            reached = max(reached, end)
        }
        return spans.isNotEmpty() && reached >= to - EDGE_TOLERANCE
    }

    /**
     * The lines of one grid cell as filled bars, so a line shared with a neighbor is drawn once.
     * A cell draws its right and bottom line centered on the shared edge, and its left and top
     * line only when nothing sits there. An outer line is kept inside the cell.
     */
    fun gridLines(cell: KeyBounds, widthPx: Float, edges: GridEdges): List<KeyBounds> {
        val w = min(max(widthPx, 0f), min(cell.width, cell.height) / 2f)
        val half = w / 2f
        val out = ArrayList<KeyBounds>(4)
        if (!edges.top) out += KeyBounds(cell.left, cell.top, cell.right, cell.top + w)
        out += if (edges.bottom) {
            KeyBounds(cell.left, cell.bottom - half, cell.right, cell.bottom + half)
        } else {
            KeyBounds(cell.left, cell.bottom - w, cell.right, cell.bottom)
        }
        if (!edges.left) out += KeyBounds(cell.left, cell.top, cell.left + w, cell.bottom)
        out += if (edges.right) {
            KeyBounds(cell.right - half, cell.top, cell.right + half, cell.bottom)
        } else {
            KeyBounds(cell.right - w, cell.top, cell.right, cell.bottom)
        }
        return out
    }

    /** The thin divider at the right end of a joined key, kept inside that key's face. */
    fun seam(face: KeyBounds, widthPx: Float): KeyBounds =
        KeyBounds(face.right - max(widthPx, 1f), face.top, face.right, face.bottom)

    // ---------------------------------------------------------------
    // Corners
    // ---------------------------------------------------------------

    /**
     * Radius of each corner as [top left, top right, bottom right, bottom left]. [radius] is the
     * round corner of the theme. A cut uses it as the length of the cut. A leaf rounds the top
     * left and bottom right by half again as much and the other two by at most [smallMaxPx].
     * A corner the key does not shape is 0.
     */
    fun radii(
        kind: CornerKind,
        radius: Float,
        width: Float,
        height: Float,
        smallMaxPx: Float,
        corners: Corners = Corners.ALL,
    ): FloatArray {
        val half = min(width, height) / 2f
        val base = radius.coerceIn(0f, max(half, 0f))
        val big: Float
        val small: Float
        if (kind == CornerKind.LEAF) {
            big = min(base * 1.5f, max(half, 0f))
            small = min(base, max(smallMaxPx, 0f))
        } else {
            big = base
            small = base
        }
        return floatArrayOf(
            if (corners.topLeft) big else 0f,
            if (corners.topRight) small else 0f,
            if (corners.bottomRight) big else 0f,
            if (corners.bottomLeft) small else 0f,
        )
    }

    /** Smaller radii for a line drawn [by] px inside the face. */
    fun shrunk(radii: FloatArray, by: Float): FloatArray =
        FloatArray(radii.size) { (radii[it] - by).coerceAtLeast(0f) }

    /** True when drawRoundRect draws this key exactly: round corners, all shaped. */
    fun isPlain(kind: CornerKind, corners: Corners): Boolean = kind == CornerKind.ROUND && corners.all

    /** The outline of [b] with [radii] as [top left, top right, bottom right, bottom left]. */
    fun outline(kind: CornerKind, b: KeyBounds, radii: FloatArray): List<PathOp> {
        val cut = kind == CornerKind.CUT
        val tl = radii[0]
        val tr = radii[1]
        val br = radii[2]
        val bl = radii[3]
        val ops = ArrayList<PathOp>(14)
        ops += PathOp.Move(b.left + tl, b.top)
        ops += PathOp.Line(b.right - tr, b.top)
        if (tr > 0f) {
            ops += if (cut) PathOp.Line(b.right, b.top + tr) else PathOp.Quad(b.right, b.top, b.right, b.top + tr)
        }
        ops += PathOp.Line(b.right, b.bottom - br)
        if (br > 0f) {
            ops += if (cut) PathOp.Line(b.right - br, b.bottom) else PathOp.Quad(b.right, b.bottom, b.right - br, b.bottom)
        }
        ops += PathOp.Line(b.left + bl, b.bottom)
        if (bl > 0f) {
            ops += if (cut) PathOp.Line(b.left, b.bottom - bl) else PathOp.Quad(b.left, b.bottom, b.left, b.bottom - bl)
        }
        ops += PathOp.Line(b.left, b.top + tl)
        if (tl > 0f) {
            ops += if (cut) PathOp.Line(b.left + tl, b.top) else PathOp.Quad(b.left, b.top, b.left + tl, b.top)
        }
        ops += PathOp.Close
        return ops
    }

    /**
     * The border line of a key. A joined key leaves out the sides it shares, so a run of keys
     * has one border around it. [line] is inside [face] by half the line width; on a shared side
     * the line runs on to the edge of the face to meet the next key's line.
     */
    fun borderLine(kind: CornerKind, line: KeyBounds, radii: FloatArray, flags: JoinFlags, face: KeyBounds): List<PathOp> {
        if (!flags.left && !flags.right) return outline(kind, line, radii)
        val left = if (flags.left) face.left else line.left
        val right = if (flags.right) face.right else line.right
        if (flags.left && flags.right) {
            return listOf(
                PathOp.Move(left, line.top),
                PathOp.Line(right, line.top),
                PathOp.Move(left, line.bottom),
                PathOp.Line(right, line.bottom),
            )
        }
        val cut = kind == CornerKind.CUT
        // From the shared side along the top, around the free end, and back along the bottom.
        val from = if (flags.right) right else left
        val end = if (flags.right) left else right
        val toward = if (flags.right) 1f else -1f
        val top = if (flags.right) radii[0] else radii[1]
        val bottom = if (flags.right) radii[3] else radii[2]
        val ops = ArrayList<PathOp>(6)
        ops += PathOp.Move(from, line.top)
        ops += PathOp.Line(end + toward * top, line.top)
        if (top > 0f) {
            ops += if (cut) PathOp.Line(end, line.top + top) else PathOp.Quad(end, line.top, end, line.top + top)
        }
        ops += PathOp.Line(end, line.bottom - bottom)
        if (bottom > 0f) {
            ops += if (cut) {
                PathOp.Line(end + toward * bottom, line.bottom)
            } else {
                PathOp.Quad(end, line.bottom, end + toward * bottom, line.bottom)
            }
        }
        ops += PathOp.Line(from, line.bottom)
        return ops
    }

    // ---------------------------------------------------------------
    // Depth
    // ---------------------------------------------------------------

    /**
     * Soft layers for the shadow, from the widest to the narrowest. Empty at 0, so a flat theme
     * pays nothing. The shadow moves down 1 to 3.5 dp, blurs up to 4 dp and is 45% black at most.
     */
    fun shadowLayers(percent: Int, density: Float): List<ShadowLayer> {
        val p = percent.coerceIn(0, 100) / 100f
        if (p <= 0f) return emptyList()
        val dy = (SHADOW_MIN_DY_DP + (SHADOW_MAX_DY_DP - SHADOW_MIN_DY_DP) * p) * density
        val blur = SHADOW_MAX_BLUR_DP * p * density
        val each = SHADOW_MAX_ALPHA * p / SHADOW_LAYERS
        return (0 until SHADOW_LAYERS).map { i ->
            val share = (SHADOW_LAYERS - i).toFloat() / SHADOW_LAYERS
            ShadowLayer(dy = dy, grow = blur * share, alpha = each)
        }
    }

    /** Gloss gradient colors, top to bottom: white, clear, black. Empty at 0. */
    fun glossColors(percent: Int): IntArray? {
        val p = percent.coerceIn(0, 100) / 100f
        if (p <= 0f) return null
        val top = ((GLOSS_TOP_ALPHA * p * 255f) + 0.5f).toInt().coerceIn(0, 255)
        val bottom = ((GLOSS_BOTTOM_ALPHA * p * 255f) + 0.5f).toInt().coerceIn(0, 255)
        return intArrayOf((top shl 24) or 0x00FFFFFF, 0x00FFFFFF, bottom shl 24)
    }

    /**
     * [face] where a label crosses the gloss: in the middle, and a quarter of the way from the top
     * and from the bottom. Just [face] without gloss.
     */
    fun glossed(face: Int, percent: Int): List<Int> {
        val p = percent.coerceIn(0, 100) / 100f
        if (p <= 0f) return listOf(face)
        return listOf(
            face,
            mix(face, 0xFFFFFFFF.toInt(), GLOSS_TOP_ALPHA * p / 2f),
            mix(face, 0xFF000000.toInt(), GLOSS_BOTTOM_ALPHA * p / 2f),
        )
    }

    val GLOSS_STOPS: FloatArray = floatArrayOf(0f, 0.5f, 1f)

    /** The side of a cap, darker than [face]. */
    fun capSide(face: Int, darken: Float): Int = mix(face or 0xFF000000.toInt(), 0xFF000000.toInt(), darken)

    /** The divider color: the label color at 22%. */
    fun seamColor(label: Int): Int = colorWithAlpha(label, JOIN_LINE_PERCENT)

    /** The pressed face of a bare key: the key color, faint. */
    fun bareFaceAlpha(): Int = 40
}
