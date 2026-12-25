package com.fskeyboard.ime.settings

import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BackgroundPattern
import com.fskeyboard.ime.ui.BackgroundPatterns
import com.fskeyboard.ime.ui.GradientAngle
import com.fskeyboard.ime.ui.CandidateLook
import com.fskeyboard.ime.ui.CandidateStyle
import com.fskeyboard.ime.ui.IdleTool
import com.fskeyboard.ime.ui.IdleTools
import com.fskeyboard.ime.ui.ReadingPlace
import com.fskeyboard.ime.ui.CornerHint
import com.fskeyboard.ime.ui.CornerKind
import com.fskeyboard.ime.ui.CropRect
import com.fskeyboard.ime.ui.ImagePosition
import com.fskeyboard.ime.ui.KeyAnimation
import com.fskeyboard.ime.ui.KeyEffects
import com.fskeyboard.ime.ui.KeySound
import com.fskeyboard.ime.ui.KeyBorderStyle
import com.fskeyboard.ime.ui.KeyGroup
import com.fskeyboard.ime.ui.KeyLayout
import com.fskeyboard.ime.ui.LabelAlign
import com.fskeyboard.ime.ui.LabelBacking
import com.fskeyboard.ime.ui.LabelFont
import com.fskeyboard.ime.ui.KeyboardTheme
import com.fskeyboard.ime.ui.OwnDefaults
import com.fskeyboard.ime.ui.ParticleMotion
import com.fskeyboard.ime.ui.ThemeGenerator
import com.fskeyboard.ime.ui.ThemeLegibility
import com.fskeyboard.ime.ui.ThemePresets
import com.fskeyboard.ime.ui.ThemeShape
import com.fskeyboard.ime.ui.ThemeSide
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.VisibleInk
import com.fskeyboard.ime.ui.ZoneMode
import com.fskeyboard.ime.ui.coverCrop
import com.fskeyboard.ime.ui.luminance
import com.fskeyboard.ime.ui.mix
import com.fskeyboard.ime.ui.pressedFill
import kotlin.math.roundToInt

/**
 * The six tabs under the preview. No Android types in this file, so the JVM tests can use it.
 * A tab with no rows is not shown, see [ThemeEditorRules.tabs].
 */
internal enum class ThemeTab { THEME, BACKGROUND, KEYS, TEXT, CANDIDATES, FEEL }

/** The small categories under a tab. Each belongs to one tab. */
internal enum class ThemeSection(val tab: ThemeTab) {
    THEME_SHELF(ThemeTab.THEME),
    THEME_QUICK(ThemeTab.THEME),
    THEME_SHARE(ThemeTab.THEME),
    BACKGROUND_IMAGE(ThemeTab.BACKGROUND),
    BACKGROUND_PATTERN(ThemeTab.BACKGROUND),
    BACKGROUND_FRAME(ThemeTab.BACKGROUND),
    BACKGROUND_SPACING(ThemeTab.BACKGROUND),
    KEYS_STYLE(ThemeTab.KEYS),
    KEYS_DEPTH(ThemeTab.KEYS),
    KEYS_COLORS(ThemeTab.KEYS),
    KEYS_BORDER(ThemeTab.KEYS),
    TEXT_FONT(ThemeTab.TEXT),
    TEXT_SIZE(ThemeTab.TEXT),
    TEXT_ZONES(ThemeTab.TEXT),
    TEXT_HINTS(ThemeTab.TEXT),
    CANDIDATES_STYLE(ThemeTab.CANDIDATES),
    CANDIDATES_COLORS(ThemeTab.CANDIDATES),
    CANDIDATES_READING(ThemeTab.CANDIDATES),
    CANDIDATES_TOOLS(ThemeTab.CANDIDATES),
    FEEL_VIBRATION(ThemeTab.FEEL),
    FEEL_ANIMATION(ThemeTab.FEEL),
    FEEL_SOUND(ThemeTab.FEEL),
}

/** One row of settings. [ThemeEditorRules] decides which rows a section shows. */
internal enum class ThemeItem {
    /** The saved themes as thumbnails, and the save button. Not a field of the theme. */
    SHELF,
    QUICK_COLOR,
    QUICK_PICTURE,
    QUICK_RANDOM,
    QUICK_MIRROR,
    SHARE_COPY,
    SHARE_PASTE,

    BACKGROUND_KIND,
    BACKGROUND_THUMBS,
    BACKGROUND_ADJUST,
    BACKGROUND_COLOR,
    GRADIENT_TOP,
    GRADIENT_BOTTOM,
    GRADIENT_ANGLE,
    DAILY_IMAGE,
    DIM,
    BLUR,
    KEY_THROUGH,
    WINDOW_ALPHA,

    PATTERN_KIND,
    PATTERN_COLOR,
    PATTERN_PERCENT,
    PATTERN_SIZE,

    FRAME_STYLE,
    FRAME_THICKNESS,
    FRAME_CORNER,
    FRAME_COLOR,

    SIDE_PADDING,
    BOTTOM_PADDING,

    START_STYLE,
    KEY_LAYOUT,
    KEY_CORNER_KIND,
    KEY_GAP_X,
    KEY_GAP_Y,
    TONE_PILL,
    CAP_DEPTH,
    KEY_SHADOW,
    KEY_GLOSS,
    KEY_BORDER_STYLE,
    KEY_BORDER_THICKNESS,
    KEY_CORNER,
    KEY_BORDER_COLOR,
    KEY_COLOR,
    ACTION_KEY_COLOR,
    KEY_TEXT_COLOR,

