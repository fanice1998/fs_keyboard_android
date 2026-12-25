package com.fskeyboard.ime.language

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.fskeyboard.ime.R
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.util.Locale

/**
 * The languages the interface can be in. Each has its text in a res/values folder. How to add one is
 * in docs/translation.md.
 */
internal enum class AppLanguage(val tag: String, val title: Int) {
    CHINESE("zh-TW", R.string.language_zh_tw),
    ENGLISH("en", R.string.language_en),
    ;

    companion object {
        fun of(tag: String?): AppLanguage? {
            val language = Locale.forLanguageTag(tag ?: return null).language
            return values().firstOrNull { it.tag == tag } ?: values().firstOrNull { Locale.forLanguageTag(it.tag).language == language }
        }
    }
}

/**
 * The language someone picked for the settings and the keyboard, apart from what can be typed. No
 * pick follows the phone. From Android 13 on the system keeps the pick, so the language page in the
 * system settings and the one here are the same setting. Before that it is a preference.
 */
internal object InterfaceLanguage {
    /** The pick, or null when the phone's language is followed. */
    fun chosen(context: Context): AppLanguage? {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = runCatching { manager(context)?.applicationLocales }.getOrNull()
            return if (locales == null || locales.isEmpty) null else AppLanguage.of(locales[0].toLanguageTag())
        }
        return AppLanguage.of(KeyboardPreferences(context).interfaceLanguage())
    }

    /**
     * True when the screen has to be built again by the caller. From Android 13 on the system does
     * that by itself.
     */
    fun choose(context: Context, language: AppLanguage?): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            manager(context)?.applicationLocales =
                if (language == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(language.tag)
            return false
        }
        KeyboardPreferences(context).setInterfaceLanguage(language?.tag)
        return true
    }

    /** The language that [context] shows now, whether it was picked or came from the phone. */
    fun shown(context: Context): AppLanguage =
        AppLanguage.of(context.getString(R.string.language_tag)) ?: AppLanguage.ENGLISH

    /** What an activity adds to its configuration, or null when there is nothing to change. */
    fun override(context: Context): Configuration? {
        if (Build.VERSION.SDK_INT >= 33) return null
        return chosen(context)?.let(::only)
    }

    /** [base] with its text in [language]. All else, such as the size and night mode, stays that of [base]. */
    fun context(base: Context, language: AppLanguage): Context = base.createConfigurationContext(only(language))

    private fun only(language: AppLanguage) = Configuration().apply {
        // 0 leaves the font size of the phone alone.
        fontScale = 0f
        setLocales(LocaleList.forLanguageTags(language.tag))
    }

    private fun manager(context: Context): LocaleManager? =
        if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java) else null
}
