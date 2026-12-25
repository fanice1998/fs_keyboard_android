package com.fskeyboard.ime.ui

import android.content.Context
import com.fskeyboard.ime.R
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.shop.Paid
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

    /** The photos [spec] takes along when it is saved: none unless it shows one of the user's own. */
    fun photosFor(context: Context, spec: ThemeSpec): List<File> =
        if (ThemeCode.usesOwnPhoto(spec)) currentPhotos(context) else emptyList()

    /** What the toolbar's "change theme" did. */
    sealed class Switch {
        data class To(val name: String) : Switch()
        object Nothing : Switch()

        /** The theme in use is not saved anywhere, and there is no place left to save it. */
        object Full : Switch()
        object Failed : Switch()
    }

    private class Choice(val name: String, val spec: ThemeSpec, val saved: SavedTheme?)

    /**
     * The toolbar's "change theme": the next saved theme. With fewer than two saved ones the
     * built-in ones join in. There is no undo on the keyboard, so a theme that is not saved
     * anywhere is saved first, and a photo that would be replaced is kept.
     */
    fun switchToNext(context: Context, now: Long = System.currentTimeMillis()): Switch {
        val prefs = KeyboardPreferences(context)
        val store = store(context)
        val dir = appearanceDir(context)
        val prefix = context.getString(R.string.theme_shelf_default_name)
        val current = prefs.themeSpec()
        val builtin = BuiltinTheme.values().map { Choice(context.getString(builtinThemeName(it)), it.spec(), null) }

        var saved = store.list()
        var here = store.find(current, dir, saved)
        if (here == null && builtin.none { it.spec == current }) {
            when (val kept = store.save(current, null, photosFor(context, current), now, prefix)) {
                is SaveResult.Saved -> here = kept.theme
                SaveResult.Full -> return Switch.Full
                SaveResult.Failed -> return Switch.Failed
            }
            saved = store.list()
        }
        // A theme that has to be bought first would only show its colors.
        val mine = saved.filter { !Paid.isLocked(it.spec.scene) }.map { Choice(it.name, it.spec, it) }
        val choices = if (mine.size >= 2) mine else mine + builtin
        val at = here?.let { h -> choices.indexOfFirst { it.saved?.id == h.id } } ?: choices.indexOfFirst { it.spec == current }
        val next = ThemeShelfRules.nextOf(at, choices.size) { i -> choices[i].spec == current && choices[i].saved?.hasPhoto != true }
            ?: return Switch.Nothing
        val choice = choices[next]
        val theme = choice.saved
        if (theme != null && theme.hasPhoto) {
            when (store.keepPhotos(current, dir, now, prefix)) {
                SaveResult.Full -> return Switch.Full
                SaveResult.Failed -> return Switch.Failed
                else -> Unit
            }
            if (!store.restorePhotos(theme.id, dir)) return Switch.Failed
        }
        prefs.setThemeSpec(choice.spec, flush = true)
        return Switch.To(choice.name)
    }
}

internal fun colorSetName(set: ColorSet): Int = when (set) {
    ColorSet.GLACIER -> R.string.color_set_glacier
    ColorSet.AURORA -> R.string.color_set_aurora
    ColorSet.SAKURA -> R.string.color_set_sakura
    ColorSet.SUNSET -> R.string.color_set_sunset
    ColorSet.LAVENDER -> R.string.color_set_lavender
    ColorSet.SEA_SALT -> R.string.color_set_sea_salt
    ColorSet.POMELO -> R.string.color_set_pomelo
    ColorSet.FOREST -> R.string.color_set_forest
    ColorSet.MILK_TEA -> R.string.color_set_milk_tea
    ColorSet.BERRY -> R.string.color_set_berry
    ColorSet.GRAPHITE -> R.string.color_set_graphite
    ColorSet.MONO -> R.string.color_set_mono
}

internal fun builtinThemeName(theme: BuiltinTheme): Int = when (theme) {
    BuiltinTheme.PAPER -> R.string.theme_builtin_paper
    BuiltinTheme.INK -> R.string.theme_builtin_ink
    BuiltinTheme.WORKBOOK -> R.string.theme_builtin_workbook
    BuiltinTheme.THICK_CAP -> R.string.theme_builtin_thick_cap
    BuiltinTheme.TEXT_ONLY -> R.string.theme_builtin_text_only
    BuiltinTheme.MATCHA -> R.string.theme_builtin_matcha
}