    /** The row of key kinds above the key colors. Not part of the theme. */
    KEY_GROUP,
    ACTION_LABEL_OWN,
    ACTION_LABEL_COLOR,
    TONE_OWN,
    TONE_KEY_COLOR,
    TONE_TEXT_COLOR,
    SPACE_OWN,
    SPACE_KEY_COLOR,
    SPACE_TEXT_COLOR,
    ENTER_OWN,
    ENTER_KEY_COLOR,
    ENTER_TEXT_COLOR,
    ZONE_MODE,
    ZONE_INITIAL,
    ZONE_MEDIAL,
    ZONE_FINAL,
    ZONE_TONE,
    LABEL_FONT,
    LABEL_WEIGHT,
    LABEL_BACKING,
    LABEL_SP,
    TONE_SP,
    ICON_DP,
    LABEL_ALIGN,
    CORNER_HINT,
    SPACE_TEXT,
    KEY_ANIMATION,
    EFFECT_COLOR,
    EFFECT_SPEED,
    KEY_SOUND,
    KEY_SOUND_VOLUME,

    /** Not part of the theme: the key preview switch of the keyboard preferences. */
    KEY_PREVIEW_SWITCH,

    /** Not part of the theme: the vibration preferences. */
    VIBRATION_SWITCH,
    VIBRATION_STRENGTH,

    CANDIDATE_BAR_MODE,
    CANDIDATE_BAR_COLOR,
    CANDIDATE_SELECTED,
    CANDIDATE_UNSELECTED,
    CANDIDATE_TEXT,
    CANDIDATE_THROUGH,

    CANDIDATE_STYLE,
    CANDIDATE_BAR_DP,
    CANDIDATE_SP,
    CANDIDATE_FIRST_BIG,
    CANDIDATE_CORNER,
    READING_PLACE,
    BUBBLE_OWN,
    BUBBLE_FILL,
    BUBBLE_TEXT,
    IDLE_TOOLS;

    /** Rows that are not stored in the [ThemeSpec]. They are not in the undo list. */
    val inSpec: Boolean
        get() = this != KEY_PREVIEW_SWITCH &&
            this != VIBRATION_SWITCH && this != VIBRATION_STRENGTH && this != KEY_GROUP && this != SHELF
}

/** Which sections and rows the editor shows for the current theme. Rows that would do nothing are left out. */
internal object ThemeEditorRules {
    /** The tabs that have something to show, in order. */
    fun tabs(shape: ThemeShape): List<ThemeTab> =
        ThemeTab.values().filter { sections(it, shape).isNotEmpty() }

    /** The sections of [tab] that have rows. */
    fun sections(tab: ThemeTab, shape: ThemeShape): List<ThemeSection> =
        ThemeSection.values().filter { it.tab == tab && items(it, shape).isNotEmpty() }

    /** [group] is the kind of key the colors section is showing. Other sections ignore it. */
    fun items(section: ThemeSection, shape: ThemeShape, group: KeyGroup = KeyGroup.LETTER): List<ThemeItem> = when (section) {
        ThemeSection.THEME_SHELF -> listOf(ThemeItem.SHELF)
        ThemeSection.THEME_QUICK -> quick(shape)
        ThemeSection.THEME_SHARE -> listOf(ThemeItem.SHARE_COPY, ThemeItem.SHARE_PASTE)
        ThemeSection.BACKGROUND_IMAGE -> backgroundImage(shape)
        ThemeSection.BACKGROUND_PATTERN -> pattern(shape)
        ThemeSection.BACKGROUND_FRAME -> frame(shape)
        ThemeSection.BACKGROUND_SPACING -> listOf(ThemeItem.SIDE_PADDING, ThemeItem.BOTTOM_PADDING)
        ThemeSection.KEYS_STYLE -> keyStyle(shape)
        ThemeSection.KEYS_DEPTH -> keyDepth(shape)
        ThemeSection.KEYS_COLORS -> keyColors(shape, group)
        ThemeSection.TEXT_FONT -> listOf(ThemeItem.LABEL_FONT, ThemeItem.LABEL_WEIGHT, ThemeItem.LABEL_BACKING)
        ThemeSection.TEXT_SIZE -> listOf(ThemeItem.LABEL_SP, ThemeItem.TONE_SP, ThemeItem.ICON_DP, ThemeItem.LABEL_ALIGN)
        ThemeSection.TEXT_ZONES -> zones(shape)
        ThemeSection.TEXT_HINTS -> listOf(ThemeItem.CORNER_HINT, ThemeItem.SPACE_TEXT)
        ThemeSection.KEYS_BORDER -> keyBorder(shape)
        ThemeSection.CANDIDATES_STYLE -> candidateStyle(shape)
        ThemeSection.CANDIDATES_COLORS -> candidates(shape)
        ThemeSection.CANDIDATES_READING -> reading(shape)
        ThemeSection.CANDIDATES_TOOLS -> listOf(ThemeItem.IDLE_TOOLS)
        ThemeSection.FEEL_ANIMATION -> animation(shape)
        ThemeSection.FEEL_VIBRATION -> listOf(ThemeItem.VIBRATION_SWITCH, ThemeItem.VIBRATION_STRENGTH)
        ThemeSection.FEEL_SOUND -> sound(shape)
    }

    /** Picking colors from the background picture only makes sense while the background is one. */
    private fun quick(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.QUICK_COLOR
        if (shape.backgroundKind == BackgroundKind.IMAGE) out += ThemeItem.QUICK_PICTURE
        out += ThemeItem.QUICK_RANDOM
        out += ThemeItem.QUICK_MIRROR
        return out
    }

    /** Speed and color only show for an animation that uses them. */
    private fun animation(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.KEY_ANIMATION
        if (shape.animation != KeyAnimation.NONE) out += ThemeItem.EFFECT_SPEED
        if (shape.animation == KeyAnimation.RIPPLE || KeyEffects.overlay(shape.animation)) out += ThemeItem.EFFECT_COLOR
        out += ThemeItem.KEY_PREVIEW_SWITCH
        return out
    }

    private fun sound(shape: ThemeShape): List<ThemeItem> =
        if (shape.keySound == KeySound.NONE) {
            listOf(ThemeItem.KEY_SOUND)
        } else {
            listOf(ThemeItem.KEY_SOUND, ThemeItem.KEY_SOUND_VOLUME)
        }

