package com.fskeyboard.ime.settings

import android.app.Activity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.fskeyboard.ime.R
import com.fskeyboard.ime.lexicon.LexiconDownload
import com.fskeyboard.ime.ui.BackgroundKind
import com.fskeyboard.ime.ui.KeySound
import com.fskeyboard.ime.ui.appearanceDir
import com.fskeyboard.ime.ui.dp
import com.fskeyboard.ime.ui.isNightMode
import com.fskeyboard.ime.ui.loadThemeSpec
import com.fskeyboard.ime.update.AppUpdater
import com.fskeyboard.ime.keyboard.KeyboardHeight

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
}

/** The categories, in the order they are listed. */
internal enum class SettingsCategory(val page: SettingsPage, val id: Int, val icon: Int, val title: Int, val card: Int) {
    LOOK(SettingsPage.APPEARANCE, R.id.menu_appearance, R.drawable.settings_ic_theme, R.string.menu_appearance, 0),
    KEYBOARD(SettingsPage.KEYBOARD, R.id.menu_keyboard, R.drawable.settings_ic_keyboard, R.string.menu_keyboard, 0),
    FEEL(SettingsPage.FEEL, R.id.menu_feel, R.drawable.settings_ic_feel, R.string.menu_feel, 0),
    TYPING(SettingsPage.INPUT, R.id.menu_input, R.drawable.settings_ic_typing, R.string.menu_input, 1),
    PEN(SettingsPage.PEN, R.id.menu_pen, R.drawable.settings_ic_pen, R.string.menu_pen, 1),
    SYSTEM(SettingsPage.SYSTEM, R.id.menu_system, R.drawable.settings_ic_book, R.string.menu_system, 2),
    LOG(SettingsPage.LOG, R.id.menu_log, R.drawable.settings_ic_log, R.string.menu_log, 2),
}

/** What each category says about itself on the menu, so most answers are there without opening a page. */
internal class SettingsSummaries(private val activity: Activity, private val prefs: KeyboardPreferences) {
    private fun s(id: Int, vararg args: Any): String = activity.getString(id, *args)

    private fun join(parts: List<String>): String = parts.joinToString("，")

    fun of(category: SettingsCategory): String = when (category) {
        SettingsCategory.LOOK -> s(
            when (loadThemeSpec(activity).shape.backgroundKind) {
                BackgroundKind.IMAGE -> R.string.summary_look_image
                BackgroundKind.SOLID -> R.string.summary_look_solid
                BackgroundKind.GRADIENT -> R.string.summary_look_gradient
            },
        )
        SettingsCategory.KEYBOARD -> join(
            listOf(
                s(R.string.summary_height, KeyboardHeight.percentOfDefault(prefs.rowHeightDp())),
                s(if (prefs.zhuyinComputerLayout()) R.string.summary_layout_computer else R.string.summary_layout_standard),
            ),
        )
        SettingsCategory.FEEL -> join(
            listOfNotNull(
                if (prefs.vibrationEnabled()) s(R.string.summary_vibration, prefs.vibrationScale()) else s(R.string.summary_vibration_off),
                if (loadThemeSpec(activity).shape.keySound != KeySound.NONE) s(R.string.summary_sound) else null,
            ),
        )
        SettingsCategory.TYPING -> join(
            listOfNotNull(
                if (prefs.zhuyinCorrectionEnabled()) s(R.string.summary_correction) else null,
            ),
        ).ifEmpty { s(R.string.summary_all_off) }
        SettingsCategory.PEN -> s(
            when {
                prefs.handwritingEnabled() && prefs.penWritingEnabled() -> R.string.summary_pen_both
                prefs.handwritingEnabled() -> R.string.summary_pen_board
                prefs.penWritingEnabled() -> R.string.summary_pen_only
                else -> R.string.summary_all_off
            },
        )
        SettingsCategory.SYSTEM -> system(lexiconMissing())
        SettingsCategory.LOG -> {
            val on = listOf(
                prefs.touchLogEnabled(), prefs.selectionLogEnabled(), prefs.deleteLogEnabled(), prefs.gestureLogEnabled(),
            ).count { it }
            if (on == 0) s(R.string.summary_not_logging) else s(R.string.summary_logging, on)
        }
    }

    /** The version is always there, as this is where people look for it. */
    fun system(lexiconMissing: Boolean): String = join(
        listOfNotNull(
            s(R.string.summary_version, AppUpdater(activity).installedVersion()),
            if (lexiconMissing) s(R.string.summary_lexicon_missing) else null,
        ),
    )

    private fun lexiconMissing(): Boolean = try {
        LexiconDownload.missing(activity)
    } catch (_: Throwable) {
        false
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
        for ((index, group) in SettingsCategory.values().groupBy { it.card }.values.withIndex()) {
            val card = SettingsCard(activity)
            for (category in group) {
                rows[category] = card.link(if (named) category.id else View.NO_ID, category.icon, category.title) { open(category.page) }
            }
            view.addView(card, SettingsKit.fullWidth().apply { topMargin = if (index == 0) 0 else activity.dp(SettingsKit.CARD_GAP_DP) })
        }
    }

    fun refresh(chosen: SettingsPage?) {
        for ((category, row) in rows) {
            row.summary = summaries.of(category)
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
        virtualWidthPx = activity.resources.displayMetrics.widthPixels
        if (!landscape) maxHeightPx = (activity.resources.displayMetrics.heightPixels * PREVIEW_SHARE).toInt()
        // The reading bubble is a window of its own. It has no place on a menu.
        setActive(false)
    }

    override val view = SettingsPageView(activity, R.id.settings_menu, if (landscape) s(R.string.ime_settings_title) else null, null)

    init {
        val hero = FrameLayout(activity).apply {
            id = R.id.menu_preview
            setBackgroundResource(R.drawable.settings_card)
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
