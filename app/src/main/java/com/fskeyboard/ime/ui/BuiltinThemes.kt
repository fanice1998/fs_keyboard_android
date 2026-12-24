package com.fskeyboard.ime.ui

/**
 * The six themes that come with the app. They cannot be deleted. Each one passes
 * [ThemeLegibility] on both sides, which the tests check. No Android types.
 */
internal enum class BuiltinTheme(val id: String) {
    PAPER("paper"),
    INK("ink"),
    WORKBOOK("workbook"),
    THICK_CAP("thickcap"),
    TEXT_ONLY("textonly"),
    MATCHA("matcha");

    fun spec(): ThemeSpec = BuiltinThemes.build(this)
}

internal object BuiltinThemes {
    fun all(): List<ThemeSpec> = BuiltinTheme.values().map { it.spec() }

    fun build(theme: BuiltinTheme): ThemeSpec = when (theme) {
        BuiltinTheme.PAPER -> ThemeSpec.of(KeyboardTheme.paper())
        BuiltinTheme.INK -> ThemeSpec.of(KeyboardTheme.ink())
        BuiltinTheme.WORKBOOK -> ThemeGenerator.legible(workbook())
        BuiltinTheme.THICK_CAP -> ThemeGenerator.legible(thickCap())
        BuiltinTheme.TEXT_ONLY -> ThemeGenerator.legible(textOnly())
        BuiltinTheme.MATCHA -> ThemeGenerator.legible(matcha())
    }

    private fun c(rgb: Long): Int = rgb.toInt() or 0xFF000000.toInt()

    /** A side where every own color follows the color it belongs to. */
    private fun side(
        base: ThemeSide,
        background: Int,
        backgroundEnd: Int,
        key: Int,
        action: Int,
        label: Int,
        hint: Int,
        border: Int,
        selected: Int,
        accent: Int,
    ): ThemeSide = base.copy(
        background = background,
        backgroundEnd = backgroundEnd,
        key = key,
        keyPressed = pressedFill(key),
        keyAction = action,
        keyPreview = key,
        label = label,
        hint = hint,
        keyBorder = border,
        frame = border,
        candidateBar = background,
        candidateSelected = selected,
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
        enterKey = action,
        enterLabel = label,
        bubbleFill = key,
        bubbleText = label,
        effectColor = accent,
        patternColor = accent,
    ).opaque()

    private fun paper(): ThemeSpec = ThemeSpec.of(KeyboardTheme.paper())

    /** Grid lines, a brush-script font and an underline for the candidates. Cream by day, a green board by night. */
    private fun workbook(): ThemeSpec {
        val base = paper()
        val light = side(
            base.light,
            background = c(0xFFFBF6E6), backgroundEnd = c(0xFFFBF6E6), key = c(0xFFFBF6E6), action = c(0xFFEFE8CC),
            label = c(0xFF1F2A1F), hint = c(0xFF4B5A47), border = c(0xFF5E9B6E), selected = c(0xFFCFE6C8),
            accent = c(0xFF2F7D46),
        )
        val dark = side(
            base.dark,
            background = c(0xFF1F3A2F), backgroundEnd = c(0xFF1F3A2F), key = c(0xFF234438), action = c(0xFF2C5242),
            label = c(0xFFF3F7EE), hint = c(0xFFC4D9CB), border = c(0xFFB7D8C2), selected = c(0xFF3C6B57),
            accent = c(0xFF9FE3C8),
        )
        return base.copy(
            light = light,
            dark = dark,
            shape = base.shape.copy(
                keyLayout = KeyLayout.GRID,
                keyBorderDp = 1f,
                labelFont = LabelFont.KAI,
                candidateStyle = CandidateStyle.LINE,
            ).clamped(),
        )
    }

