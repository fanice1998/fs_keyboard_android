package com.fskeyboard.ime.ui

import java.io.File

internal enum class BackgroundKind {
    SOLID, GRADIENT, IMAGE;

    companion object {
        fun of(stored: String?): BackgroundKind? = values().firstOrNull { it.name == stored }
    }
}

/** Which way the gradient runs: top to bottom, corner to corner, or left to right. */
internal enum class GradientAngle {
    VERTICAL, DIAGONAL, HORIZONTAL;

    companion object {
        fun of(stored: String?): GradientAngle? = values().firstOrNull { it.name == stored }
    }
}

/** A small repeating picture drawn over the background and under the keys. */
internal enum class BackgroundPattern {
    NONE, DOTS, GRID, STRIPES, SNOW;

    companion object {
        fun of(stored: String?): BackgroundPattern? = values().firstOrNull { it.name == stored }
    }
}

internal enum class KeyBorderStyle {
    NONE, FULL, BOTTOM;

    companion object {
        fun of(stored: String?): KeyBorderStyle? = values().firstOrNull { it.name == stored }
    }
}

/** How the keys sit next to each other. */
internal enum class KeyLayout {
    SPLIT, JOINED, GRID, CAP, BARE;

    companion object {
        fun of(stored: String?): KeyLayout? = values().firstOrNull { it.name == stored }
    }
}

/** The shape of a key's corners. */
internal enum class CornerKind {
    ROUND, CUT, LEAF;

    companion object {
        fun of(stored: String?): CornerKind? = values().firstOrNull { it.name == stored }
    }
}

/**
 * One side (light or dark) of a theme. Every color is opaque ARGB.
 *
 * [text], [accent] and [candidateHint] are not in the editable list. They keep the base palette
 * values the keyboard already draws with, so the first version looks the same as before.
 */
internal data class ThemeSide(
    val background: Int,
    /** Lower end of the gradient. Not drawn yet. */
    val backgroundEnd: Int,
    val key: Int,
    val keyPressed: Int,
    val keyAction: Int,
    val keyPreview: Int,
    val label: Int,
    val hint: Int,
    val keyBorder: Int,
    /** Keyboard frame. Not drawn yet. */
    val frame: Int,
    val candidateBar: Int,
    val candidateSelected: Int,
    val candidateUnselected: Int,
    val candidateText: Int,
    val candidatePressed: Int,
    /** The space key's label. Equal to [hint] until the label color is changed. */
    val spaceLabel: Int,
    val text: Int,
    val accent: Int,
    val candidateHint: Int,
    /** Function key text. Drawn only while [ThemeShape.actionLabelOwn] is on. Starts as [label]. */
    val actionLabel: Int = label,
    /** Tone key face and text. Drawn only while [ThemeShape.toneOwn] is on. */
    val toneKey: Int = key,
    val toneLabel: Int = label,
    /** Space key face. Its text is [spaceLabel]. Drawn only while [ThemeShape.spaceOwn] is on. */
    val spaceKey: Int = key,
    /** Enter key face and text. Drawn only while [ThemeShape.enterOwn] is on. */
    val enterKey: Int = keyAction,
    val enterLabel: Int = label,
    /** Zhuyin zone colors. Drawn only while [ThemeShape.zoneMode] is not off. */
    val zoneInitial: Int = ZONE_LIGHT[0],
    val zoneMedial: Int = ZONE_LIGHT[1],
    val zoneFinal: Int = ZONE_LIGHT[2],
    val zoneTone: Int = ZONE_LIGHT[3],
    /** Reading bubble face and text. Drawn only while [ThemeShape.bubbleOwn] is on. */
    val bubbleFill: Int = candidateUnselected,
    val bubbleText: Int = candidateText,
    /** Ripple, snow and glow color. Starts as [accent], made strong enough to be seen. */
    val effectColor: Int = VisibleInk.of(accent, listOf(key, background)),
    /** Color of the background pattern. Starts as [accent], made strong enough to be seen. */
    val patternColor: Int = VisibleInk.of(accent, listOf(background)),
) {
    /** What [effectColor] is until the user picks one. */
    val defaultEffect: Int get() = VisibleInk.of(accent, listOf(key, background))

    /** What [patternColor] is until the user picks one. */
    val defaultPattern: Int get() = VisibleInk.of(accent, listOf(background))

    /**
     * Moves the own colors that were still equal to the color they follow along with it, after an
     * edit turned [old] into this side. A color the user chose, or this edit just set, stays.
     */
    fun following(old: ThemeSide): ThemeSide {
        fun follow(mine: Int, was: Int, wasBase: Int, now: Int): Int =
            if (mine == was && was == wasBase) now else mine
        return copy(
            actionLabel = follow(actionLabel, old.actionLabel, old.label, label),
            toneKey = follow(toneKey, old.toneKey, old.key, key),
            toneLabel = follow(toneLabel, old.toneLabel, old.label, label),
            spaceKey = follow(spaceKey, old.spaceKey, old.key, key),
            enterKey = follow(enterKey, old.enterKey, old.keyAction, keyAction),
            enterLabel = follow(enterLabel, old.enterLabel, old.label, label),
            bubbleFill = follow(bubbleFill, old.bubbleFill, old.candidateUnselected, candidateUnselected),
            bubbleText = follow(bubbleText, old.bubbleText, old.candidateText, candidateText),
            effectColor = follow(effectColor, old.effectColor, old.defaultEffect, defaultEffect),
            patternColor = follow(patternColor, old.patternColor, old.defaultPattern, defaultPattern),
        )
    }

    fun opaque(): ThemeSide = copy(
        background = background.solid(),
        backgroundEnd = backgroundEnd.solid(),
        key = key.solid(),
        keyPressed = keyPressed.solid(),
        keyAction = keyAction.solid(),
        keyPreview = keyPreview.solid(),
        label = label.solid(),
        hint = hint.solid(),
        keyBorder = keyBorder.solid(),
        frame = frame.solid(),
        candidateBar = candidateBar.solid(),
        candidateSelected = candidateSelected.solid(),
        candidateUnselected = candidateUnselected.solid(),
        candidateText = candidateText.solid(),
        candidatePressed = candidatePressed.solid(),
        spaceLabel = spaceLabel.solid(),
        text = text.solid(),
        accent = accent.solid(),
        candidateHint = candidateHint.solid(),
        actionLabel = actionLabel.solid(),
        toneKey = toneKey.solid(),
        toneLabel = toneLabel.solid(),
        spaceKey = spaceKey.solid(),
        enterKey = enterKey.solid(),
        enterLabel = enterLabel.solid(),
        zoneInitial = zoneInitial.solid(),
        zoneMedial = zoneMedial.solid(),
        zoneFinal = zoneFinal.solid(),
        zoneTone = zoneTone.solid(),
        bubbleFill = bubbleFill.solid(),
        bubbleText = bubbleText.solid(),
        effectColor = effectColor.solid(),
        patternColor = patternColor.solid(),
    )

    companion object {
        /** Initial, medial, final, tone on a light and on a dark side. */
        val ZONE_LIGHT = listOf(0xFF23417F.toInt(), 0xFFA3231F.toInt(), 0xFF0F5F4A.toInt(), 0xFF7A4A00.toInt())
        val ZONE_DARK = listOf(0xFFB9CCFF.toInt(), 0xFFFFB3A8.toInt(), 0xFF9FE3C8.toInt(), 0xFFFFD48A.toInt())
    }
}