    /** The section a tab opens on when it has none remembered, or null for a tab with nothing. */
    fun firstSection(tab: ThemeTab, shape: ThemeShape): ThemeSection? = sections(tab, shape).firstOrNull()

    private fun backgroundImage(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.BACKGROUND_KIND
        when (shape.backgroundKind) {
            BackgroundKind.IMAGE -> {
                out += ThemeItem.BACKGROUND_THUMBS
                out += ThemeItem.BACKGROUND_ADJUST
                out += ThemeItem.DAILY_IMAGE
                out += ThemeItem.DIM
                out += ThemeItem.BLUR
            }
            BackgroundKind.SOLID -> out += ThemeItem.BACKGROUND_COLOR
            BackgroundKind.GRADIENT -> {
                out += ThemeItem.GRADIENT_TOP
                out += ThemeItem.GRADIENT_BOTTOM
                out += ThemeItem.GRADIENT_ANGLE
            }
        }
        out += ThemeItem.KEY_THROUGH
        out += ThemeItem.WINDOW_ALPHA
        return out
    }

    /** Color, strength and size only show once there is a pattern. */
    private fun pattern(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.PATTERN_KIND
        if (shape.pattern != BackgroundPattern.NONE) {
            out += ThemeItem.PATTERN_COLOR
            out += ThemeItem.PATTERN_PERCENT
            out += ThemeItem.PATTERN_SIZE
        }
        return out
    }

    private fun frame(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.FRAME_STYLE
        if (shape.frameEnabled) {
            out += ThemeItem.FRAME_THICKNESS
            out += ThemeItem.FRAME_CORNER
            out += ThemeItem.FRAME_COLOR
        }
        return out
    }

    private fun keyStyle(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.START_STYLE
        out += ThemeItem.KEY_LAYOUT
        // A grid and bare keys have no gap and no corner to shape.
        if (shape.keyLayout != KeyLayout.GRID && shape.keyLayout != KeyLayout.BARE) {
            out += ThemeItem.KEY_CORNER
            out += ThemeItem.KEY_CORNER_KIND
            out += ThemeItem.KEY_GAP_X
            out += ThemeItem.KEY_GAP_Y
        }
        if (shape.keyLayout == KeyLayout.SPLIT || shape.keyLayout == KeyLayout.CAP) out += ThemeItem.TONE_PILL
        return out
    }

    private fun keyDepth(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        if (shape.keyLayout == KeyLayout.CAP) out += ThemeItem.CAP_DEPTH
        if (shape.keyLayout == KeyLayout.SPLIT || shape.keyLayout == KeyLayout.JOINED || shape.keyLayout == KeyLayout.CAP) {
            out += ThemeItem.KEY_SHADOW
        }
        if (shape.keyLayout == KeyLayout.SPLIT || shape.keyLayout == KeyLayout.CAP) out += ThemeItem.KEY_GLOSS
        return out
    }

    /** The picker on top, then only the settings of the chosen kind of key. */
    private fun keyColors(shape: ThemeShape, group: KeyGroup): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.KEY_GROUP
        when (group) {
            KeyGroup.LETTER -> {
                out += ThemeItem.KEY_COLOR
                out += ThemeItem.KEY_TEXT_COLOR
            }
            KeyGroup.ACTION -> {
                out += ThemeItem.ACTION_KEY_COLOR
                out += ThemeItem.ACTION_LABEL_OWN
                if (shape.actionLabelOwn) out += ThemeItem.ACTION_LABEL_COLOR
            }
            KeyGroup.TONE -> {
                out += ThemeItem.TONE_OWN
                if (shape.toneOwn) {
                    out += ThemeItem.TONE_KEY_COLOR
                    out += ThemeItem.TONE_TEXT_COLOR
                }
            }
            KeyGroup.SPACE -> {
                out += ThemeItem.SPACE_OWN
                if (shape.spaceOwn) {
                    out += ThemeItem.SPACE_KEY_COLOR
                    out += ThemeItem.SPACE_TEXT_COLOR
                }
            }
            KeyGroup.ENTER -> {
                out += ThemeItem.ENTER_OWN
                if (shape.enterOwn) {
                    out += ThemeItem.ENTER_KEY_COLOR
                    out += ThemeItem.ENTER_TEXT_COLOR
                }
            }
        }
        return out
    }

    private fun zones(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.ZONE_MODE
        if (shape.zoneMode != ZoneMode.OFF) {
            out += ThemeItem.ZONE_INITIAL
            out += ThemeItem.ZONE_MEDIAL
            out += ThemeItem.ZONE_FINAL
            out += ThemeItem.ZONE_TONE
        }
        return out
    }

    private fun keyBorder(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        when (shape.keyLayout) {
            KeyLayout.SPLIT, KeyLayout.JOINED -> {
                out += ThemeItem.KEY_BORDER_STYLE
                if (shape.keyBorderStyle != KeyBorderStyle.NONE) {
                    out += ThemeItem.KEY_BORDER_THICKNESS
                    out += ThemeItem.KEY_BORDER_COLOR
                }
            }
            // The grid lines use the same thickness and color. The stored style is kept.
            KeyLayout.GRID -> {
                out += ThemeItem.KEY_BORDER_THICKNESS
                out += ThemeItem.KEY_BORDER_COLOR
            }
            KeyLayout.CAP, KeyLayout.BARE -> Unit
        }
        return out
    }

    /** The corner is for boxes only, so the other styles do not offer it. */
    private fun candidateStyle(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.CANDIDATE_STYLE
        out += ThemeItem.CANDIDATE_BAR_DP
        out += ThemeItem.CANDIDATE_SP
        out += ThemeItem.CANDIDATE_FIRST_BIG
        if (shape.candidateStyle == CandidateStyle.CHIP) out += ThemeItem.CANDIDATE_CORNER
        return out
    }

    /** The bubble colors only matter while the reading floats. The landscape bar has its own reading row. */
    private fun reading(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        out += ThemeItem.READING_PLACE
        if (shape.readingPlace == ReadingPlace.BUBBLE) {
            out += ThemeItem.BUBBLE_OWN
            if (shape.bubbleOwn) {
                out += ThemeItem.BUBBLE_FILL
                out += ThemeItem.BUBBLE_TEXT
            }
        }
        return out
    }

    /** The preview drops to the not-typing state on the tools page, so the tools can be seen. */
    fun previewIdle(tab: ThemeTab, section: ThemeSection?): Boolean =
        tab == ThemeTab.CANDIDATES && section == ThemeSection.CANDIDATES_TOOLS

    private fun candidates(shape: ThemeShape): List<ThemeItem> {
        val out = ArrayList<ThemeItem>()
        // Over a plain color the bar always draws its own color, so there is no choice to make.
        if (shape.hasBackdrop) out += ThemeItem.CANDIDATE_BAR_MODE
        if (!shape.hasBackdrop || shape.candidateBarOwn) {
            out += ThemeItem.CANDIDATE_BAR_COLOR
        }
        out += ThemeItem.CANDIDATE_SELECTED
        out += ThemeItem.CANDIDATE_UNSELECTED
        out += ThemeItem.CANDIDATE_TEXT
        out += ThemeItem.CANDIDATE_THROUGH
        return out
    }
}

