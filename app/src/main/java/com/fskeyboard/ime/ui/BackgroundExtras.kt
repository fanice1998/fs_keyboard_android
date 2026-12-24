package com.fskeyboard.ime.ui

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Start and end of a gradient over a [width]×[height] box. No Android types. */
internal data class GradientLine(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

internal object GradientGeometry {
    /** Vertical is the old drawing: from the top edge to the bottom edge. */
    fun line(angle: GradientAngle, left: Float, top: Float, width: Float, height: Float): GradientLine = when (angle) {
        GradientAngle.VERTICAL -> GradientLine(0f, top, 0f, top + height)
        GradientAngle.HORIZONTAL -> GradientLine(left, 0f, left + width, 0f)
        GradientAngle.DIAGONAL -> GradientLine(left, top, left + width, top + height)
    }
}

/** What the backdrop needs to draw a pattern. [edgePx] is the tile size in pixels. */
internal data class PatternSpec(
    val pattern: BackgroundPattern = BackgroundPattern.NONE,
    val color: Int = 0,
    val percent: Int = BackgroundPatterns.PERCENT_DEFAULT,
    val edgePx: Int = 0,
) {
    val active: Boolean get() = pattern != BackgroundPattern.NONE && edgePx > 0

    companion object {
        val NONE = PatternSpec()

        fun of(shape: ThemeShape, side: ThemeSide, density: Float): PatternSpec {
            if (shape.pattern == BackgroundPattern.NONE) return NONE
            return PatternSpec(
                pattern = shape.pattern,
                color = side.patternColor or 0xFF000000.toInt(),
                percent = shape.patternPercent,
                edgePx = BackgroundPatterns.edgePx(shape.patternSizeDp, density),
            )
        }
    }
}

/** The repeating pattern drawn over the background. Pure, so the tests need no screen. */
internal object BackgroundPatterns {
    const val PERCENT_MIN = 5
    const val PERCENT_MAX = 100
    const val PERCENT_DEFAULT = 30
    const val SIZE_MIN_DP = 8
    const val SIZE_MAX_DP = 48
    const val SIZE_DEFAULT_DP = 16

    /** The pattern at 100% covers its lines with this much of its color (0..255). */
    private const val MAX_ALPHA = 200

    /** Alpha 0..255 of the pattern color where the pattern is fully there. */
    fun alpha(percent: Int): Int =
        (percent.coerceIn(PERCENT_MIN, PERCENT_MAX) * MAX_ALPHA) / 100

    fun edgePx(sizeDp: Int, density: Float): Int =
        (sizeDp.coerceIn(SIZE_MIN_DP, SIZE_MAX_DP) * density).roundToInt().coerceAtLeast(MIN_EDGE_PX)

    private const val MIN_EDGE_PX = 4

    /** [base] with the pattern color mixed in as strongly as the pattern is drawn. */
    fun blend(base: Int, color: Int, percent: Int): Int =
        mix(base or 0xFF000000.toInt(), color or 0xFF000000.toInt(), alpha(percent) / 255f)

    /**
     * What the background looks like at its worst for text: the plain samples, and each of them
     * with the pattern mixed in. No pattern gives [samples] back unchanged.
     */
    fun withPattern(samples: List<Int>, shape: ThemeShape, side: ThemeSide): List<Int> {
        if (shape.pattern == BackgroundPattern.NONE) return samples
        val mixed = samples.map { blend(it, side.patternColor, shape.patternPercent) }
        return (samples + mixed).distinct()
    }

    /**
     * How much of a tile edge [edge] pixels wide the pattern covers at pixel ([x], [y]), 0..1.
     * The tile repeats, so every pattern is built from distances that wrap at the edge: the last
     * column meets the first one without a seam.
     */
    fun coverage(pattern: BackgroundPattern, x: Int, y: Int, edge: Int): Float {
        if (edge <= 0 || pattern == BackgroundPattern.NONE) return 0f
        val px = x + 0.5f
        val py = y + 0.5f
        val size = edge.toFloat()
        return when (pattern) {
            BackgroundPattern.NONE -> 0f
            BackgroundPattern.DOTS -> {
                val radius = size * 0.18f
                val d = hypot(wrapDelta(px, size / 2f, size), wrapDelta(py, size / 2f, size))
                soft(radius - d)
            }
            BackgroundPattern.GRID -> {
                val line = max(1f, size / 16f)
                val dx = wrapDelta(px, 0f, size)
                val dy = wrapDelta(py, 0f, size)
                max(soft(line / 2f - abs(dx)), soft(line / 2f - abs(dy)))
            }
            BackgroundPattern.STRIPES -> {
                // Lines at 45 degrees. The distance runs along x + y, which wraps every edge.
                val line = max(1f, size / 8f)
                val along = wrapDelta(px + py, size / 2f, size)
                soft(line / 2f - abs(along) / SQRT2)
            }
            BackgroundPattern.SNOW -> snow(px, py, size)
        }
    }

    /** Three strokes through the middle of the tile, 60 degrees apart, like a small snowflake. */
    private fun snow(px: Float, py: Float, size: Float): Float {
        val dx = wrapDelta(px, size / 2f, size)
        val dy = wrapDelta(py, size / 2f, size)
        val reach = size * 0.34f
        val line = max(1f, size / 14f)
        if (hypot(dx, dy) > reach + line) return 0f
        var best = 0f
        for (arm in 0 until 3) {
            val angle = arm * Math.PI.toFloat() / 3f
            val ux = cos(angle)
            val uy = sin(angle)
            val along = dx * ux + dy * uy
            val across = abs(-dx * uy + dy * ux)
            if (abs(along) > reach) continue
            best = max(best, soft(line / 2f - across))
        }
        return best
    }

    /** Signed distance on a repeating axis from [center] to [value], in -size/2..size/2. */
    private fun wrapDelta(value: Float, center: Float, size: Float): Float {
        var d = (value - center) % size
        if (d > size / 2f) d -= size
        if (d < -size / 2f) d += size
        return d
    }

    private fun hypot(a: Float, b: Float): Float = sqrt(a * a + b * b)

    /** An edge one pixel wide, so the lines are not jagged. */
    private fun soft(inside: Float): Float = (inside + 0.5f).coerceIn(0f, 1f)

    private const val SQRT2 = 1.41421356f

    /** One ARGB tile, [edge] pixels square. The color keeps its RGB and takes alpha from the coverage. */
    fun tile(spec: PatternSpec): IntArray {
        val edge = spec.edgePx
        if (!spec.active) return IntArray(0)
        val out = IntArray(edge * edge)
        val rgb = spec.color and 0xFFFFFF
        val top = alpha(spec.percent)
        for (y in 0 until edge) {
            for (x in 0 until edge) {
                val a = (coverage(spec.pattern, x, y, edge) * top).roundToInt().coerceIn(0, 255)
                out[y * edge + x] = (a shl 24) or rgb
            }
        }
        return out
    }
}

/** Space around the keys. */
internal object BackgroundSpacing {
    const val MAX_SIDE_DP = 24
    const val MAX_BOTTOM_DP = 40

    /** Side space in pixels. Landscape keeps none: the keys already have the room they need. */
    fun sidePx(sideDp: Int, density: Float, landscape: Boolean): Int =
        if (landscape) 0 else (sideDp.coerceIn(0, MAX_SIDE_DP) * density).roundToInt()

    fun bottomPx(bottomDp: Int, density: Float): Int =
        (bottomDp.coerceIn(0, MAX_BOTTOM_DP) * density).roundToInt()

    /**
     * The hit span of a key in a row that runs from [rowLeft] to [rowRight]. The first key reaches
     * the left edge of the view and the last one the right edge, so a finger on the blank still
     * counts as the nearest key. With no side space the span stays as it was.
     */
    fun hitSpan(
        left: Float,
        right: Float,
        isFirst: Boolean,
        isLast: Boolean,
        sidePx: Int,
        viewWidth: Float,
    ): Pair<Float, Float> {
        if (sidePx <= 0) return left to right
        val l = if (isFirst) 0f else left
        val r = if (isLast) viewWidth else right
        return min(l, left) to max(r, right)
    }
}

/**
 * Today's picture for a theme that changes it by itself. Only pure rules here: the day is a
 * number computed from the clock, and the picture is the one that number picks.
 */
internal object DailyImage {
    private const val DAY_MS = 86_400_000L

    /** Flying west or a small clock change moves the day back by at most this. */
    private const val MAX_BACK_DAYS = 2L

    /** Days since 1970-01-01 on the local calendar. [offsetMs] is the time zone's offset from UTC. */
    fun dayNumber(nowMs: Long, offsetMs: Long): Long = Math.floorDiv(nowMs + offsetMs, DAY_MS)

    /**
     * The day to draw for. A clock turned back never goes to an earlier picture: [lastDay] is the
     * latest day that was drawn, and the later of the two wins. A last day far ahead of today came
     * from a clock that was wrong, so it does not hold the picture until that day comes.
     */
    fun effectiveDay(today: Long, lastDay: Long?): Long =
        if (lastDay == null || lastDay - today > MAX_BACK_DAYS) today else max(today, lastDay)

    /** The bundled picture of [day]. Walks the five in order, also for days before 1970. */
    fun sceneOf(day: Long): String = PRESET_IMAGE_IDS[Math.floorMod(day, PRESET_IMAGE_IDS.size.toLong()).toInt()]

    /** True when the theme should swap its picture: it asks for it and both pictures are bundled ones. */
    fun applies(spec: ThemeSpec): Boolean =
        spec.shape.dailyImage &&
            spec.shape.backgroundKind == BackgroundKind.IMAGE &&
            spec.lightImage.presetId != null &&
            spec.darkImage.presetId != null

    /**
     * [spec] showing the picture of [day]. Only the picture and its place change; no key color
     * moves. A theme with the user's own photo comes back as it is. When the words would not be
     * clear on the new picture, the wash is raised, in the returned copy only.
     */
    fun apply(spec: ThemeSpec, day: Long): ThemeSpec {
        if (!applies(spec)) return spec
        val id = sceneOf(day)
        val swapped = spec.copy(
            lightImage = ThemeImage.preset(id),
            darkImage = ThemeImage.preset(id),
        )
        return swapped.copy(shape = swapped.shape.copy(dimPercent = clearDim(swapped)))
    }

    /**
     * The smallest wash that is at least the saved one and makes the words clear on the current
     * picture on both sides. The picture is judged by the two colors the bundled scene brings.
     */
    fun clearDim(spec: ThemeSpec): Int {
        var dim = spec.shape.dimPercent.coerceIn(0, MAX_DIM)
        while (dim < MAX_DIM && !clearOnBothSides(spec.copy(shape = spec.shape.copy(dimPercent = dim)))) dim += STEP
        return dim.coerceAtMost(MAX_DIM)
    }

    private fun clearOnBothSides(spec: ThemeSpec): Boolean {
        for (night in listOf(false, true)) {
            val samples = sceneSamples(spec, night)
            if (ThemeLegibility.keys(spec, night, samples) < ThemeLegibility.THRESHOLD) return false
            if (ThemeLegibility.candidates(spec, night, samples) < ThemeLegibility.THRESHOLD) return false
        }
        return true
    }

    /** The colors a bundled scene stands for on one side, with the pattern mixed in. */
    fun sceneSamples(spec: ThemeSpec, night: Boolean): List<Int> {
        val id = spec.image(night).presetId
        val colors = if (id == null) null else ThemePresets.colors(id, night)
        val base = if (colors == null) {
            listOf(spec.side(night).background)
        } else {
            listOf(colors.background, colors.backgroundEnd)
        }
        return BackgroundPatterns.withPattern(base, spec.shape, spec.side(night))
    }

    private const val STEP = 5
    private const val MAX_DIM = 80
}