private fun Int.solid(): Int = this or 0xFF000000.toInt()

/** What both sides share. Out of range values are clamped by [clamped]. */
internal data class ThemeShape(
    val backgroundKind: BackgroundKind = BackgroundKind.SOLID,
    val dimPercent: Int = 0,
    val blur: Int = 0,
    val windowAlphaPercent: Int = 100,
    val keyThroughPercent: Int = 0,
    val keyBorderStyle: KeyBorderStyle = KeyBorderStyle.NONE,
    val keyBorderDp: Float = 1f,
    val keyCornerDp: Int = 11,
    val frameEnabled: Boolean = false,
    val frameDp: Float = 1f,
    val frameCornerDp: Int = 0,
    val candidateBarOwn: Boolean = false,
    val candidateThroughPercent: Int = 0,
    val animation: KeyAnimation = KeyAnimation.NONE,
    val previewLingerMs: Int = 0,
    val keyLayout: KeyLayout = KeyLayout.SPLIT,
    val cornerKind: CornerKind = CornerKind.ROUND,
    /** Space between two keys side by side, in dp. [GAP_UNSET] keeps the keyboard's own gap. */
    val keyGapXDp: Int = GAP_UNSET,
    val keyGapYDp: Int = GAP_UNSET,
    val tonePill: Boolean = false,
    val capDepthDp: Int = 5,
    val keyShadowPercent: Int = 0,
    val keyGlossPercent: Int = 0,
    val actionLabelOwn: Boolean = false,
    val toneOwn: Boolean = false,
    val spaceOwn: Boolean = false,
    val enterOwn: Boolean = false,
    val zoneMode: ZoneMode = ZoneMode.OFF,
    val labelFont: LabelFont = LabelFont.SANS,
    val labelWeight: Int = KeyText.WEIGHT_REGULAR,
    val labelBacking: LabelBacking = LabelBacking.NONE,
    val labelSp: Int = KeyText.LABEL_SP_DEFAULT,
    /** [KeyText.TONE_UNSET] keeps the stock tone drawing. */
    val toneSp: Int = KeyText.TONE_UNSET,
    /** [KeyText.ICON_UNSET] keeps the stock icon size. */
    val iconDp: Int = KeyText.ICON_UNSET,
    val labelAlign: LabelAlign = LabelAlign.CENTER,
    val cornerHint: CornerHint = CornerHint.NONE,
    /** The space key's text. Null keeps the text the layout gives it. Empty draws nothing. */
    val spaceText: String? = null,
    val candidateStyle: CandidateStyle = CandidateStyle.CHIP,
    /** [CandidateLook.BAR_UNSET] keeps the bar as tall as its content. */
    val candidateBarDp: Int = CandidateLook.BAR_UNSET,
    val candidateSp: Int = CandidateLook.DEFAULT_SP,
    val candidateFirstBig: Boolean = false,
    val candidateCornerDp: Int = CandidateLook.DEFAULT_CORNER_DP,
    val readingPlace: ReadingPlace = ReadingPlace.BUBBLE,
    val bubbleOwn: Boolean = false,
    /** Tools shown in the candidate bar while nothing is typed. In the order they were added. */
    val idleTools: List<IdleTool> = emptyList(),
    /** 50..200. Every key animation divides its time by this. */
    val effectSpeedPercent: Int = KeyEffects.SPEED_DEFAULT,
    val keySound: KeySound = KeySound.NONE,
    val keySoundVolume: Int = KeyEffects.VOLUME_DEFAULT,
    /** Direction of the gradient. Only used while the background is a gradient. */
    val gradientAngle: GradientAngle = GradientAngle.VERTICAL,
    /** Every day the first time the keyboard opens, a bundled picture is swapped for the next one. */
    val dailyImage: Boolean = false,
    val pattern: BackgroundPattern = BackgroundPattern.NONE,
    /** 5..100. How strong the pattern is drawn. */
    val patternPercent: Int = BackgroundPatterns.PERCENT_DEFAULT,
    /** 8..48. The size of one tile of the pattern. */
    val patternSizeDp: Int = BackgroundPatterns.SIZE_DEFAULT_DP,
    /** 0..24. Space left and right of the keys. Portrait only. */
    val sidePaddingDp: Int = 0,
    /** 0..40. Space under the keys, on top of the system gesture bar. */
    val bottomPaddingDp: Int = 0,
) {
    /** True when something is drawn behind the keyboard other than a flat color. */
    val hasBackdrop: Boolean
        get() = backgroundKind != BackgroundKind.SOLID || pattern != BackgroundPattern.NONE

    /** What the candidate row, the panel and the middle block draw with. */
    val candidateLook: CandidateLook
        get() = CandidateLook(
            style = candidateStyle,
            barDp = candidateBarDp,
            sp = candidateSp,
            firstBig = candidateFirstBig,
            cornerDp = candidateCornerDp,
        )

    /**
     * The border style that is drawn. Grid, cap and bare keys draw their own edge, so the stored
     * [keyBorderStyle] stays in the theme but does nothing there.
     */
    val effectiveBorder: KeyBorderStyle
        get() = if (keyLayout == KeyLayout.SPLIT || keyLayout == KeyLayout.JOINED) keyBorderStyle else KeyBorderStyle.NONE

    fun clamped(): ThemeShape = copy(
        dimPercent = dimPercent.coerceIn(0, 80),
        blur = blur.coerceIn(0, 12),
        windowAlphaPercent = windowAlphaPercent.coerceIn(0, 100),
        keyThroughPercent = keyThroughPercent.coerceIn(0, 80),
        keyBorderDp = keyBorderDp.coerceIn(0.5f, 4f),
        keyCornerDp = keyCornerDp.coerceIn(0, 20),
        frameDp = frameDp.coerceIn(0.5f, 5f),
        frameCornerDp = frameCornerDp.coerceIn(0, 32),
        candidateThroughPercent = candidateThroughPercent.coerceIn(0, 80),
        previewLingerMs = previewLingerMs.coerceIn(0, 2000),
        keyGapXDp = if (keyGapXDp < 0) GAP_UNSET else keyGapXDp.coerceIn(0, MAX_GAP_DP),
        keyGapYDp = if (keyGapYDp < 0) GAP_UNSET else keyGapYDp.coerceIn(0, MAX_GAP_DP),
        capDepthDp = capDepthDp.coerceIn(2, 9),
        keyShadowPercent = keyShadowPercent.coerceIn(0, 100),
        keyGlossPercent = keyGlossPercent.coerceIn(0, 100),
        labelWeight = KeyText.weightOf(labelWeight),
        labelSp = KeyText.labelSp(labelSp),
        toneSp = KeyText.toneSp(toneSp),
        iconDp = KeyText.iconDp(iconDp),
        spaceText = spaceText?.let { KeyText.cleanSpaceText(it) },
        candidateBarDp = CandidateLook.barDp(candidateBarDp),
        candidateSp = candidateSp.coerceIn(CandidateLook.SP_MIN, CandidateLook.SP_MAX),
        candidateCornerDp = candidateCornerDp.coerceIn(0, CandidateLook.CORNER_MAX_DP),
        idleTools = IdleTools.clean(idleTools),
        effectSpeedPercent = KeyEffects.speed(effectSpeedPercent),
        keySoundVolume = KeyEffects.volume(keySoundVolume),
        patternPercent = patternPercent.coerceIn(BackgroundPatterns.PERCENT_MIN, BackgroundPatterns.PERCENT_MAX),
        patternSizeDp = patternSizeDp.coerceIn(BackgroundPatterns.SIZE_MIN_DP, BackgroundPatterns.SIZE_MAX_DP),
        sidePaddingDp = sidePaddingDp.coerceIn(0, BackgroundSpacing.MAX_SIDE_DP),
        bottomPaddingDp = bottomPaddingDp.coerceIn(0, BackgroundSpacing.MAX_BOTTOM_DP),
    )

    companion object {
        const val GAP_UNSET = -1
        const val MAX_GAP_DP = 14
    }
}