/**
 * Where the editor is: the tab, and the section each tab was last left on. A tab with nothing
 * remembered, or whose remembered section has gone, opens on its first section.
 */
internal class ThemeEditorNav(var tab: ThemeTab = ThemeTab.THEME) {
    private val last = HashMap<ThemeTab, ThemeSection>()

    /** The editor's home shows, the list its pages are opened from. */
    var home: Boolean = true
        private set

    fun goHome() {
        home = true
        tab = ThemeTab.THEME
    }

    /** Which kind of key the key colors section shows. Not stored in the theme. */
    var keyGroup: KeyGroup = KeyGroup.LETTER

    /** The section shown now, or null when the tab has none. */
    fun section(shape: ThemeShape): ThemeSection? {
        val all = ThemeEditorRules.sections(tab, shape)
        val kept = last[tab]
        return if (kept != null && kept in all) kept else all.firstOrNull()
    }

    fun select(section: ThemeSection) {
        home = false
        tab = section.tab
        last[section.tab] = section
    }

    /** Moves to [next], keeping what that tab remembered. */
    fun selectTab(next: ThemeTab) {
        home = false
        tab = next
    }

    /** The section each tab was last on. */
    fun remembered(): List<ThemeSection> = ThemeTab.values().mapNotNull { last[it] }

    /** Goes back to a saved place. Names this version does not know are left out. */
    fun restore(place: ThemeEditorPlace) {
        for (name in place.sections) ThemeSection.values().firstOrNull { it.name == name }?.let { last[it.tab] = it }
        ThemeTab.values().firstOrNull { it.name == place.tab }?.let { tab = it }
        KeyGroup.values().firstOrNull { it.name == place.keyGroup }?.let { keyGroup = it }
        home = place.home
    }

    /** The tab to show: [tab], or the first tab that has something when it has gone. */
    fun fixTab(shape: ThemeShape) {
        val tabs = ThemeEditorRules.tabs(shape)
        if (tab !in tabs && tabs.isNotEmpty()) tab = tabs.first()
    }
}

/** Where the user is in the editor, as one line of text that survives a turn of the phone. */
internal data class ThemeEditorPlace(
    val tab: String,
    val sections: List<String>,
    val keyGroup: String,
    val panel: String,
    val night: Boolean,
    val expanded: Boolean,
    val scroll: Int,
    val positionOpen: Boolean,
    val home: Boolean = false,
) {
    fun encode(): String =
        listOf(tab, sections.joinToString(","), keyGroup, panel, night, expanded, scroll, positionOpen, home).joinToString("|")

    companion object {
        fun decode(text: String?): ThemeEditorPlace? {
            val parts = text?.split("|") ?: return null
            if (parts.size != 9) return null
            return ThemeEditorPlace(
                tab = parts[0],
                sections = parts[1].split(",").filter { it.isNotEmpty() },
                keyGroup = parts[2],
                panel = parts[3],
                night = parts[4].toBoolean(),
                expanded = parts[5].toBoolean(),
                scroll = (parts[6].toIntOrNull() ?: 0).coerceAtLeast(0),
                positionOpen = parts[7].toBoolean(),
                home = parts[8].toBoolean(),
            )
        }
    }
}

/** What a tap on the preview landed on. */
internal enum class PreviewTarget { KEY, CANDIDATE, GAP }

/** Which place a tap on the preview opens. In the feel tab a tap on a key does not leave. */
internal object PreviewJump {
    fun section(target: PreviewTarget, current: ThemeTab): ThemeSection? = when (target) {
        PreviewTarget.KEY -> if (current == ThemeTab.FEEL) null else ThemeSection.KEYS_COLORS
        PreviewTarget.CANDIDATE -> ThemeSection.CANDIDATES_COLORS
        PreviewTarget.GAP -> ThemeSection.BACKGROUND_IMAGE
    }

    /** The kind of key a tap on a key selects, or null when the tap was not on a key. */
    fun keyGroup(target: PreviewTarget, group: KeyGroup?): KeyGroup? =
        if (target == PreviewTarget.KEY) group else null
}

/**
 * Undo steps. A slider drag is one step: [begin] when the finger lands, [end] when it lifts.
 * One-shot edits use [record]. A step that changed nothing is not kept.
 */
internal class ThemeUndoStack(private val limit: Int = DEFAULT_LIMIT) {
    private val steps = ArrayList<ThemeSpec>()
    private var pending: ThemeSpec? = null

    val size: Int get() = steps.size

    fun canUndo(): Boolean = steps.isNotEmpty()

    fun record(before: ThemeSpec, after: ThemeSpec) {
        if (before == after) return
        push(before)
    }

    fun begin(before: ThemeSpec) {
        pending = before
    }

