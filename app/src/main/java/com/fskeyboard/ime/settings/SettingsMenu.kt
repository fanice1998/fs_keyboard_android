package com.fskeyboard.ime.settings

import android.app.Activity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.R
import com.fskeyboard.ime.language.InterfaceLanguage
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.BuiltinTheme
import com.fskeyboard.ime.scene.Scenes
import com.fskeyboard.ime.ui.ColorSet
import com.fskeyboard.ime.ui.ColorSets
import com.fskeyboard.ime.ui.KeySound
import com.fskeyboard.ime.ui.ThemeSpec
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.builtinThemeName
import com.fskeyboard.ime.ui.colorSetName
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec
import com.fskeyboard.ime.update.AppUpdater
import com.fskeyboard.ime.keyboard.KeyboardHeight
import com.fskeyboard.ime.voice.VoiceEngine
import com.fskeyboard.ime.voice.VoiceNet

/** One page of the settings. The activity shows one at a time. */
internal abstract class SettingsScreen(protected val activity: Activity, protected val prefs: KeyboardPreferences) {
    abstract val view: SettingsPageView

    /** The page came into view. What it shows is read again, as another page may have changed it. */
    open fun onShown() = Unit

    open fun onHidden() = Unit

    /** The app is in front again while this page shows. */
    open fun onResumed() = Unit

    open fun release() = Unit

    protected fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)

    /** The page of [category], with its name and its question on top. */
    protected fun pageOf(category: SettingsCategory, id: Int, onBack: () -> Unit): SettingsPageView =
        SettingsPageView(activity, id, s(category.title), onBack).apply { asks = s(category.asks) }
}

/**
 * The groups on the menu. What a setting changes decides where it goes: the look and touch of the
 * keyboard, the typing, or the app itself.
 */
internal enum class SettingsGroup(val title: Int) {
    KEYBOARD(R.string.menu_group_keyboard),
    TYPING(R.string.menu_group_typing),
    APP(R.string.menu_group_app),
}

/**
 * The categories, in the order they are listed. Each answers one question, [asks], which its page
 * shows under the title. A new setting goes to the category whose question it answers. When two
 * fit, it goes where the user would notice the change. [holds] names what is on the page.
 */
internal enum class SettingsCategory(
    val group: SettingsGroup,
    val page: SettingsPage,
    val id: Int,
    val icon: Int,
    val title: Int,
    val asks: Int,
    val holds: Int,
) {
    LOOK(
        SettingsGroup.KEYBOARD, SettingsPage.APPEARANCE, R.id.menu_appearance, R.drawable.settings_ic_theme,
        R.string.menu_appearance, R.string.menu_appearance_asks, R.string.menu_appearance_holds,
    ),
    FEEL(
        SettingsGroup.KEYBOARD, SettingsPage.FEEL, R.id.menu_feel, R.drawable.settings_ic_feel,
        R.string.menu_feel, R.string.menu_feel_asks, R.string.menu_feel_holds,
    ),
    LAYOUT(
        SettingsGroup.TYPING, SettingsPage.KEYBOARD, R.id.menu_keyboard, R.drawable.settings_ic_keyboard,
        R.string.menu_keyboard, R.string.menu_keyboard_asks, R.string.menu_keyboard_holds,
    ),
    PICK(
        SettingsGroup.TYPING, SettingsPage.PICK, R.id.menu_pick, R.drawable.settings_ic_typing,
        R.string.menu_pick, R.string.menu_pick_asks, R.string.menu_pick_holds,
    ),
    QUICK(
        SettingsGroup.TYPING, SettingsPage.QUICK, R.id.menu_quick, R.drawable.settings_ic_quick,
        R.string.menu_quick, R.string.menu_quick_asks, R.string.menu_quick_holds,
    ),
    PEN(
        SettingsGroup.TYPING, SettingsPage.PEN, R.id.menu_pen, R.drawable.settings_ic_pen,
        R.string.menu_pen, R.string.menu_pen_asks, R.string.menu_pen_holds,
    ),
    VOICE(
        SettingsGroup.TYPING, SettingsPage.VOICE, R.id.menu_voice, R.drawable.settings_ic_voice,
        R.string.menu_voice, R.string.menu_voice_asks, R.string.menu_voice_holds,
    ),
    RECORDS(
        SettingsGroup.APP, SettingsPage.RECORDS, R.id.menu_records, R.drawable.settings_ic_shield,
        R.string.menu_records, R.string.menu_records_asks, R.string.menu_records_holds,
    ),
    LANGUAGE(
        SettingsGroup.APP, SettingsPage.LANGUAGE, R.id.menu_language, R.drawable.settings_ic_language,
        R.string.menu_language, R.string.menu_language_asks, R.string.menu_language_holds,
    ),
    ABOUT(
        SettingsGroup.APP, SettingsPage.ABOUT, R.id.menu_about, R.drawable.settings_ic_about,
        R.string.menu_about, R.string.menu_about_asks, R.string.menu_about_holds,
    ),
}