/** Colors the panels around the keys use. Built once per theme and side, not while drawing. */
internal data class PanelColors(
    val background: Int,
    val key: Int,
    val keyAction: Int,
    val text: Int,
    val hint: Int,
    val emojiTabSelected: Int,
    val emojiTab: Int,
    val inkPad: Int,
    val wave: Int,
    val bubbleFill: Int,
    val bubbleText: Int,
    /** What the emoji, handwriting and voice panels fill with. Transparent over a gradient or picture. */
    val surface: Int = background,
    /** Corner of the panel keys. 0 keeps the stock square fill. */
    val keyCornerDp: Int = 0,
    /** The weight menu's face and icon. They follow the candidate colors, not the key colors. */
    val candidateFace: Int = key,
    val candidateText: Int = text,
    /** Corner shape of [setPanelKeyFill]. */
    val cornerKind: CornerKind = CornerKind.ROUND,
    /** Corner of the menus that belong to the candidates. */
    val candidateCornerDp: Int = CandidateLook.DEFAULT_CORNER_DP,
) {
    companion object {
        /** The colors each panel had before themes. Used while the theme is the stock paper. */
        fun stock(night: Boolean): PanelColors {
            val base = KeyboardPalette.of(night)
            return PanelColors(
                background = base.background,
                key = base.key,
                keyAction = base.keyAction,
                text = base.text,
                hint = base.hint,
                emojiTabSelected = 0xFF1A73E8.toInt(),
                emojiTab = if (night) 0xFFCCCCCC.toInt() else 0xFF555555.toInt(),
                inkPad = if (night) 0xFF2C2C2E.toInt() else 0xFFFFFFFF.toInt(),
                wave = if (night) 0xFF9BB6E0.toInt() else 0xFF5C7CBA.toInt(),
                bubbleFill = 0xB32C2C2E.toInt(),
                bubbleText = 0xFFFFFFFF.toInt(),
            )
        }
    }
}

/**
 * One theme: a light side, a dark side, and the shape both share.
 * No Android types, so the unit tests run it on the JVM.
 */