    fun end(after: ThemeSpec) {
        val before = pending ?: return
        pending = null
        record(before, after)
    }

    /** The theme before the last step, or null when there is nothing to undo. */
    fun undo(): ThemeSpec? {
        pending = null
        if (steps.isEmpty()) return null
        return steps.removeAt(steps.size - 1)
    }

    fun clear() {
        steps.clear()
        pending = null
    }

    private fun push(before: ThemeSpec) {
        steps += before
        while (steps.size > limit) steps.removeAt(0)
    }

    companion object {
        const val DEFAULT_LIMIT = 50
    }
}

/** The two starting looks above the key settings. */
internal enum class StartingStyle(val theme: () -> KeyboardTheme) {
    PAPER({ KeyboardTheme.paper() }),
    INK({ KeyboardTheme.ink() }),
}

/** Every change the editor makes to a [ThemeSpec]. Pure, so the rules can be tested. */
internal object ThemeEdits {
    private val KEY_FIELDS: (ThemeSide, ThemeSide) -> ThemeSide = { old, new ->
        old.copy(
            key = new.key,
            keyPressed = new.keyPressed,
            keyAction = new.keyAction,
            keyPreview = new.keyPreview,
            label = new.label,
            hint = new.hint,
            spaceLabel = new.spaceLabel,
            keyBorder = new.keyBorder,
            candidateSelected = new.candidateSelected,
            candidateUnselected = new.candidateUnselected,
            candidateText = new.candidateText,
            candidatePressed = new.candidatePressed,
            actionLabel = new.actionLabel,
            toneKey = new.toneKey,
            toneLabel = new.toneLabel,
            spaceKey = new.spaceKey,
            enterKey = new.enterKey,
            enterLabel = new.enterLabel,
            zoneInitial = new.zoneInitial,
            zoneMedial = new.zoneMedial,
            zoneFinal = new.zoneFinal,
            zoneTone = new.zoneTone,
        )
    }

    fun withSide(spec: ThemeSpec, night: Boolean, change: (ThemeSide) -> ThemeSide): ThemeSpec {
        return if (night) {
            spec.copy(dark = effectFollows(spec.shape.animation, spec.dark, change(spec.dark).following(spec.dark).opaque()))
        } else {
            spec.copy(light = effectFollows(spec.shape.animation, spec.light, change(spec.light).following(spec.light).opaque()))
        }
    }

    /** The color [kind] has on [side] until the user picks one. */
    private fun startColor(kind: KeyAnimation, side: ThemeSide): Int =
        ParticleMotion.ownColor(kind)?.let { VisibleInk.of(it, listOf(side.key, side.background)) } ?: side.defaultEffect

    /** Keeps the color [kind] brought along clear on [now]'s keys. One the user picked stays as it is. */
    private fun effectFollows(kind: KeyAnimation, old: ThemeSide, now: ThemeSide): ThemeSide =
        if (ParticleMotion.ownColor(kind) != null && now.effectColor == old.effectColor && old.effectColor == startColor(kind, old)) {
            now.copy(effectColor = startColor(kind, now))
        } else {
            now
        }

    /** One color makes both sides. The result passes the legibility check. */
    fun quickColor(spec: ThemeSpec, color: Int): ThemeSpec = ThemeGenerator.fromColor(spec, color)

    /** A random hue with a random key look. */
    fun randomTheme(spec: ThemeSpec, random: kotlin.random.Random): ThemeSpec = ThemeGenerator.random(spec, random)

    /** The side not being edited becomes a copy of the one that is. */
    fun mirrorSide(spec: ThemeSpec, editingNight: Boolean): ThemeSpec = ThemeGenerator.mirror(spec, editingNight)

    fun withShape(spec: ThemeSpec, change: (ThemeShape) -> ThemeShape): ThemeSpec =
        spec.copy(shape = change(spec.shape).clamped())

    /**
     * Switches the kind. [imageReady] is whether the editing side already has a picture to show.
     * Without one the first bundled picture is used, so the user never sees an empty "image".
     */
    fun setKind(spec: ThemeSpec, night: Boolean, kind: BackgroundKind, imageReady: Boolean): ThemeSpec {
        if (spec.shape.backgroundKind == kind) return spec
        if (kind == BackgroundKind.IMAGE) {
            if (!imageReady) return ThemePresets.apply(spec, "snow")
            return withShape(spec) { it.copy(backgroundKind = kind) }
        }
        var next = withShape(spec) { it.copy(backgroundKind = kind) }
        if (kind == BackgroundKind.GRADIENT) {
            // A gradient whose two ends are the same looks like nothing happened.
            next = withSide(next, night) { side ->
                if (side.backgroundEnd != side.background) {
                    side
                } else {
                    val toward = if (luminance(side.background) >= 0.5) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                    side.copy(backgroundEnd = mix(side.background, toward, 0.18f))
                }
            }
        }
        return next
    }