/** How each category stands now, in a word or two at the end of its row. Empty when a word would not say it. */
internal class SettingsSummaries(private val activity: Activity, private val prefs: KeyboardPreferences) {
    private fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)

    fun of(category: SettingsCategory): String = when (category) {
        SettingsCategory.LOOK -> look(loadThemeSpec(activity))
        SettingsCategory.FEEL -> when {
            prefs.vibrationEnabled() -> s(R.string.summary_vibration, prefs.vibrationScale())
            loadThemeSpec(activity).shape.keySound != KeySound.NONE -> s(R.string.summary_sound)
            else -> s(R.string.summary_vibration_off)
        }
        SettingsCategory.LAYOUT -> s(R.string.summary_height, KeyboardHeight.percentOfDefault(prefs.rowHeightDp()))
        SettingsCategory.PICK -> s(if (prefs.zhuyinCorrectionEnabled()) R.string.summary_correction else R.string.summary_correction_off)
        SettingsCategory.QUICK -> ""
        SettingsCategory.PEN -> s(
            when {
                prefs.handwritingEnabled() && prefs.penWritingEnabled() -> R.string.summary_pen_both
                prefs.handwritingEnabled() -> R.string.summary_pen_board
                prefs.penWritingEnabled() -> R.string.summary_pen_only
                else -> R.string.summary_all_off
            },
        )
        SettingsCategory.VOICE -> s(
            if (VoiceNet.available && prefs.voiceEngine() == VoiceEngine.OWN) R.string.voice_engine_own else R.string.voice_engine_phone,
        )
        SettingsCategory.RECORDS -> {
            val on = listOf(
                prefs.touchLogEnabled(), prefs.selectionLogEnabled(), prefs.deleteLogEnabled(), prefs.gestureLogEnabled(),
            ).count { it }
            if (on == 0) s(R.string.summary_not_logging) else activity.resources.getQuantityString(R.plurals.summary_logging, on, on)
        }
        SettingsCategory.LANGUAGE ->
            if (InterfaceLanguage.chosen(activity) == null) s(R.string.language_follow) else s(InterfaceLanguage.shown(activity).title)
        SettingsCategory.ABOUT -> AppUpdater(activity).installedVersion()
    }

    /** The name of the colors or the theme, as it was picked. After a change of its own, the kind of background. */
    private fun look(spec: ThemeSpec): String {
        Scenes.of(spec.scene)?.let { return s(it.title) }
        ColorSet.values().firstOrNull { ColorSets.isOn(spec, it) }?.let { return s(colorSetName(it)) }
        BuiltinTheme.values().firstOrNull { it.spec() == spec }?.let { return s(builtinThemeName(it)) }
        return s(
            when (spec.shape.backgroundKind) {
                BackgroundKind.IMAGE -> R.string.summary_look_image
                BackgroundKind.SOLID -> R.string.summary_look_solid
                BackgroundKind.GRADIENT -> R.string.summary_look_gradient
            },
        )
    }
}