internal data class ThemeSpec(
    val light: ThemeSide,
    val dark: ThemeSide,
    val shape: ThemeShape,
    val lightImage: ThemeImage = ThemeImage(),
    val darkImage: ThemeImage = ThemeImage(),
    /** The id of the [com.fskeyboard.ime.scene.KeyboardScene] that draws the keyboard, or null for the usual keys. */
    val scene: String? = null,
) {
    fun side(night: Boolean): ThemeSide = if (night) dark else light

    fun image(night: Boolean): ThemeImage = if (night) darkImage else lightImage

    /** True while both sides still carry the stock paper colors. The shape does not matter here. */
    val isDefaultPaper: Boolean
        get() {
            val paper = of(KeyboardTheme.paper())
            return light == paper.light && dark == paper.dark
        }

    /** True while nothing at all was changed from the paper theme. */
    val isStock: Boolean get() = isDefaultPaper && scene == null && shape == of(KeyboardTheme.paper()).shape

    fun resolved(night: Boolean, appearanceDir: File?): ResolvedKeyboard {
        val s = side(night)
        val through = 100 - shape.keyThroughPercent.coerceIn(0, 80)
        val palette = KeyboardPalette(
            background = s.background,
            key = colorWithAlpha(s.key, through),
            keyPressed = colorWithAlpha(s.keyPressed, through),
            keyAction = colorWithAlpha(s.keyAction, through),
            text = s.text,
            hint = s.hint,
            accent = s.accent,
            keyPreview = s.keyPreview,
        )
        val border = shape.effectiveBorder
        val borderDp = when {
            shape.keyLayout == KeyLayout.GRID -> shape.keyBorderDp.coerceAtLeast(KeyLook.GRID_MIN_LINE_DP)
            border == KeyBorderStyle.NONE -> 0f
            else -> shape.keyBorderDp
        }
        // The cap face and the bottom-edge face sit over another layer, so they are opaque.
        val solidFace = border == KeyBorderStyle.BOTTOM || shape.keyLayout == KeyLayout.CAP
        val image = if (shape.backgroundKind == BackgroundKind.IMAGE && appearanceDir != null) {
            ownImageFile(appearanceDir, night)
        } else {
            null
        }
        return ResolvedKeyboard(
            palette = if (solidFace) {
                // The block under the key must not show through, so the faces are opaque.
                palette.copy(
                    key = palette.key.solid(),
                    keyPressed = palette.keyPressed.solid(),
                    keyAction = palette.keyAction.solid(),
                )
            } else {
                palette
            },
            borderStyle = border,
            borderDp = borderDp,
            borderColor = s.keyBorder,
            labelColor = s.label,
            labelOverridden = s.spaceLabel != s.hint,
            alphaPercent = shape.windowAlphaPercent,
            animation = shape.animation,
            imageFile = image,
            cornerDp = shape.keyCornerDp,
            previewLingerMs = shape.previewLingerMs,
            layout = shape.keyLayout,
            cornerKind = shape.cornerKind,
            gapXDp = shape.keyGapXDp,
            gapYDp = shape.keyGapYDp,
            tonePill = shape.tonePill,
            capDepthDp = shape.capDepthDp,
            sidePaddingDp = shape.sidePaddingDp,
            capDarken = if (night) KeyLook.CAP_DARKEN_NIGHT else KeyLook.CAP_DARKEN_DAY,
            shadowPercent = shape.keyShadowPercent,
            glossPercent = shape.keyGlossPercent,
            coloring = KeyColoring.of(s, shape, through, solidFace, night),
            text = KeyTextStyle.of(shape, night),
            effectColor = if (s.effectColor != s.defaultEffect) s.effectColor else null,
            effectSpeedPercent = shape.effectSpeedPercent,
            keySound = shape.keySound,
            keySoundVolume = shape.keySoundVolume,
            bottomPaddingDp = shape.bottomPaddingDp,
            // The two old themes carry an accent of their own, but always marked the direction in blue.
            swipeColor = if (s.accent in OLD_ACCENTS) null else VisibleInk.of(s.accent, listOf(s.key)),
        )
    }

    /** [resolved] is this theme's [resolved], so it is not worked out twice. */
    fun panelLook(night: Boolean, resolved: ResolvedKeyboard): PanelLook =
        PanelLook(panelColors(night), if (isStock) null else resolved, night)

    fun candidateChrome(night: Boolean): CandidateChrome {
        val s = side(night)
        // A solid theme keeps drawing the bar color. Over a gradient or picture the bar lets the
        // background through unless the user chose a bar color.
        val clear = (shape.hasBackdrop && !shape.candidateBarOwn) || scene != null
        return CandidateChrome(
            bar = s.candidateBar,
            selected = s.candidateSelected,
            unselected = colorWithAlpha(s.candidateUnselected, 100 - shape.candidateThroughPercent.coerceIn(0, 80)),
            text = s.candidateText,
            prediction = predictionOf(s.candidateBar, s.candidateUnselected, KeyboardPalette.of(false)),
            pressed = s.candidatePressed,
            hint = s.candidateHint,
            barFill = if (clear) 0x00000000 else s.candidateBar,
            look = shape.candidateLook,
        )
    }

    /** Emoji, handwriting, voice, the weight menu and the composition bubble. */
    fun panelColors(night: Boolean): PanelColors {
        // The container behind the panel draws the background, with its picture and its opacity.
        val clear = shape.hasBackdrop || shape.windowAlphaPercent < 100
        val s = side(night)
        val see = 0x00000000
        if (isDefaultPaper && !shape.hasBackdrop && scene == null) {
            // Paper colors stay the ones each panel always had. Only what was changed is taken over.
            val stock = PanelColors.stock(night)
            return if (isStock) stock else stock.withKeysOf(shape).copy(
                surface = if (clear) see else stock.surface,
            )
        }
        return PanelColors(
            background = s.background,
            key = s.key,
            keyAction = s.keyAction,
            text = s.label,
            hint = s.hint,
            emojiTabSelected = s.label,
            emojiTab = s.hint,
            inkPad = s.key,
            wave = s.hint,
            // The bubble floats over another app, so it keeps at least 90% of its color.
            bubbleFill = colorWithAlpha(
                if (shape.bubbleOwn) s.bubbleFill else s.candidateUnselected,
                (100 - shape.candidateThroughPercent.coerceIn(0, 80)).coerceAtLeast(MIN_BUBBLE_PERCENT),
            ),
            bubbleText = if (shape.bubbleOwn) s.bubbleText else s.candidateText,
            surface = when {
                // A panel has to be read over whatever the scene draws, so only a little comes through.
                scene != null -> colorWithAlpha(s.background, SCENE_PANEL_PERCENT)
                clear -> see
                else -> s.background
            },
            candidateFace = s.candidateUnselected,
            candidateText = s.candidateText,
        ).withKeysOf(shape)
    }

    private fun PanelColors.withKeysOf(shape: ThemeShape): PanelColors = copy(
        keyCornerDp = shape.keyCornerDp,
        cornerKind = shape.cornerKind,
        candidateCornerDp = shape.candidateCornerDp,
    )

    /** The legacy override view of this theme, for the key editor in settings. */
    internal fun toOverrides(theme: KeyboardTheme, night: Boolean): AppearanceOverrides {
        val s = side(night)
        val base = of(theme).side(night)
        val baseShape = of(theme).shape
        fun differs(now: Int, was: Int): Int? = if (now != was) now else null
        return AppearanceOverrides(
            backgroundColor = differs(s.background, base.background),
            keyFill = differs(s.key, base.key),
            keyBorderEnabled = if (shape.keyBorderStyle != baseShape.keyBorderStyle) {
                shape.keyBorderStyle == KeyBorderStyle.FULL
            } else {
                null
            },
            keyBorderColor = differs(s.keyBorder, base.keyBorder),
            keyLabelColor = differs(s.label, base.label),
            alphaPercent = shape.windowAlphaPercent,
            animation = if (shape.animation != KeyAnimation.NONE) shape.animation else null,
            imageName = if (shape.backgroundKind == BackgroundKind.IMAGE) APPEARANCE_IMAGE_FILE else null,
            candidateBar = differs(s.candidateBar, base.candidateBar),
            candidateSelected = differs(s.candidateSelected, base.candidateSelected),
            candidateUnselected = differs(s.candidateUnselected, base.candidateUnselected),
            candidateText = differs(s.candidateText, base.candidateText),
        )
    }

    fun encode(): String = ThemeSpecCodec.encode(this)

    /**
     * Keeps what the user changed when the base theme flips. A value that still equals the old
     * base follows the new base. A value that differs from it was chosen, so it stays.
     */
    fun rebase(from: KeyboardTheme, to: KeyboardTheme): ThemeSpec {
        val old = ThemeSpecCodec.fields(this)
        val was = ThemeSpecCodec.fields(of(from))
        val now = ThemeSpecCodec.fields(of(to))
        val merged = LinkedHashMap<String, String>()
        for ((key, value) in old) {
            merged[key] = if (value == was[key]) now[key] ?: value else value
        }
        return ThemeSpecCodec.fromFields(merged, of(to)) ?: of(to)
    }

    companion object {
        const val PREF_KEY = "theme_spec_v1"
        const val MIN_BUBBLE_PERCENT = 90
        const val SCENE_PANEL_PERCENT = 88

        private val OLD_ACCENTS: Set<Int> = listOf(KeyboardTheme.paper(), KeyboardTheme.ink())
            .flatMap { listOf(it.light.accent, it.dark.accent) }
            .toSet()

        /** A theme with nothing overridden. Image off, border and corner as the theme says. */
        fun of(theme: KeyboardTheme): ThemeSpec = fromLegacy(theme, AppearanceOverrides.NONE)

        fun decode(raw: String?): ThemeSpec? = ThemeSpecCodec.decode(raw, of(KeyboardTheme.paper()))

        /**
         * The same picture the old theme id and the twelve override keys drew. Both sides come from
         * [resolveKeyboard] and [CandidateChrome.resolve], so nothing moves on first read.
         */
        fun fromLegacy(theme: KeyboardTheme, overrides: AppearanceOverrides): ThemeSpec {
            fun side(night: Boolean): ThemeSide {
                val r = resolveKeyboard(theme, night, overrides, appearanceDir = null)
                val c = CandidateChrome.resolve(night, overrides)
                val p = r.palette
                val zones = if (night) ThemeSide.ZONE_DARK else ThemeSide.ZONE_LIGHT
                return ThemeSide(
                    background = p.background,
                    backgroundEnd = p.background,
                    key = p.key,
                    keyPressed = p.keyPressed,
                    keyAction = p.keyAction,
                    keyPreview = p.keyPreview,
                    label = r.labelColor,
                    hint = p.hint,
                    keyBorder = r.borderColor,
                    frame = p.hint,
                    candidateBar = c.bar,
                    candidateSelected = c.selected,
                    candidateUnselected = c.unselected,
                    candidateText = c.text,
                    candidatePressed = c.pressed,
                    spaceLabel = if (r.labelOverridden) r.labelColor else p.hint,
                    text = p.text,
                    accent = p.accent,
                    candidateHint = c.hint,
                    actionLabel = r.labelColor,
                    toneKey = p.key,
                    toneLabel = r.labelColor,
                    spaceKey = p.key,
                    enterKey = p.keyAction,
                    enterLabel = r.labelColor,
                    zoneInitial = zones[0],
                    zoneMedial = zones[1],
                    zoneFinal = zones[2],
                    zoneTone = zones[3],
                ).opaque()
            }
            val light = side(false)
            val borderDp = if (theme.borderDp > 0) theme.borderDp else 1
            val shape = ThemeShape(
                backgroundKind = if (acceptedImageName(overrides.imageName) != null) {
                    BackgroundKind.IMAGE
                } else {
                    BackgroundKind.SOLID
                },
                windowAlphaPercent = overrides.alphaPercent ?: 100,
                keyBorderStyle = if (overrides.keyBorderEnabled ?: (theme.borderDp > 0)) {
                    KeyBorderStyle.FULL
                } else {
                    KeyBorderStyle.NONE
                },
                keyBorderDp = borderDp.toFloat(),
                keyCornerDp = theme.cornerDp,
                candidateBarOwn = light.candidateBar != light.background,
                animation = overrides.animation ?: KeyAnimation.NONE,
                previewLingerMs = theme.pressMs,
            ).clamped()
            return ThemeSpec(light = light, dark = side(true), shape = shape)
        }
    }
}

