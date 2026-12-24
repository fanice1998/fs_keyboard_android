package com.fskeyboard.ime.ui

/**
 * A color for thin lines and small shapes that has to be seen on what is behind it. Some themes
 * use a very pale or very dark accent as a fill, and a snowflake or a line in it would not show.
 * No Android types.
 */
internal object VisibleInk {
    const val MIN_CONTRAST = 2.2
    private const val MIN_SATURATION = 0.45f
    private const val GRAY_BELOW = 0.08f
    private const val STEPS = 40

    /** [color] when it stands out from every one of [backs], or the same hue made darker or lighter until it does. */
    fun of(color: Int, backs: List<Int>): Int {
        if (worst(color, backs) >= MIN_CONTRAST) return color
        val hsl = ThemeGenerator.hslOf(color)
        val saturation = if (hsl[1] < GRAY_BELOW) hsl[1] else maxOf(hsl[1], MIN_SATURATION)
        var best = color
        var bestContrast = worst(color, backs)
        for (step in 1..STEPS) {
            val move = step.toFloat() / STEPS
            // The nearest lightness that is clear wins, whichever way it lies.
            val darker = ThemeGenerator.hsl(hsl[0], saturation, hsl[2] * (1f - move))
            val lighter = ThemeGenerator.hsl(hsl[0], saturation, hsl[2] + (1f - hsl[2]) * move)
            for (candidate in intArrayOf(darker, lighter)) {
                val contrast = worst(candidate, backs)
                if (contrast >= MIN_CONTRAST) return candidate
                if (contrast > bestContrast) {
                    best = candidate
                    bestContrast = contrast
                }
            }
        }
        return best
    }

    private fun worst(color: Int, backs: List<Int>): Double =
        backs.minOfOrNull { contrastRatio(color or OPAQUE, it or OPAQUE) } ?: Double.MAX_VALUE

    private const val OPAQUE = 0xFF000000.toInt()
}