/** The list of categories. It is the main menu, and in landscape also the left column of a page. */
internal class SettingsMenu(
    activity: Activity,
    private val summaries: SettingsSummaries,
    /** Only the main menu's rows have ids, so each id is there once. */
    private val named: Boolean,
    open: (SettingsPage) -> Unit,
) {
    private val rows = LinkedHashMap<SettingsCategory, SettingsLink>()
    val view: LinearLayout = SettingsKit.column(activity)

    init {
        for (group in SettingsGroup.values()) {
            val section = SettingsSection(activity, group.title)
            section.card {
                for (category in SettingsCategory.values().filter { it.group == group }) {
                    rows[category] = link(if (named) category.id else View.NO_ID, category.icon, category.title) { open(category.page) }.apply {
                        summary = activity.getString(category.holds)
                    }
                }
            }
            view.addView(section, SettingsKit.fullWidth().apply { topMargin = if (group.ordinal == 0) 0 else activity.dp(SettingsKit.SECTION_GAP_DP) })
        }
    }

    fun refresh(chosen: SettingsPage?) {
        for ((category, row) in rows) {
            row.value = summaries.of(category)
            row.isSelected = category.page == chosen
            // The list can be longer than the screen. The chosen row is brought into view.
            if (row.isSelected) row.post { row.requestRectangleOnScreen(android.graphics.Rect(0, 0, row.width, row.height), true) }
        }
    }
}

/** The main menu: the keyboard as it looks now, and the categories. */
internal class MenuScreen(
    activity: Activity,
    prefs: KeyboardPreferences,
    summaries: SettingsSummaries,
    open: (SettingsPage) -> Unit,
) : SettingsScreen(activity, prefs) {
    private val landscape = SettingsKit.isLandscape(activity)
    private val menu = SettingsMenu(activity, summaries, named = true, open = open)
    private val preview = ThemePreview(activity).apply {
        withPet = true
        virtualWidthPx = activity.resources.displayMetrics.widthPixels
        if (!landscape) maxHeightPx = (activity.resources.displayMetrics.heightPixels * PREVIEW_SHARE).toInt()
        // The reading bubble is a window of its own. It has no place on a menu.
        setActive(false)
    }

    override val view = SettingsPageView(activity, R.id.settings_menu, if (landscape) s(R.string.ime_settings_title) else null, null)

    init {
        val hero = FrameLayout(activity).apply {
            id = R.id.menu_preview
            SettingsGlass.pane(this)
            clipToOutline = true
            addView(preview, FrameLayout.LayoutParams(MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            isClickable = true
            isFocusable = true
            contentDescription = s(R.string.menu_appearance)
            setOnClickListener { open(SettingsPage.APPEARANCE) }
        }
        if (landscape) {
            view.aside(menu.view, scrolls = true)
            view.list.addView(hero, SettingsKit.fullWidth())
            view.list.addView(
                SettingsKit.note(activity, s(R.string.menu_aside)).apply {
                    setPadding(activity.dp(SettingsKit.ROW_PAD_DP), activity.dp(10), activity.dp(SettingsKit.ROW_PAD_DP), 0)
                },
                SettingsKit.fullWidth(),
            )
        } else {
            view.list.addView(
                SettingsKit.title(activity, s(R.string.ime_settings_title), 30f),
                SettingsKit.fullWidth().apply {
                    val side = activity.dp(8)
                    setMargins(side, activity.dp(18), side, activity.dp(14))
                },
            )
            view.list.addView(hero, SettingsKit.fullWidth().apply { bottomMargin = activity.dp(14) })
            view.list.addView(menu.view, SettingsKit.fullWidth())
        }
    }

    override fun onShown() {
        menu.refresh(null)
        preview.rowDp = prefs.rowHeightDp()
        preview.landscapeRowDp = prefs.landscapeRowHeightDp()
        preview.applyRows(prefs)
        preview.bind(loadThemeSpec(activity), activity.isNightMode(), landscape, PreviewPanel.ZHUYIN, false, appearanceDir(activity))
    }

    override fun release() = preview.release()

    private companion object {
        /** Leaves room for the first categories, on short phones too. */
        const val PREVIEW_SHARE = 0.36f
    }
}