/**
 * `key=value` lines, first line `v=1`. Written by hand because org.json is a stub in JVM tests.
 * A missing or unreadable field takes the fallback's value. Content that is not this format at all
 * decodes to null, and the caller uses the default.
 */
internal object ThemeSpecCodec {
    private const val VERSION_LINE = "v=1"

    fun encode(spec: ThemeSpec): String {
        val lines = ArrayList<String>()
        lines += VERSION_LINE
        for ((key, value) in fields(spec)) lines += "$key=$value"
        return lines.joinToString("\n")
    }

    fun decode(raw: String?, fallback: ThemeSpec): ThemeSpec? {
        if (raw.isNullOrBlank()) return null
        val lines = raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.firstOrNull() != VERSION_LINE) return null
        val map = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val cut = line.indexOf('=')
            if (cut <= 0) return null
            map[line.substring(0, cut)] = line.substring(cut + 1)
        }
        return fromFields(map, fallback)
    }

    fun fields(spec: ThemeSpec): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        for ((prefix, side) in listOf("l" to spec.light, "d" to spec.dark)) {
            for ((name, get) in COLORS) out["$prefix.$name"] = hex(get(side))
        }
        for ((prefix, image) in listOf("l" to spec.lightImage, "d" to spec.darkImage)) {
            out["$prefix.image"] = image.image
            out["$prefix.portrait"] = image.portrait.encode()
            out["$prefix.landscape"] = image.landscape.encode()
        }
        val s = spec.shape
        out["backgroundKind"] = s.backgroundKind.name
        out["dimPercent"] = s.dimPercent.toString()
        out["blur"] = s.blur.toString()
        out["windowAlphaPercent"] = s.windowAlphaPercent.toString()
        out["keyThroughPercent"] = s.keyThroughPercent.toString()
        out["keyBorderStyle"] = s.keyBorderStyle.name
        out["keyBorderDp"] = s.keyBorderDp.toString()
        out["keyCornerDp"] = s.keyCornerDp.toString()
        out["frameEnabled"] = s.frameEnabled.toString()
        out["frameDp"] = s.frameDp.toString()
        out["frameCornerDp"] = s.frameCornerDp.toString()
        out["candidateBarOwn"] = s.candidateBarOwn.toString()
        out["candidateThroughPercent"] = s.candidateThroughPercent.toString()
        out["animation"] = s.animation.stored()
        out["previewLingerMs"] = s.previewLingerMs.toString()
        out["keyLayout"] = s.keyLayout.name
        out["cornerKind"] = s.cornerKind.name
        out["keyGapXDp"] = s.keyGapXDp.toString()
        out["keyGapYDp"] = s.keyGapYDp.toString()
        out["tonePill"] = s.tonePill.toString()
        out["capDepthDp"] = s.capDepthDp.toString()
        out["keyShadowPercent"] = s.keyShadowPercent.toString()
        out["keyGlossPercent"] = s.keyGlossPercent.toString()
        out["actionLabelOwn"] = s.actionLabelOwn.toString()
        out["toneOwn"] = s.toneOwn.toString()
        out["spaceOwn"] = s.spaceOwn.toString()
        out["enterOwn"] = s.enterOwn.toString()
        out["zoneMode"] = s.zoneMode.name
        out["labelFont"] = s.labelFont.name
        out["labelWeight"] = s.labelWeight.toString()
        out["labelBacking"] = s.labelBacking.name
        out["labelSp"] = s.labelSp.toString()
        out["toneSp"] = s.toneSp.toString()
        out["iconDp"] = s.iconDp.toString()
        out["labelAlign"] = s.labelAlign.name
        out["cornerHint"] = s.cornerHint.name
        // A theme that never set the text writes no line, so an old reader and a new one agree.
        s.spaceText?.let { out["spaceText"] = KeyText.encodeSpaceText(it) }
        out["candidateStyle"] = s.candidateStyle.name
        out["candidateBarDp"] = s.candidateBarDp.toString()
        out["candidateSp"] = s.candidateSp.toString()
        out["candidateFirstBig"] = s.candidateFirstBig.toString()
        out["candidateCornerDp"] = s.candidateCornerDp.toString()
        out["readingPlace"] = s.readingPlace.name
        out["bubbleOwn"] = s.bubbleOwn.toString()
        out["idleTools"] = IdleTools.encode(s.idleTools)
        out["effectSpeedPercent"] = s.effectSpeedPercent.toString()
        out["keySound"] = s.keySound.stored()
        out["keySoundVolume"] = s.keySoundVolume.toString()
        out["gradientAngle"] = s.gradientAngle.name
        out["dailyImage"] = s.dailyImage.toString()
        out["pattern"] = s.pattern.name
        out["patternPercent"] = s.patternPercent.toString()
        out["patternSizeDp"] = s.patternSizeDp.toString()
        out["sidePaddingDp"] = s.sidePaddingDp.toString()
        out["bottomPaddingDp"] = s.bottomPaddingDp.toString()
        // Only a theme with a scene has the line, so every other theme is stored as before.
        spec.scene?.let { out["scene"] = it }
        return out
    }

    fun fromFields(map: Map<String, String>, fallback: ThemeSpec): ThemeSpec? {
        fun side(prefix: String, base: ThemeSide): ThemeSide {
            var next = base
            for ((name, get) in COLORS) {
                val parsed = parseHex(map["$prefix.$name"]) ?: continue
                if (parsed != get(next)) next = withColor(next, name, parsed)
            }
            // A color the old save did not have follows the color it starts from, so it still looks
            // like the key it belongs to.
            fun missing(name: String) = parseHex(map["$prefix.$name"]) == null
            if (missing("actionLabel")) next = next.copy(actionLabel = next.label)
            if (missing("toneKey")) next = next.copy(toneKey = next.key)
            if (missing("toneLabel")) next = next.copy(toneLabel = next.label)
            if (missing("spaceKey")) next = next.copy(spaceKey = next.key)
            if (missing("enterKey")) next = next.copy(enterKey = next.keyAction)
            if (missing("enterLabel")) next = next.copy(enterLabel = next.label)
            if (missing("bubbleFill")) next = next.copy(bubbleFill = next.candidateUnselected)
            if (missing("bubbleText")) next = next.copy(bubbleText = next.candidateText)
            if (missing("effectColor")) next = next.copy(effectColor = next.defaultEffect)
            if (missing("patternColor")) next = next.copy(patternColor = next.defaultPattern)
            return next.opaque()
        }
        val d = fallback.shape
        fun int(key: String, default: Int): Int = map[key]?.trim()?.toIntOrNull() ?: default
        fun float(key: String, default: Float): Float {
            val value = map[key]?.trim()?.toFloatOrNull() ?: return default
            return if (value.isNaN() || value.isInfinite()) default else value
        }
        fun bool(key: String, default: Boolean): Boolean = when (map[key]?.trim()) {
            "true" -> true
            "false" -> false
            else -> default
        }
        val shape = ThemeShape(
            backgroundKind = BackgroundKind.of(map["backgroundKind"]?.trim()) ?: d.backgroundKind,
            dimPercent = int("dimPercent", d.dimPercent),
            blur = int("blur", d.blur),
            windowAlphaPercent = int("windowAlphaPercent", d.windowAlphaPercent),
            keyThroughPercent = int("keyThroughPercent", d.keyThroughPercent),
            keyBorderStyle = KeyBorderStyle.of(map["keyBorderStyle"]?.trim()) ?: d.keyBorderStyle,
            keyBorderDp = float("keyBorderDp", d.keyBorderDp),
            keyCornerDp = int("keyCornerDp", d.keyCornerDp),
            frameEnabled = bool("frameEnabled", d.frameEnabled),
            frameDp = float("frameDp", d.frameDp),
            frameCornerDp = int("frameCornerDp", d.frameCornerDp),
            candidateBarOwn = bool("candidateBarOwn", d.candidateBarOwn),
            candidateThroughPercent = int("candidateThroughPercent", d.candidateThroughPercent),
            animation = map["animation"]?.trim()?.let { KeyAnimation.of(it) } ?: d.animation,
            previewLingerMs = int("previewLingerMs", d.previewLingerMs),
            keyLayout = KeyLayout.of(map["keyLayout"]?.trim()) ?: d.keyLayout,
            cornerKind = CornerKind.of(map["cornerKind"]?.trim()) ?: d.cornerKind,
            keyGapXDp = int("keyGapXDp", d.keyGapXDp),
            keyGapYDp = int("keyGapYDp", d.keyGapYDp),
            tonePill = bool("tonePill", d.tonePill),
            capDepthDp = int("capDepthDp", d.capDepthDp),
            keyShadowPercent = int("keyShadowPercent", d.keyShadowPercent),
            keyGlossPercent = int("keyGlossPercent", d.keyGlossPercent),
            actionLabelOwn = bool("actionLabelOwn", d.actionLabelOwn),
            toneOwn = bool("toneOwn", d.toneOwn),
            spaceOwn = bool("spaceOwn", d.spaceOwn),
            enterOwn = bool("enterOwn", d.enterOwn),
            zoneMode = ZoneMode.of(map["zoneMode"]?.trim()) ?: d.zoneMode,
            labelFont = LabelFont.of(map["labelFont"]?.trim()) ?: d.labelFont,
            labelWeight = int("labelWeight", d.labelWeight),
            labelBacking = LabelBacking.of(map["labelBacking"]?.trim()) ?: d.labelBacking,
            labelSp = int("labelSp", d.labelSp),
            toneSp = int("toneSp", d.toneSp),
            iconDp = int("iconDp", d.iconDp),
            labelAlign = LabelAlign.of(map["labelAlign"]?.trim()) ?: d.labelAlign,
            cornerHint = CornerHint.of(map["cornerHint"]?.trim()) ?: d.cornerHint,
            spaceText = map["spaceText"]?.let { KeyText.decodeSpaceText(it.trim()) } ?: d.spaceText,
            candidateStyle = CandidateStyle.of(map["candidateStyle"]?.trim()) ?: d.candidateStyle,
            candidateBarDp = int("candidateBarDp", d.candidateBarDp),
            candidateSp = int("candidateSp", d.candidateSp),
            candidateFirstBig = bool("candidateFirstBig", d.candidateFirstBig),
            candidateCornerDp = int("candidateCornerDp", d.candidateCornerDp),
            readingPlace = ReadingPlace.of(map["readingPlace"]?.trim()) ?: d.readingPlace,
            bubbleOwn = bool("bubbleOwn", d.bubbleOwn),
            idleTools = map["idleTools"]?.let { IdleTools.decode(it) } ?: d.idleTools,
            effectSpeedPercent = int("effectSpeedPercent", d.effectSpeedPercent),
            keySound = map["keySound"]?.let { KeySound.of(it) } ?: d.keySound,
            keySoundVolume = int("keySoundVolume", d.keySoundVolume),
            gradientAngle = GradientAngle.of(map["gradientAngle"]?.trim()) ?: d.gradientAngle,
            dailyImage = bool("dailyImage", d.dailyImage),
            pattern = BackgroundPattern.of(map["pattern"]?.trim()) ?: d.pattern,
            patternPercent = int("patternPercent", d.patternPercent),
            patternSizeDp = int("patternSizeDp", d.patternSizeDp),
            sidePaddingDp = int("sidePaddingDp", d.sidePaddingDp),
            bottomPaddingDp = int("bottomPaddingDp", d.bottomPaddingDp),
        ).clamped()
        fun image(prefix: String, base: ThemeImage): ThemeImage = ThemeImage(
            image = map["$prefix.image"]?.let { ThemeImage.cleanImage(it) } ?: base.image,
            portrait = ImagePosition.decode(map["$prefix.portrait"]) ?: base.portrait,
            landscape = ImagePosition.decode(map["$prefix.landscape"]) ?: base.landscape,
        )
        return ThemeSpec(
            light = side("l", fallback.light),
            dark = side("d", fallback.dark),
            shape = shape,
            lightImage = image("l", fallback.lightImage),
            darkImage = image("d", fallback.darkImage),
            scene = map["scene"]?.trim()?.takeIf { it.matches(SCENE_ID) },
        )
    }

    private val SCENE_ID = Regex("[a-z0-9_]{1,32}")

    private val COLORS: List<Pair<String, (ThemeSide) -> Int>> = listOf(
        "background" to { s -> s.background },
        "backgroundEnd" to { s -> s.backgroundEnd },
        "key" to { s -> s.key },
        "keyPressed" to { s -> s.keyPressed },
        "keyAction" to { s -> s.keyAction },
        "keyPreview" to { s -> s.keyPreview },
        "label" to { s -> s.label },
        "hint" to { s -> s.hint },
        "keyBorder" to { s -> s.keyBorder },
        "frame" to { s -> s.frame },
        "candidateBar" to { s -> s.candidateBar },
        "candidateSelected" to { s -> s.candidateSelected },
        "candidateUnselected" to { s -> s.candidateUnselected },
        "candidateText" to { s -> s.candidateText },
        "candidatePressed" to { s -> s.candidatePressed },
        "spaceLabel" to { s -> s.spaceLabel },
        "text" to { s -> s.text },
        "accent" to { s -> s.accent },
        "candidateHint" to { s -> s.candidateHint },
        "actionLabel" to { s -> s.actionLabel },
        "toneKey" to { s -> s.toneKey },
        "toneLabel" to { s -> s.toneLabel },
        "spaceKey" to { s -> s.spaceKey },
        "enterKey" to { s -> s.enterKey },
        "enterLabel" to { s -> s.enterLabel },
        "zoneInitial" to { s -> s.zoneInitial },
        "zoneMedial" to { s -> s.zoneMedial },
        "zoneFinal" to { s -> s.zoneFinal },
        "zoneTone" to { s -> s.zoneTone },
        "bubbleFill" to { s -> s.bubbleFill },
        "bubbleText" to { s -> s.bubbleText },
        "effectColor" to { s -> s.effectColor },
        "patternColor" to { s -> s.patternColor },
    )

    private fun withColor(side: ThemeSide, name: String, value: Int): ThemeSide = when (name) {
        "background" -> side.copy(background = value)
        "backgroundEnd" -> side.copy(backgroundEnd = value)
        "key" -> side.copy(key = value)
        "keyPressed" -> side.copy(keyPressed = value)
        "keyAction" -> side.copy(keyAction = value)
        "keyPreview" -> side.copy(keyPreview = value)
        "label" -> side.copy(label = value)
        "hint" -> side.copy(hint = value)
        "keyBorder" -> side.copy(keyBorder = value)
        "frame" -> side.copy(frame = value)
        "candidateBar" -> side.copy(candidateBar = value)
        "candidateSelected" -> side.copy(candidateSelected = value)
        "candidateUnselected" -> side.copy(candidateUnselected = value)
        "candidateText" -> side.copy(candidateText = value)
        "candidatePressed" -> side.copy(candidatePressed = value)
        "spaceLabel" -> side.copy(spaceLabel = value)
        "text" -> side.copy(text = value)
        "accent" -> side.copy(accent = value)
        "candidateHint" -> side.copy(candidateHint = value)
        "actionLabel" -> side.copy(actionLabel = value)
        "toneKey" -> side.copy(toneKey = value)
        "toneLabel" -> side.copy(toneLabel = value)
        "spaceKey" -> side.copy(spaceKey = value)
        "enterKey" -> side.copy(enterKey = value)
        "enterLabel" -> side.copy(enterLabel = value)
        "zoneInitial" -> side.copy(zoneInitial = value)
        "zoneMedial" -> side.copy(zoneMedial = value)
        "zoneFinal" -> side.copy(zoneFinal = value)
        "zoneTone" -> side.copy(zoneTone = value)
        "bubbleFill" -> side.copy(bubbleFill = value)
        "bubbleText" -> side.copy(bubbleText = value)
        "effectColor" -> side.copy(effectColor = value)
        "patternColor" -> side.copy(patternColor = value)
        else -> side
    }

    private fun hex(color: Int): String {
        val digits = (color and 0xFFFFFF).toString(16).uppercase()
        return digits.padStart(6, '0')
    }

    private fun parseHex(raw: String?): Int? {
        val text = raw?.trim() ?: return null
        if (text.length != 6) return null
        val value = text.toIntOrNull(16) ?: return null
        if (value < 0) return null
        return value or 0xFF000000.toInt()
    }
}