    /** A plain color sets both ends, so switching to a gradient later starts from it. */
    fun solidColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(background = color, backgroundEnd = color) }

    fun gradientAngle(spec: ThemeSpec, angle: GradientAngle): ThemeSpec =
        withShape(spec) { it.copy(gradientAngle = angle) }

    fun dailyImage(spec: ThemeSpec, on: Boolean): ThemeSpec =
        withShape(spec) { it.copy(dailyImage = on) }

    fun pattern(spec: ThemeSpec, pattern: BackgroundPattern): ThemeSpec =
        withShape(spec) { it.copy(pattern = pattern) }

    fun patternColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(patternColor = color) }

    fun patternPercent(spec: ThemeSpec, percent: Int): ThemeSpec =
        withShape(spec) { it.copy(patternPercent = percent) }

    fun patternSize(spec: ThemeSpec, dp: Int): ThemeSpec =
        withShape(spec) { it.copy(patternSizeDp = dp) }

    fun sidePadding(spec: ThemeSpec, dp: Int): ThemeSpec =
        withShape(spec) { it.copy(sidePaddingDp = dp) }

    fun bottomPadding(spec: ThemeSpec, dp: Int): ThemeSpec =
        withShape(spec) { it.copy(bottomPaddingDp = dp) }

    fun gradientTop(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(background = color) }

    fun gradientBottom(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(backgroundEnd = color) }

    /** The pressed face, and the preview bubble that floats over it, follow the face. */
    fun keyColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(key = color, keyPressed = pressedFill(color), keyPreview = color) }

    fun actionKeyColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(keyAction = color) }

    /** The space key's label follows, or it would keep the old color. */
    fun keyTextColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(label = color, spaceLabel = color) }

    fun actionLabelColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(actionLabel = color) }

    fun toneKeyColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(toneKey = color) }

    fun toneTextColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(toneLabel = color) }

    fun spaceKeyColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(spaceKey = color) }

    fun spaceTextColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(spaceLabel = color) }

    fun enterKeyColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(enterKey = color) }

    fun enterTextColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(enterLabel = color) }

    /** [zone] is 0 initial, 1 medial, 2 final, 3 tone. */
    fun zoneColor(spec: ThemeSpec, night: Boolean, zone: Int, color: Int): ThemeSpec =
        withSide(spec, night) {
            when (zone) {
                0 -> it.copy(zoneInitial = color)
                1 -> it.copy(zoneMedial = color)
                2 -> it.copy(zoneFinal = color)
                else -> it.copy(zoneTone = color)
            }
        }

    fun zoneMode(spec: ThemeSpec, mode: ZoneMode): ThemeSpec =
        withShape(spec) { it.copy(zoneMode = mode) }

    fun labelFont(spec: ThemeSpec, font: LabelFont): ThemeSpec =
        withShape(spec) { it.copy(labelFont = font) }

    fun labelWeight(spec: ThemeSpec, weight: Int): ThemeSpec =
        withShape(spec) { it.copy(labelWeight = weight) }

    fun labelBacking(spec: ThemeSpec, backing: LabelBacking): ThemeSpec =
        withShape(spec) { it.copy(labelBacking = backing) }

    fun labelAlign(spec: ThemeSpec, align: LabelAlign): ThemeSpec =
        withShape(spec) { it.copy(labelAlign = align) }

    fun cornerHint(spec: ThemeSpec, hint: CornerHint): ThemeSpec =
        withShape(spec) { it.copy(cornerHint = hint) }

    /** An empty text is kept: the space key then shows nothing. */
    fun spaceText(spec: ThemeSpec, text: String?): ThemeSpec =
        withShape(spec) { it.copy(spaceText = text) }

    fun actionLabelOwn(spec: ThemeSpec, own: Boolean): ThemeSpec =
        withShape(spec) { it.copy(actionLabelOwn = own) }

    /**
     * Turning a kind on for the first time has to show. A color that still looks like the key it
     * follows takes the first look; a color the user chose before is kept. Both sides get it, as
     * the switch is shared.
     */
    fun toneOwn(spec: ThemeSpec, own: Boolean): ThemeSpec = ownSwitch(spec, own, { it.copy(toneOwn = own) }) { side ->
        if (OwnDefaults.untouched(side.toneKey, side.key)) side.copy(toneKey = OwnDefaults.toneKey(side)) else side
    }

    fun spaceOwn(spec: ThemeSpec, own: Boolean): ThemeSpec = ownSwitch(spec, own, { it.copy(spaceOwn = own) }) { side ->
        if (OwnDefaults.untouched(side.spaceKey, side.key)) side.copy(spaceKey = OwnDefaults.spaceKey(side)) else side
    }

    fun enterOwn(spec: ThemeSpec, own: Boolean): ThemeSpec = ownSwitch(spec, own, { it.copy(enterOwn = own) }) { side ->
        var next = side
        if (OwnDefaults.untouched(side.enterKey, side.keyAction)) next = next.copy(enterKey = OwnDefaults.enterKey(side))
        if (OwnDefaults.untouched(side.enterLabel, side.label)) {
            next = next.copy(enterLabel = OwnDefaults.inkOn(next.enterKey))
        }
        next
    }

    private fun ownSwitch(
        spec: ThemeSpec,
        own: Boolean,
        flag: (ThemeShape) -> ThemeShape,
        first: (ThemeSide) -> ThemeSide,
    ): ThemeSpec {
        val next = withShape(spec, flag)
        if (!own) return next
        return next.copy(light = first(next.light).opaque(), dark = first(next.dark).opaque())
    }

    fun keyBorderColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(keyBorder = color) }

    fun frameColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(frame = color) }

    fun candidateBarColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(candidateBar = color) }

    fun candidateSelected(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(candidateSelected = color) }

    /** The finger-down fill is worked out from the face again. */
    fun candidateUnselected(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(candidateUnselected = color, candidatePressed = pressedFill(color)) }

    fun candidateText(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(candidateText = color) }

    /** Only "own color" turns [ThemeShape.candidateBarOwn] on. */
    fun candidateBarOwn(spec: ThemeSpec, own: Boolean): ThemeSpec =
        withShape(spec) { it.copy(candidateBarOwn = own) }

    fun candidateStyle(spec: ThemeSpec, style: CandidateStyle): ThemeSpec =
        withShape(spec) { it.copy(candidateStyle = style) }

    fun candidateBarDp(spec: ThemeSpec, dp: Int): ThemeSpec =
        withShape(spec) { it.copy(candidateBarDp = dp) }

    fun candidateSp(spec: ThemeSpec, sp: Int): ThemeSpec =
        withShape(spec) { it.copy(candidateSp = sp) }

    fun candidateFirstBig(spec: ThemeSpec, big: Boolean): ThemeSpec =
        withShape(spec) { it.copy(candidateFirstBig = big) }

    fun candidateCorner(spec: ThemeSpec, dp: Int): ThemeSpec =
        withShape(spec) { it.copy(candidateCornerDp = dp) }

    fun readingPlace(spec: ThemeSpec, place: ReadingPlace): ThemeSpec =
        withShape(spec) { it.copy(readingPlace = place) }

    fun bubbleOwn(spec: ThemeSpec, own: Boolean): ThemeSpec =
        withShape(spec) { it.copy(bubbleOwn = own) }

    fun bubbleFill(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(bubbleFill = color) }

    fun bubbleText(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(bubbleText = color) }

    /** A tap adds the tool at the end, a second tap takes it out. The seventh is not added. */
    fun toggleIdleTool(spec: ThemeSpec, tool: IdleTool): ThemeSpec =
        withShape(spec) { it.copy(idleTools = IdleTools.toggle(it.idleTools, tool)) }

    fun keyLayout(spec: ThemeSpec, layout: KeyLayout): ThemeSpec =
        withShape(spec) { it.copy(keyLayout = layout) }

    fun cornerKind(spec: ThemeSpec, kind: CornerKind): ThemeSpec =
        withShape(spec) { it.copy(cornerKind = kind) }

    /** Petals and leaves bring a color of their own, unless the user already picked one. */
    fun animation(spec: ThemeSpec, animation: KeyAnimation): ThemeSpec {
        val was = spec.shape.animation
        fun colored(side: ThemeSide): ThemeSide =
            if (side.effectColor == startColor(was, side)) side.copy(effectColor = startColor(animation, side)) else side
        return withShape(spec) { it.copy(animation = animation) }
            .copy(light = colored(spec.light), dark = colored(spec.dark))
    }

    fun effectColor(spec: ThemeSpec, night: Boolean, color: Int): ThemeSpec =
        withSide(spec, night) { it.copy(effectColor = color) }

    fun effectSpeed(spec: ThemeSpec, percent: Int): ThemeSpec =
        withShape(spec) { it.copy(effectSpeedPercent = percent) }

    fun keySound(spec: ThemeSpec, sound: KeySound): ThemeSpec =
        withShape(spec) { it.copy(keySound = sound) }

    fun keySoundVolume(spec: ThemeSpec, percent: Int): ThemeSpec =
        withShape(spec) { it.copy(keySoundVolume = percent) }

    /** Paper or ink. Colors of the keys and chips, and the key border and corner, take its values. */
    fun startingStyle(spec: ThemeSpec, style: StartingStyle): ThemeSpec {
        val base = ThemeSpec.of(style.theme())
        val solid = spec.shape.backgroundKind == BackgroundKind.SOLID
        fun side(old: ThemeSide, new: ThemeSide): ThemeSide {
            var next = KEY_FIELDS(old, new)
            if (solid) {
                // A plain color is part of the look. A gradient or a picture is the user's choice.
                next = next.copy(
                    background = new.background,
                    backgroundEnd = new.backgroundEnd,
                    candidateBar = new.candidateBar,
                )
            }
            return next.opaque()
        }
        return spec.copy(
            light = side(spec.light, base.light),
            dark = side(spec.dark, base.dark),
            shape = spec.shape.copy(
                keyBorderStyle = base.shape.keyBorderStyle,
                keyBorderDp = base.shape.keyBorderDp,
                keyCornerDp = base.shape.keyCornerDp,
                previewLingerMs = base.shape.previewLingerMs,
                candidateBarOwn = if (solid) base.shape.candidateBarOwn else spec.shape.candidateBarOwn,
                actionLabelOwn = false,
                toneOwn = false,
                spaceOwn = false,
                enterOwn = false,
                zoneMode = ZoneMode.OFF,
            ).clamped(),
        )
    }

    /** The style the keys currently match, or null once the user changed something. */
    fun matchingStyle(spec: ThemeSpec): StartingStyle? {
        for (style in StartingStyle.values()) {
            val base = ThemeSpec.of(style.theme())
            val same = KEY_FIELDS(spec.light, base.light) == spec.light &&
                KEY_FIELDS(spec.dark, base.dark) == spec.dark &&
                spec.shape.keyBorderStyle == base.shape.keyBorderStyle &&
                spec.shape.keyCornerDp == base.shape.keyCornerDp &&
                !spec.shape.actionLabelOwn && !spec.shape.toneOwn && !spec.shape.spaceOwn &&
                !spec.shape.enterOwn && spec.shape.zoneMode == ZoneMode.OFF
            if (same) return style
        }
        return null
    }

    /**
     * The new place of the picture on the editing side. A bundled picture has one place for both
     * sides, so both move together. The user's own photo keeps a place for each side.
     */
    fun position(spec: ThemeSpec, night: Boolean, landscape: Boolean, position: ImagePosition): ThemeSpec {
        val place = position.clamped()
        fun moved(image: com.fskeyboard.ime.ui.ThemeImage) =
            if (landscape) image.copy(landscape = place) else image.copy(portrait = place)
        val mine = spec.image(night)
        val preset = mine.presetId
        val other = spec.image(!night)
        val shared = preset != null && other.presetId == preset
        val light = if (!night || shared) moved(spec.lightImage) else spec.lightImage
        val dark = if (night || shared) moved(spec.darkImage) else spec.darkImage
        return spec.copy(lightImage = light, darkImage = dark)
    }
}

