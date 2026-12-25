package com.fskeyboard.ime.settings

import android.app.Activity
import com.fskeyboard.ime.R
import com.fskeyboard.ime.language.AppLanguage
import com.fskeyboard.ime.language.InterfaceLanguage

/** The language of the settings and of the text on the keyboard. */
internal class LanguageScreen(activity: Activity, prefs: KeyboardPreferences, onBack: () -> Unit) : SettingsScreen(activity, prefs) {
    override val view = SettingsPageView(activity, R.id.page_language, s(R.string.menu_language), onBack)

    private val rows = LinkedHashMap<AppLanguage?, SettingsPick>()

    init {
        view.section(0) {
            card {
                val now = s(R.string.language_follow_now, s(InterfaceLanguage.shown(activity).title))
                rows[null] = pick(R.id.language_follow, s(R.string.language_follow), now) { choose(null) }
                for (language in AppLanguage.values()) rows[language] = pick(0, s(language.title), "") { choose(language) }
            }
            note(R.string.language_note)
        }
        mark()
    }

    /** The system settings can change it too. */
    override fun onShown() = mark()

    override fun onResumed() = mark()

    private fun mark() {
        val chosen = InterfaceLanguage.chosen(activity)
        for ((language, row) in rows) row.chosen = language == chosen
        // While a language is picked, what the phone would show is not known here.
        rows.getValue(null).showNote(chosen == null)
    }

    private fun choose(language: AppLanguage?) {
        if (language == InterfaceLanguage.chosen(activity)) return
        if (InterfaceLanguage.choose(activity, language)) activity.recreate() else mark()
    }
}
