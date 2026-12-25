package com.fskeyboard.ime.scene

import com.fskeyboard.ime.ui.CandidateStyle
import com.fskeyboard.ime.ui.ThemeGenerator
import com.fskeyboard.ime.ui.ThemeShape
import com.fskeyboard.ime.ui.ThemeSide
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.contrastRatio
import com.fskeyboard.ime.ui.mix
import com.fskeyboard.ime.ui.pressedFill

/** The few colors of one side of a scene that everything the scene does not draw is made of. */
internal class SceneColors(
    val background: Int,
    val key: Int,
    val action: Int,
    val label: Int,
    val hint: Int,
    val accent: Int,
    /** The first candidate, where the scene does not draw it. */
    val chosen: Int,
) {
    fun side(base: ThemeSide, night: Boolean): ThemeSide {
        val zones = if (night) ThemeSide.ZONE_DARK else ThemeSide.ZONE_LIGHT
        return base.copy(
            background = background,
            backgroundEnd = background,
            key = key,
            keyPressed = pressedFill(key),
            keyAction = action,
            keyPreview = key,
            label = label,
            hint = hint,
            keyBorder = mix(key, label, 0.3f),
            frame = accent,
            candidateBar = background,
            candidateSelected = chosen,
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
            enterKey = accent,
            enterLabel = if (contrastRatio(BLACK, accent) > contrastRatio(WHITE, accent)) INK else WHITE,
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

    private companion object {
        const val WHITE = 0xFFFFFFFF.toInt()
        const val BLACK = 0xFF000000.toInt()
        const val INK = 0xFF111111.toInt()
    }
}

/**
 * [current] with the scene [id] on. How the keyboard looks starts over, while what was chosen about
 * how it feels and where things are stays: the sound, the space around the keys, the tools.
 */
internal fun sceneSpec(
    current: ThemeSpec,
    id: String,
    light: SceneColors,
    dark: SceneColors,
    cornerDp: Int,
    barDp: Int = 50,
): ThemeSpec {
    val was = current.shape
    return ThemeGenerator.legible(
        current.copy(
            light = light.side(current.light, night = false),
            dark = dark.side(current.dark, night = true),
            shape = ThemeShape(
                keyCornerDp = cornerDp,
                enterOwn = true,
                candidateStyle = CandidateStyle.CHIP,
                candidateBarDp = barDp,
                candidateSp = was.candidateSp,
                readingPlace = was.readingPlace,
                cornerHint = was.cornerHint,
                idleTools = was.idleTools,
                keySound = was.keySound,
                keySoundVolume = was.keySoundVolume,
                previewLingerMs = was.previewLingerMs,
                sidePaddingDp = was.sidePaddingDp,
                bottomPaddingDp = was.bottomPaddingDp,
            ).clamped(),
            scene = id,
        ),
    )
}