/** What the clarity row says about one side. */
internal enum class LegibilityIssue {
    NONE, KEYS, CANDIDATES, BOTH;

    val ok: Boolean get() = this == NONE
}

/** Thin wrapper over [ThemeLegibility] for the editor: one verdict, and a fix that checks both sides. */
internal object ThemeLegibilityCheck {
    fun issue(spec: ThemeSpec, night: Boolean, samples: List<Int>): LegibilityIssue {
        val keys = ThemeLegibility.keys(spec, night, samples) < ThemeLegibility.THRESHOLD
        val candidates = ThemeLegibility.candidates(spec, night, samples) < ThemeLegibility.THRESHOLD
        return when {
            keys && candidates -> LegibilityIssue.BOTH
            keys -> LegibilityIssue.KEYS
            candidates -> LegibilityIssue.CANDIDATES
            else -> LegibilityIssue.NONE
        }
    }

    /**
     * Fixes the editing side. The see-through share is common to both sides, so lowering it can
     * change the other side. If the other side passed before and does not now, it is fixed too.
     */
    fun fix(spec: ThemeSpec, night: Boolean, samples: List<Int>, otherSamples: List<Int>): ThemeSpec {
        val otherWasFine = issue(spec, !night, otherSamples).ok
        var next = spec
        repeat(MAX_ROUNDS) {
            val mine = samplesNow(next, night, samples)
            val other = samplesNow(next, !night, otherSamples)
            val mineFine = issue(next, night, mine).ok
            val otherFine = !otherWasFine || issue(next, !night, other).ok
            if (mineFine && otherFine) return next
            next = ThemeLegibility.fix(next, night, mine)
            if (otherWasFine) next = ThemeLegibility.fix(next, !night, samplesNow(next, !night, otherSamples))
        }
        return next
    }

