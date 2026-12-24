package com.fskeyboard.ime.ui

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Makes whole themes from one color, from a picture's colors, or from chance. Pure functions, no
 * Android types. Every theme it returns passes [ThemeLegibility] on both sides.
 */
internal object ThemeGenerator {
    /** Opaque ARGB from hue 0..360, saturation 0..1 and lightness 0..1. */
    fun hsl(hue: Float, saturation: Float, lightness: Float): Int {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val l = lightness.coerceIn(0f, 1f)
        val chroma = (1f - abs(2f * l - 1f)) * s
        val x = chroma * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - chroma / 2f
        val r: Float
        val g: Float
        val b: Float
        when {
            h < 60f -> { r = chroma; g = x; b = 0f }
            h < 120f -> { r = x; g = chroma; b = 0f }
            h < 180f -> { r = 0f; g = chroma; b = x }
            h < 240f -> { r = 0f; g = x; b = chroma }
            h < 300f -> { r = x; g = 0f; b = chroma }
            else -> { r = chroma; g = 0f; b = x }
        }
        fun channel(v: Float): Int = Math.round((v + m) * 255f).coerceIn(0, 255)
        return 0xFF000000.toInt() or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /** Hue 0..360, saturation 0..1 and lightness 0..1 of [color]. */
    fun hslOf(color: Int): FloatArray {
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2f
        val d = hi - lo
        if (d < 1e-6f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-6f)
        val h = when (hi) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
    }

    /**
     * Both sides take their colors from [color]'s hue. The lightness is fixed at a range that reads,
     * so the picked color's own lightness does not matter. A color with no hue gives a gray theme.
     * The shape stays as it is.
     */
    fun fromColor(base: ThemeSpec, color: Int): ThemeSpec {
        val hsl = hslOf(color)
        val saturation = if (hsl[1] < GRAY_BELOW) 0f else hsl[1].coerceIn(MIN_SAT, MAX_SAT)
        return legible(
            base.copy(
                light = side(base.light, hsl[0], saturation, night = false),
                dark = side(base.dark, hsl[0], saturation, night = true),
            ),
        )
    }

    /** A random hue with a random key look. The picture, if any, is left for a plain color. */
    fun random(base: ThemeSpec, random: Random): ThemeSpec {
        val hue = random.nextFloat() * 360f
        val saturation = MIN_SAT + random.nextFloat() * (MAX_SAT - MIN_SAT)
        val layouts = listOf(KeyLayout.SPLIT, KeyLayout.JOINED, KeyLayout.GRID, KeyLayout.CAP)
        val borders = KeyBorderStyle.values().toList()
        val fonts = LabelFont.values().toList()
        val weights = KeyText.WEIGHTS
        val kind = if (random.nextBoolean()) BackgroundKind.SOLID else BackgroundKind.GRADIENT
        val enterHue = hue + 120f + random.nextFloat() * 120f
        fun enter(side: ThemeSide, night: Boolean): ThemeSide {
            val face = hsl(enterHue, 0.65f, if (night) 0.36f else 0.40f)
            return side.copy(enterKey = face, enterLabel = 0xFFFFFFFF.toInt())
        }
        var light = side(base.light, hue, saturation, night = false)
        var dark = side(base.dark, hue, saturation, night = true)
        light = enter(light, false)
        dark = enter(dark, true)
        val shape = base.shape.copy(
            backgroundKind = kind,
            keyLayout = layouts[random.nextInt(layouts.size)],
            keyBorderStyle = borders[random.nextInt(borders.size)],
            cornerKind = CornerKind.values()[random.nextInt(CornerKind.values().size)],
            keyCornerDp = random.nextInt(0, 21),
            labelFont = fonts[random.nextInt(fonts.size)],
            labelWeight = weights[random.nextInt(weights.size)],
            enterOwn = true,
            candidateBarOwn = false,
        ).clamped()
        return legible(base.copy(light = light, dark = dark, shape = shape))
    }

    /** The other side becomes a copy of the one just edited. The shared shape is not touched. */
    fun mirror(spec: ThemeSpec, fromNight: Boolean): ThemeSpec = legible(
        if (fromNight) {
            spec.copy(light = spec.dark, lightImage = spec.darkImage)
        } else {
            spec.copy(dark = spec.light, darkImage = spec.lightImage)
        },
    )

    /** True when both sides read, with the colors behind the keys taken from the theme's own background. */
    fun passes(spec: ThemeSpec): Boolean = listOf(false, true).all { night ->
        val samples = samplesOf(spec, night)
        ThemeLegibility.keys(spec, night, samples) >= ThemeLegibility.THRESHOLD &&
            ThemeLegibility.candidates(spec, night, samples) >= ThemeLegibility.THRESHOLD
    }

    /** [spec] repaired until both sides pass. A picture is judged by its fallback color here. */
    fun legible(spec: ThemeSpec): ThemeSpec {
        var next = spec
        // Fixing one side can lower the see-through share both sides use, so the sides take turns.
        for (round in 0 until MAX_ROUNDS) {
            if (passes(next)) return next
            for (night in listOf(false, true)) next = ThemeLegibility.fix(next, night, samplesOf(next, night))
        }
        return next
    }

    private fun samplesOf(spec: ThemeSpec, night: Boolean): List<Int> {
        val side = spec.side(night)
        return if (spec.shape.backgroundKind == BackgroundKind.GRADIENT) {
            listOf(side.background, side.backgroundEnd)
        } else {
            listOf(side.background)
        }
    }

    private fun side(base: ThemeSide, hue: Float, saturation: Float, night: Boolean): ThemeSide {
        val s = saturation
        fun c(sat: Float, lightness: Float): Int = hsl(hue, sat, lightness)
        val background: Int
        val backgroundEnd: Int
        val key: Int
        val pressed: Int
        val action: Int
        val label: Int
        val hint: Int
        val border: Int
        val frame: Int
        val selected: Int
        val accent: Int
        if (night) {
            background = c(s * 0.5f, 0.10f)
            backgroundEnd = c(s * 0.5f, 0.17f)
            key = c(s * 0.4f, 0.20f)
            pressed = c(s * 0.5f, 0.30f)
            action = c(s * 0.45f, 0.27f)
            label = c(s * 0.3f, 0.96f)
            hint = c(s * 0.3f, 0.76f)
            border = c(s * 0.4f, 0.38f)
            frame = c(s * 0.5f, 0.42f)
            selected = c(s * 0.6f, 0.34f)
            accent = c(s, 0.70f)
        } else {
            background = c(s * 0.5f, 0.90f)
            backgroundEnd = c(s * 0.5f, 0.82f)
            key = c(s * 0.3f, 0.985f)
            pressed = c(s * 0.6f, 0.82f)
            action = c(s * 0.5f, 0.80f)
            label = c(s * 0.4f, 0.11f)
            hint = c(s * 0.3f, 0.30f)
            border = c(s * 0.4f, 0.72f)
            frame = c(s * 0.6f, 0.55f)
            selected = c(s * 0.7f, 0.80f)
            accent = c(s, 0.38f)
        }
        val zones = if (night) ThemeSide.ZONE_DARK else ThemeSide.ZONE_LIGHT
        return base.copy(
            background = background,
            backgroundEnd = backgroundEnd,
            key = key,
            keyPressed = pressed,
            keyAction = action,
            keyPreview = key,
            label = label,
            hint = hint,
            keyBorder = border,
            frame = frame,
            candidateBar = background,
            candidateSelected = selected,
            candidateUnselected = key,
            candidateText = label,
            candidatePressed = pressed,
            spaceLabel = hint,
            text = label,
            accent = accent,
            candidateHint = hint,
            actionLabel = label,
            toneKey = key,
            toneLabel = label,
            spaceKey = key,
            enterKey = action,
            enterLabel = label,
            zoneInitial = zones[0],
            zoneMedial = zones[1],
            zoneFinal = zones[2],
            zoneTone = zones[3],
            bubbleFill = key,
            bubbleText = label,
            effectColor = accent,
            patternColor = accent,
        ).opaque()
    }

    /**
     * The color a picture is mostly made of, from the pixels of a small copy. A gray picture has
     * no color to take, so the most vivid group of pixels speaks for it. Null for no pixels.
     */
    fun pictureColor(pixels: IntArray): Int? {
        if (pixels.isEmpty()) return null
        var r = 0L
        var g = 0L
        var b = 0L
        for (p in pixels) {
            r += (p shr 16) and 0xFF
            g += (p shr 8) and 0xFF
            b += p and 0xFF
        }
        val n = pixels.size
        val mean = rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
        if (hslOf(mean)[1] >= GRAY_BELOW + 0.04f) return mean
        // Too gray: group the vivid pixels by hue and take the group with the most color in it.
        val weight = FloatArray(HUE_GROUPS)
        val sumR = LongArray(HUE_GROUPS)
        val sumG = LongArray(HUE_GROUPS)
        val sumB = LongArray(HUE_GROUPS)
        val count = IntArray(HUE_GROUPS)
        for (p in pixels) {
            val hsl = hslOf(p)
            if (hsl[1] < VIVID_SAT || hsl[2] < 0.12f || hsl[2] > 0.92f) continue
            val group = ((hsl[0] / 360f) * HUE_GROUPS).toInt().coerceIn(0, HUE_GROUPS - 1)
            weight[group] += hsl[1]
            sumR[group] += ((p shr 16) and 0xFF).toLong()
            sumG[group] += ((p shr 8) and 0xFF).toLong()
            sumB[group] += (p and 0xFF).toLong()
            count[group]++
        }
        var best = -1
        for (i in 0 until HUE_GROUPS) {
            if (count[i] > 0 && (best < 0 || weight[i] > weight[best])) best = i
        }
        if (best < 0) return mean
        return rgb((sumR[best] / count[best]).toInt(), (sumG[best] / count[best]).toInt(), (sumB[best] / count[best]).toInt())
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        0xFF000000.toInt() or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    private const val GRAY_BELOW = 0.08f
    private const val MIN_SAT = 0.30f
    private const val MAX_SAT = 0.75f
    private const val VIVID_SAT = 0.35f
    private const val HUE_GROUPS = 12
    private const val MAX_ROUNDS = 4
}
