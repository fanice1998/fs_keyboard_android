package com.fskeyboard.ime.ui

/** The colors one preset picture brings with it, for one side. */
internal data class PresetColors(
    val background: Int,
    val backgroundEnd: Int,
    val key: Int,
    val keyAction: Int,
    val label: Int,
    val hint: Int,
    val keyBorder: Int,
    val frame: Int,
    val candidateSelected: Int,
)

internal object ThemePresets {
    private fun c(rgb: Int): Int = rgb or 0xFF000000.toInt()

    private val LIGHT: Map<String, PresetColors> = mapOf(
        "snow" to PresetColors(
            c(0xe4ecf4), c(0xffffff), c(0xffffff), c(0xdbe7f3), c(0x14202e), c(0x43546a),
            c(0x9dbad5), c(0x7fa6c9), c(0xbcd9f3),
        ),
        "coast" to PresetColors(
            c(0xd5ebf2), c(0xffffff), c(0xffffff), c(0xd3eaf1), c(0x0e2733), c(0x385662),
            c(0x93c1d1), c(0x5fa3bb), c(0xffdfae),
        ),
        "cloudsea" to PresetColors(
            c(0xf1ded6), c(0xfff3ea), c(0xfffaf6), c(0xf7dfd3), c(0x33222c), c(0x684f59),
            c(0xe0ab98), c(0xd59a86), c(0xffcab2),
        ),
        "tea" to PresetColors(
            c(0xdbe8c4), c(0xf3f1da), c(0xfdfdf0), c(0xdbe8bf), c(0x1c2a14), c(0x48583a),
            c(0xa8c481), c(0x7fa04e), c(0xffe58a),
        ),
        "bokeh" to PresetColors(
            c(0xd9e8c6), c(0xf3eecb), c(0xfffef3), c(0xdfedc6), c(0x1f2c1b), c(0x4a5a3f),
            c(0xa9c790), c(0x8fb07a), c(0xfff0a6),
        ),
    )

    private val DARK: Map<String, PresetColors> = mapOf(
        "snow" to PresetColors(
            c(0x131c38), c(0x0a1024), c(0x141d3a), c(0x2b3a63), c(0xffffff), c(0xc9d3ee),
            c(0x5f74ad), c(0x5f74ad), c(0x3f5aa6),
        ),
        "coast" to PresetColors(
            c(0x171b3a), c(0x0c1024), c(0x15193a), c(0x2f3060), c(0xffffff), c(0xcfceec),
            c(0x6a66a3), c(0x6a66a3), c(0x6a4f8e),
        ),
        "cloudsea" to PresetColors(
            c(0x1a1d42), c(0x0f1230), c(0x161a3e), c(0x30336a), c(0xffffff), c(0xcfd2f3),
            c(0x6870b8), c(0x6870b8), c(0x4c55a8),
        ),
        "tea" to PresetColors(
            c(0x0e2a2a), c(0x081a1c), c(0x0c2626), c(0x1c4340), c(0xf4fff6), c(0xbcd8cb),
            c(0x3f7268), c(0x3f7268), c(0x66651c),
        ),
        "bokeh" to PresetColors(
            c(0x1f1838), c(0x140f2a), c(0x1b1536), c(0x3a2a52), c(0xffffff), c(0xd8cbe6),
            c(0x8a6a92), c(0x8a6a92), c(0x854a48),
        ),
    )

    fun colors(id: String, night: Boolean): PresetColors? = (if (night) DARK else LIGHT)[id]

    /**
     * [base] with the preset's colors. The text, accent and candidate hint are not in the table,
     * so they stay as they are.
     */
    fun side(id: String, night: Boolean, base: ThemeSide): ThemeSide {
        val p = colors(id, night) ?: return base
        return base.copy(
            background = p.background,
            backgroundEnd = p.backgroundEnd,
            key = p.key,
            keyPressed = pressedFill(p.key),
            keyAction = p.keyAction,
            keyPreview = p.key,
            label = p.label,
            hint = p.hint,
            keyBorder = p.keyBorder,
            frame = p.frame,
            candidateBar = p.background,
            candidateSelected = p.candidateSelected,
            candidateUnselected = p.key,
            candidateText = p.label,
            candidatePressed = pressedFill(p.key),
            spaceLabel = p.hint,
        ).following(base).opaque()
    }

    /** Picks a preset picture: both sides take its colors, and the shape takes the glass look. */
    fun apply(spec: ThemeSpec, id: String): ThemeSpec {
        if (id !in PRESET_IMAGE_IDS) return spec
        val image = ThemeImage.preset(id)
        return spec.copy(
            light = side(id, false, spec.light),
            dark = side(id, true, spec.dark),
            shape = spec.shape.copy(
                backgroundKind = BackgroundKind.IMAGE,
                // A bar color left from the old theme would cut the picture.
                candidateBarOwn = false,
                keyThroughPercent = 26,
                candidateThroughPercent = 14,
                keyBorderStyle = KeyBorderStyle.FULL,
                keyBorderDp = 1f,
                keyCornerDp = 12,
            ).clamped(),
            lightImage = image,
            darkImage = image,
        )
    }
}