    /**
     * Bare keys sit on the background, and fixing may move a plain color or gradient. Their
     * samples are read again from the spec. A picture keeps the samples worked out from it.
     */
    private fun samplesNow(spec: ThemeSpec, night: Boolean, given: List<Int>): List<Int> =
        if (spec.shape.keyLayout == KeyLayout.BARE && spec.shape.backgroundKind != BackgroundKind.IMAGE) {
            ThemeSamples.of(spec, night, null)
        } else {
            given
        }

    private const val MAX_ROUNDS = 4
}

/** The colors behind the keyboard that [ThemeLegibility] needs. */
internal object ThemeSamples {
    /**
     * A plain color gives one, a gradient two, a picture the [imageSamples] worked out from its
     * thumbnail. A picture that has not been read yet falls back to the color.
     */
    fun of(spec: ThemeSpec, night: Boolean, imageSamples: List<Int>?): List<Int> {
        val side = spec.side(night)
        val plain = when (spec.shape.backgroundKind) {
            BackgroundKind.SOLID -> listOf(side.background)
            BackgroundKind.GRADIENT -> listOf(side.background, side.backgroundEnd)
            BackgroundKind.IMAGE -> imageSamples?.takeIf { it.isNotEmpty() } ?: listOf(side.background)
        }
        // A pattern changes what is behind the keys: the base with the pattern color mixed in too.
        return BackgroundPatterns.withPattern(plain, spec.shape, side)
    }

    /** The 2nd and 98th percentile of the pixels' brightness. Empty for no pixels. */
    fun percentiles(pixels: IntArray): List<Int> {
        if (pixels.isEmpty()) return emptyList()
        val sorted = pixels
            .map { it or 0xFF000000.toInt() }
            .map { it to luminance(it) }
            .sortedBy { it.second }
            .map { it.first }
        val low = ((sorted.size - 1) * 0.02).roundToInt()
        val high = ((sorted.size - 1) * 0.98).roundToInt()
        return listOf(sorted[low], sorted[high])
    }
}

/** Moving and zooming the picture. Pure, so the arithmetic is tested without a screen. */
internal object ImageGesture {
    /**
     * The part of the picture the view shows after it moved [dxPx], [dyPx] on a [viewW]×[viewH]
     * view and its zoom was multiplied by [zoomBy]. The zoom stays centered on what the view
     * showed. Never leaves the picture. Null when a size cannot be used.
     */
    fun movedCrop(
        srcW: Int,
        srcH: Int,
        viewW: Int,
        viewH: Int,
        start: ImagePosition,
        dxPx: Float,
        dyPx: Float,
        zoomBy: Float = 1f,
    ): CropRect? {
        val from = coverCrop(srcW, srcH, viewW, viewH, start) ?: return null
        val size = coverCrop(srcW, srcH, viewW, viewH, ImagePosition(50, 50, zoomed(start, zoomBy))) ?: return null
        val perPixel = size.width / viewW.toFloat()
        val left = from.left + from.width / 2f - dxPx * perPixel - size.width / 2f
        val top = from.top + from.height / 2f - dyPx * perPixel - size.height / 2f
        return CropRect(
            left = left.coerceIn(0f, (srcW - size.width).coerceAtLeast(0f)),
            top = top.coerceIn(0f, (srcH - size.height).coerceAtLeast(0f)),
            width = size.width,
            height = size.height,
        )
    }

    /** [movedCrop] as the place that is stored, in whole percents. */
    fun moved(
        srcW: Int,
        srcH: Int,
        viewW: Int,
        viewH: Int,
        start: ImagePosition,
        dxPx: Float,
        dyPx: Float,
        zoomBy: Float = 1f,
    ): ImagePosition {
        val crop = movedCrop(srcW, srcH, viewW, viewH, start, dxPx, dyPx, zoomBy) ?: return start
        return ImagePosition(
            x = percentOf(crop.left, srcW - crop.width),
            y = percentOf(crop.top, srcH - crop.height),
            zoom = zoomed(start, zoomBy),
        ).clamped()
    }

    private fun zoomed(start: ImagePosition, by: Float): Float = (start.zoom * by).coerceIn(1f, 3f)

    private fun percentOf(offset: Float, extra: Float): Int {
        if (extra <= 0f) return 50
        return (offset / extra * 100f).roundToInt().coerceIn(0, 100)
    }

    /** Scale and offset that turn a picture drawn for [from] into one that shows [to]. */
    data class Live(val scaleX: Float, val offsetX: Float, val scaleY: Float, val offsetY: Float)

    fun live(from: CropRect, to: CropRect, viewW: Int, viewH: Int): Live? {
        if (from.width <= 0f || from.height <= 0f || to.width <= 0f || to.height <= 0f) return null
        if (viewW <= 0 || viewH <= 0) return null
        return Live(
            scaleX = from.width / to.width,
            offsetX = (from.left - to.left) * viewW / to.width,
            scaleY = from.height / to.height,
            offsetY = (from.top - to.top) * viewH / to.height,
        )
    }
}
