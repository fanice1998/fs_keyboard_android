package com.fskeyboard.ime.ui

/** Twelve sets of colors for the whole keyboard, day and night. A set changes no font, layout or sound. */
internal enum class ColorSet(val id: String) {
    GLACIER("glacier"),
    AURORA("aurora"),
    SAKURA("sakura"),
    SUNSET("sunset"),
    LAVENDER("lavender"),
    SEA_SALT("seasalt"),
    POMELO("pomelo"),
    FOREST("forest"),
    MILK_TEA("milktea"),
    BERRY("berry"),
    GRAPHITE("graphite"),
    MONO("mono"),
}

/** The three colors one side of a set is made from: both ends of the background, and the accent. */
internal data class SetColors(val top: Int, val bottom: Int, val accent: Int)

/**
 * Puts a [ColorSet] on a theme: a gradient behind keys of half-clear glass. What is not a color, the
 * font, the key layout, the animation, the sound, stays as the user left it. No Android types.
 */
internal object ColorSets {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val BLACK = 0xFF000000.toInt()
    private const val KEY_THROUGH = 36
    private const val CANDIDATE_THROUGH = 30

    private fun set(top: Int, bottom: Int, accent: Int) = SetColors(top or BLACK, bottom or BLACK, accent or BLACK)

    fun colors(set: ColorSet, night: Boolean): SetColors = if (night) dark(set) else light(set)

    private fun light(set: ColorSet): SetColors = when (set) {
        ColorSet.GLACIER -> set(0xA9D3F0, 0xE6F3FB, 0x1C6394)
        ColorSet.AURORA -> set(0xA5ECD0, 0xC9C2FB, 0x14705A)
        ColorSet.SAKURA -> set(0xFBC3D2, 0xFDF0F3, 0xA62F59)
        ColorSet.SUNSET -> set(0xFFC19E, 0xD9A6DC, 0x9C3A2C)
        ColorSet.LAVENDER -> set(0xCDBCF4, 0xEEE8FD, 0x5B3FA3)
        ColorSet.SEA_SALT -> set(0x9ADBD9, 0xF3EAD2, 0x0F6670)
        ColorSet.POMELO -> set(0xFFD98A, 0xFFB3A0, 0xA63C1A)
        ColorSet.FOREST -> set(0xA9D39C, 0xE9EFCF, 0x2F6B2C)
        ColorSet.MILK_TEA -> set(0xDCC0A3, 0xF5EBDD, 0x7C4A25)
        ColorSet.BERRY -> set(0xE79CB9, 0xA9A4EE, 0x8A1F5C)
        ColorSet.GRAPHITE -> set(0xC3C9D2, 0xEEF0F3, 0x2E3A4D)
        ColorSet.MONO -> set(0xF0F0F0, 0xFFFFFF, 0x111111)
    }

    private fun dark(set: ColorSet): SetColors = when (set) {
        ColorSet.GLACIER -> set(0x0D2A45, 0x071423, 0x7FC4F5)
        ColorSet.AURORA -> set(0x07352F, 0x241450, 0x6FF0C0)
        ColorSet.SAKURA -> set(0x45182C, 0x1C0A16, 0xFF9DBD)
        ColorSet.SUNSET -> set(0x4A1F2B, 0x1D1238, 0xFFAB85)
        ColorSet.LAVENDER -> set(0x2B1F54, 0x120C28, 0xBCA5FF)
        ColorSet.SEA_SALT -> set(0x07363D, 0x0A171F, 0x6FDFE0)
        ColorSet.POMELO -> set(0x43290F, 0x2B1015, 0xFFC46B)
        ColorSet.FOREST -> set(0x143322, 0x0A1710, 0x98DC8E)
        ColorSet.MILK_TEA -> set(0x37261B, 0x17100B, 0xE3B88F)
        ColorSet.BERRY -> set(0x3D0F35, 0x14133F, 0xFF8CC8)
        ColorSet.GRAPHITE -> set(0x1B1E24, 0x08090B, 0xC2CBD9)
        // Black pixels are off on an OLED screen.
        ColorSet.MONO -> set(0x000000, 0x000000, 0xFFFFFF)
    }

    /** [spec] in the colors of [set]. Giving it the same set again changes nothing. */
    fun apply(spec: ThemeSpec, set: ColorSet): ThemeSpec = ThemeGenerator.legible(
        spec.copy(
            light = side(spec.light, colors(set, night = false), night = false),
            dark = side(spec.dark, colors(set, night = true), night = true),
            shape = spec.shape.copy(
                backgroundKind = BackgroundKind.GRADIENT,
                gradientAngle = GradientAngle.DIAGONAL,
                keyThroughPercent = KEY_THROUGH,
                candidateThroughPercent = CANDIDATE_THROUGH,
                keyBorderStyle = KeyBorderStyle.FULL,
                keyBorderDp = 1f,
                // Colors of their own that were picked for the old set would look out of place in this one.
                candidateBarOwn = false,
                actionLabelOwn = false,
                toneOwn = false,
                spaceOwn = false,
                bubbleOwn = false,
                enterOwn = true,
            ).clamped(),
            // A scene draws in colors of its own.
            scene = null,
        ),
    )

    fun isOn(spec: ThemeSpec, set: ColorSet): Boolean =
        spec.light.background == colors(set, night = false).top &&
            spec.dark.background == colors(set, night = true).top &&
            spec.shape.backgroundKind == BackgroundKind.GRADIENT &&
            apply(spec, set) == spec

    private fun side(base: ThemeSide, colors: SetColors, night: Boolean): ThemeSide {
        val (top, bottom, accent) = colors
        val key = if (night) mix(top, WHITE, 0.2f) else WHITE
        val action = mix(top, WHITE, if (night) 0.08f else 0.22f)
        val label = if (night) mix(accent, WHITE, 0.88f) else mix(accent, 0xFF0B0F18.toInt(), 0.76f)
        val hint = if (night) mix(accent, WHITE, 0.55f) else mix(accent, 0xFF2B303A.toInt(), 0.5f)
        val border = if (night) mix(top, WHITE, 0.34f) else WHITE
        // Darker than the accent, as the background shines through the key.
        val enter = if (night) accent else mix(accent, BLACK, 0.34f)
        val zones = if (night) ThemeSide.ZONE_DARK else ThemeSide.ZONE_LIGHT
        return base.copy(
            background = top,
            backgroundEnd = bottom,
            key = key,
            keyPressed = pressedFill(key),
            keyAction = action,
            keyPreview = key,
            label = label,
            hint = hint,
            keyBorder = border,
            frame = accent,
            candidateBar = top,
            candidateSelected = mix(top, accent, if (night) 0.32f else 0.24f),
            candidateUnselected = key,
            candidateText = label,
            candidatePressed = pressedFill(key),
            spaceLabel = hint,
            text = label,
            accent = accent,
            candidateHint = hint,
            actionLabel = label,
            toneKey = key,
            toneLabel = label,
            spaceKey = key,
            enterKey = enter,
            enterLabel = if (contrastRatio(BLACK, enter) > contrastRatio(WHITE, enter)) 0xFF111111.toInt() else WHITE,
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
}
