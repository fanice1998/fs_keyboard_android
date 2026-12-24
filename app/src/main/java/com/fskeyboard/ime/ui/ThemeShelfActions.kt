package com.fskeyboard.ime.ui

import android.content.Context
import com.fskeyboard.ime.settings.KeyboardPreferences
import java.io.File

/** Where the saved themes live. Not in the cloud backup: the backup rules only name other paths. */
internal fun themeShelfDir(context: Context): File = File(context.filesDir, "themes")

/** The glue between the saved themes, the stored theme and the photo folder. */
internal object ThemeShelfActions {
    fun store(context: Context): ThemeShelfStore = ThemeShelfStore(themeShelfDir(context))

    /** The photo files the current theme draws, which a saved theme takes along. */
    fun currentPhotos(context: Context): List<File> {
        val dir = appearanceDir(context)
        return ThemeShelfStore.PHOTO_NAMES.map { File(dir, it) }.filter { it.isFile }
    }

    /**
     * Makes [theme] the stored theme. Its photos go back to the photo folder first; if that fails
     * nothing is changed and the result is false.
     */
    fun apply(context: Context, theme: SavedTheme): Boolean {
        if (theme.hasPhoto && !store(context).restorePhotos(theme.id, appearanceDir(context))) return false
        KeyboardPreferences(context).setThemeSpec(theme.spec, flush = true)
        return true
    }

    /**
     * The toolbar's "change theme": the saved theme after the current one, or the built-in ones
     * when none is saved. True when the stored theme changed.
     */
    fun switchToNext(context: Context): Boolean {
        val prefs = KeyboardPreferences(context)
        val current = prefs.themeSpec()
        val saved = store(context).list()
        if (saved.isNotEmpty()) {
            val index = ThemeShelfRules.nextIndex(current, saved.map { it.spec }) ?: return false
            return apply(context, saved[index])
        }
        val builtin = BuiltinThemes.all()
        val at = ThemeShelfRules.nextIndex(current, builtin) ?: return false
        prefs.setThemeSpec(builtin[at], flush = true)
        return true
    }
}
