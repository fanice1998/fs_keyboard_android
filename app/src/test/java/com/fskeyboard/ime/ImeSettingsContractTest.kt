package com.fskeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeSettingsContractTest {
    private fun screens() = listOf("SettingsMenu", "LayoutScreens", "TypingScreens", "SystemScreens", "ThemeScreen", "ThemeEditorPage")
        .joinToString("\n") { readProjectFile("src/main/java/com/fskeyboard/ime/settings/$it.kt") }

    @Test
    fun systemKeyboardListOpensTheSettingsActivity() {
        val method = readProjectFile("src/main/res/xml/method.xml")
        val manifest = readProjectFile("src/main/AndroidManifest.xml")
        val inputMethod = method.substringBefore("<subtype")
        assertTrue(inputMethod.contains(
            "android:settingsActivity=\"com.fskeyboard.ime.settings.ImeSettingsActivity\"",
        ))
        assertFalse(manifest.contains("android:settingsActivity"))
        val activity = manifest.substringAfter("android:name=\".settings.ImeSettingsActivity\"")
            .substringBefore("</activity>")
        assertTrue(activity.contains("android:exported=\"true\""))
        assertTrue(activity.contains("android.intent.action.MAIN"))
    }

    @Test
    fun releaseSettingsActivityIsTheHomeScreenLauncher() {
        val manifest = readProjectFile("src/main/AndroidManifest.xml")
        val activity = manifest.substringAfter("android:name=\".settings.ImeSettingsActivity\"")
            .substringBefore("</activity>")
        assertTrue(activity.contains("android.intent.action.MAIN"))
        assertTrue(activity.contains("android.intent.category.LAUNCHER"))
        assertTrue(activity.contains("android:label=\"@string/app_name\""))
    }

    /** The keyboard reads the same settings the pages write. That each switch works is in ImeSettingsControlsTest. */
    @Test
    fun theKeyboardReadsWhatTheSettingsWrite() {
        val screens = screens()
        val editor = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeEditorPage.kt")
        val service = readProjectFile("src/main/java/com/fskeyboard/ime/FsKeyboardService.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        val controller = readProjectFile("src/main/java/com/fskeyboard/ime/candidate/CandidateController.kt")
        for (name in listOf("vibrationScale", "keyPreviewEnabled", "keyboardTheme()", "zhuyinComputerLayout", "computerKeys", "computerMap")) {
            assertTrue(name, service.contains(name))
        }
        assertTrue(controller.contains("forgetUnusedPredictions()"))
        for (name in listOf("setZhuyinComputerLayout", "setComputerKeys", "setComputerKeyMap", "setForgetUnusedPredictions")) {
            assertTrue(name, screens.contains(name))
        }
        // Vibration and the key preview are on the feel page, which is the theme editor's feel tab.
        for (name in listOf("setVibrationEnabled", "setVibrationScale", "setKeyPreviewEnabled", "playVibrationSample")) {
            assertTrue(name, editor.contains(name))
        }
        for (default in listOf(
            "getInt(KEY_VIBRATION_SCALE, VIBRATION_SCALE_DEFAULT)",
            "getBoolean(KEY_PREVIEW, true)",
            "getBoolean(KEY_FORGET_UNUSED, true)",
            "getBoolean(KEY_ZHUYIN_COMPUTER_LAYOUT, false)",
            "getBoolean(KEY_COMPUTER_KEYS, false)",
            "prefs.contains(KEY_COMPUTER_KEY_MAP)",
        )) {
            assertTrue(default, preferences.contains(default))
        }
    }

    @Test
    fun settingsPageIsTheThemeEditor() {
        val screen = screens()
        val strings = readProjectFile("src/main/res/values-zh-rTW/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val editor = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeEditorPage.kt")
        val position = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeImagePositionScreen.kt")
        val preview = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemePreview.kt")
        val picker = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeColorPicker.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        val backup = readProjectFile("src/main/res/xml/backup_rules.xml")
        val extraction = readProjectFile("src/main/res/xml/data_extraction_rules.xml")
        for (id in listOf("theme_undo", "theme_reset", "theme_editor_host")) {
            assertTrue(screen.contains("R.id.$id"))
        }
        for (name in listOf(
            "theme_undo",
            "theme_reset",
            "theme_legibility_ok",
            "theme_legibility_bad_keys",
            "theme_legibility_bad_candidates",
            "theme_legibility_bad_both",
            "theme_legibility_fix",
            "theme_position_done",
            "theme_position_center",
        )) {
            assertTrue(strings.contains("name=\"$name\""))
        }
        assertTrue(strings.contains("按鍵和候選字都看得清楚。"))
        assertTrue(strings.contains("按鍵和底色太接近，不容易看清楚。"))
        assertTrue(strings.contains("幫我修"))
        assertTrue(strings.contains("正在讀取圖片"))
        // The editor reads and writes only the stored theme.
        assertFalse(editor.contains("AppearanceOverrides"))
        assertFalse(position.contains("AppearanceOverrides"))
        assertTrue(editor.contains("setThemeSpec"))
        assertTrue(editor.contains("resetThemeSpec("))
        assertTrue(editor.contains("ThemePresets.apply"))
        assertTrue(editor.contains("ThemeLegibilityCheck"))
        assertTrue(editor.contains("preview.release()"))
        // The preview draws with the same backdrop and frame as the keyboard.
        assertTrue(preview.contains("ThemeBackdropDrawable"))
        assertTrue(preview.contains("ThemeFrameLayout"))
        assertTrue(preview.contains("backdropOutside = true"))
        assertTrue(preview.contains("backdrop.release()"))
        assertTrue(picker.contains("colorToHSV"))
        assertTrue(picker.contains("appearance_hex_hint"))
        assertTrue(picker.contains("contentDescription"))
        assertTrue(activity.contains("REQUEST_BACKGROUND = 41"))
        assertTrue(activity.contains("onPhotoPicked"))
        assertFalse(activity.contains("takePersistableUriPermission"))
        assertFalse(backup.contains("appearance/"))
        assertFalse(extraction.contains("appearance/"))
        assertTrue(preferences.contains("keyboard_background_color"))
        assertTrue(preferences.contains("setOwnPhoto"))
    }
}