    /** Keys that stand on a block, a yellow tone key and a red Enter. */
    private fun thickCap(): ThemeSpec {
        val base = paper()
        val light = side(
            base.light,
            background = c(0xFFD8DBE0), backgroundEnd = c(0xFFD8DBE0), key = c(0xFFFFFFFF), action = c(0xFFC9CED6),
            label = c(0xFF1C1C1E), hint = c(0xFF565C66), border = c(0xFFB0B6C0), selected = c(0xFFBFD3F0),
            accent = c(0xFF1A73E8),
        ).copy(
            toneKey = c(0xFFFFE08A), toneLabel = c(0xFF3A2C00),
            enterKey = c(0xFFD64545), enterLabel = c(0xFFFFFFFF),
        )
        val dark = side(
            base.dark,
            background = c(0xFF16161A), backgroundEnd = c(0xFF16161A), key = c(0xFF34343A), action = c(0xFF26262B),
            label = c(0xFFF2F2F7), hint = c(0xFFB4B4BE), border = c(0xFF4A4A52), selected = c(0xFF3A4A63),
            accent = c(0xFF8AB4F8),
        ).copy(
            toneKey = c(0xFF6B5A1E), toneLabel = c(0xFFFFF3C4),
            enterKey = c(0xFFB23B3B), enterLabel = c(0xFFFFFFFF),
        )
        return base.copy(
            light = light,
            dark = dark,
            shape = base.shape.copy(
                keyLayout = KeyLayout.CAP,
                capDepthDp = 5,
                toneOwn = true,
                enterOwn = true,
            ).clamped(),
        )
    }

    /** No key faces: a gradient and a serif font, and the candidates as plain text. */
    private fun textOnly(): ThemeSpec {
        val base = paper()
        val light = side(
            base.light,
            background = c(0xFFF4EFE6), backgroundEnd = c(0xFFE3DCCD), key = c(0xFFF4EFE6), action = c(0xFFE3DCCD),
            label = c(0xFF222222), hint = c(0xFF4A4640), border = c(0xFFB9B0A0), selected = c(0xFFE3DCCD),
            accent = c(0xFF8A5A2B),
        )
        val dark = side(
            base.dark,
            background = c(0xFF1D1D24), backgroundEnd = c(0xFF0E0E14), key = c(0xFF1D1D24), action = c(0xFF14141A),
            label = c(0xFFEEEEEE), hint = c(0xFFB8B8C2), border = c(0xFF4A4A56), selected = c(0xFF2A2A36),
            accent = c(0xFFE0B58A),
        )
        return base.copy(
            light = light,
            dark = dark,
            shape = base.shape.copy(
                backgroundKind = BackgroundKind.GRADIENT,
                keyLayout = KeyLayout.BARE,
                labelFont = LabelFont.SERIF,
                candidateStyle = CandidateStyle.PLAIN,
            ).clamped(),
        )
    }

    /** Joined keys, each one tinted by its zhuyin zone. */
    private fun matcha(): ThemeSpec {
        val base = paper()
        val light = side(
            base.light,
            background = c(0xFFDDE8C8), backgroundEnd = c(0xFFDDE8C8), key = c(0xFFF3F7E8), action = c(0xFFCBDDB0),
            label = c(0xFF1C2A14), hint = c(0xFF46583A), border = c(0xFFA8C481), selected = c(0xFFBFD99A),
            accent = c(0xFF5E8A2E),
        )
        val dark = side(
            base.dark,
            background = c(0xFF14221A), backgroundEnd = c(0xFF14221A), key = c(0xFF1E3326), action = c(0xFF2A4633),
            label = c(0xFFF1F8EC), hint = c(0xFFBCD6C0), border = c(0xFF3F6A4E), selected = c(0xFF3C6B4A),
            accent = c(0xFFA8E0A0),
        )
        return base.copy(
            light = light,
            dark = dark,
            shape = base.shape.copy(
                keyLayout = KeyLayout.JOINED,
                zoneMode = ZoneMode.KEY,
                keyBorderStyle = KeyBorderStyle.FULL,
                keyBorderDp = 1f,
            ).clamped(),
        )
    }
}
