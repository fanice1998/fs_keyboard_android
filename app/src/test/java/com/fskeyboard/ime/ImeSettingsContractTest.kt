package com.fskeyboard.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeSettingsContractTest {
    private fun keyboardLayout() = readProjectFile("src/main/res/layout/settings_page_keyboard.xml")
    private fun appearanceLayout() = readProjectFile("src/main/res/layout/settings_page_appearance.xml")
    private fun inputLayout() = readProjectFile("src/main/res/layout/settings_page_input.xml")
    private fun systemLayout() = readProjectFile("src/main/res/layout/settings_page_system.xml")
    private fun menuLayout() = readProjectFile("src/main/res/layout/settings_menu_root.xml")
    private fun containerLayout() = readProjectFile("src/main/res/layout/activity_ime_settings.xml")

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
        assertFalse(manifest.contains("CrashLogActivity"))
    }

    @Test
    fun settingsHasAMenuAndFourSubPages() {
        val container = containerLayout()
        val menu = menuLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        assertTrue(container.contains("@+id/settings_root"))
        assertTrue(container.contains("@layout/settings_menu_root"))
        assertTrue(container.contains("@layout/settings_page_keyboard"))
        assertTrue(container.contains("@layout/settings_page_appearance"))
        assertTrue(container.contains("@layout/settings_page_input"))
        assertTrue(container.contains("@layout/settings_page_system"))
        assertTrue(menu.contains("@+id/menu_appearance"))
        assertTrue(menu.contains("@+id/menu_keyboard"))
        assertTrue(menu.contains("@+id/menu_input"))
        assertTrue(menu.contains("@+id/menu_system"))
        assertTrue(strings.contains("name=\"menu_appearance\""))
        assertTrue(strings.contains("name=\"menu_keyboard\""))
        assertTrue(strings.contains("name=\"menu_input\""))
        assertTrue(strings.contains("name=\"menu_system\""))
        assertTrue(strings.contains("name=\"settings_back\""))
        assertTrue(activity.contains("SettingsPage.ROOT"))
        assertTrue(activity.contains("showPage(SettingsPage.KEYBOARD)"))
        assertTrue(activity.contains("showPage(SettingsPage.APPEARANCE)"))
        assertTrue(activity.contains("showPage(SettingsPage.INPUT)"))
        assertTrue(activity.contains("showPage(SettingsPage.SYSTEM)"))
        // Each sub-page has its own back button
        for (page in listOf(keyboardLayout(), appearanceLayout(), inputLayout(), systemLayout())) {
            assertTrue(page.contains("@+id/page_back"))
        }
    }

    @Test
    fun settingsPageClearsTheTitleAndPreviewsHeight() {
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val layout = keyboardLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        assertTrue(activity.contains("SettingsSafeArea.padding"))
        assertTrue(activity.contains("titleBottomInWindow"))
        assertTrue(activity.contains("latin_top_number_row_switch"))
        assertTrue(activity.contains("vibration_switch"))
        assertTrue(containerLayout().contains("@+id/settings_root"))
        assertTrue(layout.contains("@+id/keyboard_height_preview"))
        assertTrue(layout.contains("@+id/latin_top_number_row_switch"))
        assertTrue(layout.contains("@+id/vibration_switch"))
        assertTrue(strings.contains("name=\"vibration_switch\""))
        assertTrue(layout.contains("@+id/vibration_strength"))
        assertTrue(strings.contains("name=\"vibration_strength_label\""))
        assertTrue(activity.contains("setVibrationScale"))
        assertTrue(activity.contains("playVibrationSample"))
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        val service = readProjectFile("src/main/java/com/fskeyboard/ime/FsKeyboardService.kt")
        assertTrue(preferences.contains("keyboard_vibration_scale"))
        assertTrue(preferences.contains("getInt(KEY_VIBRATION_SCALE, VIBRATION_SCALE_DEFAULT)"))
        assertTrue(service.contains("vibrationScale"))
    }

    @Test
    fun settingsPageOffersAKeyPreviewSwitch() {
        val layout = inputLayout()
        val appearance = appearanceLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val service = readProjectFile("src/main/java/com/fskeyboard/ime/FsKeyboardService.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        assertTrue(layout.contains("@+id/key_preview_switch"))
        assertTrue(strings.contains("name=\"key_preview_switch\""))
        assertTrue(activity.contains("key_preview_switch"))
        assertTrue(activity.contains("setKeyPreviewEnabled"))
        assertTrue(service.contains("keyPreviewEnabled"))
        assertTrue(preferences.contains("key_preview_enabled"))
        assertTrue(preferences.contains("getBoolean(KEY_PREVIEW, true)"))
        // The ink switch is gone. Ink is one of the two starting styles on the keys tab.
        assertFalse(appearance.contains("ink_theme_switch"))
        assertFalse(activity.contains("ink_theme_switch"))
        assertTrue(service.contains("keyboardTheme()"))
        assertTrue(preferences.contains("keyboard_theme"))
    }

    @Test
    fun settingsPageOffersAnUnusedHabitSwitch() {
        val layout = inputLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        val controller = readProjectFile("src/main/java/com/fskeyboard/ime/candidate/CandidateController.kt")
        assertTrue(layout.contains("@+id/unused_habit_switch"))
        assertTrue(strings.contains("name=\"unused_habit_switch\""))
        assertTrue(strings.contains("二十次"))
        assertTrue(activity.contains("unused_habit_switch"))
        assertTrue(activity.contains("setForgetUnusedPredictions"))
        assertTrue(preferences.contains("forget_unused_predictions"))
        assertTrue(preferences.contains("getBoolean(KEY_FORGET_UNUSED, true)"))
        assertTrue(controller.contains("forgetUnusedPredictions()"))
    }

    @Test
    fun settingsPageOffersTheZhuyinComputerLayout() {
        val layout = keyboardLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val service = readProjectFile("src/main/java/com/fskeyboard/ime/FsKeyboardService.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        assertTrue(layout.contains("@+id/zhuyin_computer_layout_switch"))
        assertTrue(strings.contains("name=\"zhuyin_computer_layout_switch\""))
        assertTrue(activity.contains("setZhuyinComputerLayout"))
        assertTrue(service.contains("zhuyinComputerLayout"))
        assertTrue(preferences.contains("zhuyin_computer_layout"))
        assertTrue(preferences.contains("getBoolean(KEY_ZHUYIN_COMPUTER_LAYOUT, false)"))
    }

    @Test
    fun settingsPageOffersComputerKeysOnTheEnglishKeyboard() {
        val layout = keyboardLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val service = readProjectFile("src/main/java/com/fskeyboard/ime/FsKeyboardService.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        assertTrue(layout.contains("@+id/latin_computer_keys_switch"))
        assertTrue(strings.contains("name=\"latin_computer_keys_switch\""))
        assertTrue(activity.contains("setComputerKeys"))
        assertTrue(service.contains("computerKeys"))
        assertTrue(preferences.contains("latin_computer_keys"))
        assertTrue(preferences.contains("getBoolean(KEY_COMPUTER_KEYS, false)"))
        assertTrue(layout.contains("@+id/computer_key_editor"))
        assertTrue(activity.contains("setComputerKeyMap"))
        assertTrue(service.contains("computerMap"))
        assertTrue(preferences.contains("latin_computer_key_map"))
        assertTrue(preferences.contains("prefs.contains(KEY_COMPUTER_KEY_MAP)"))
    }

    @Test
    fun settingsPageIsTheThemeEditor() {
        val layout = appearanceLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        val editor = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeEditorPage.kt")
        val position = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeImagePositionScreen.kt")
        val preview = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemePreview.kt")
        val picker = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ThemeColorPicker.kt")
        val preferences = readProjectFile("src/main/java/com/fskeyboard/ime/settings/KeyboardPreferences.kt")
        val backup = readProjectFile("src/main/res/xml/backup_rules.xml")
        val extraction = readProjectFile("src/main/res/xml/data_extraction_rules.xml")
        for (id in listOf("page_back", "theme_editor_title", "theme_undo", "theme_reset", "theme_editor_host")) {
            assertTrue(layout.contains("@+id/$id"))
        }
        // The long list of old buttons is gone.
        for (old in listOf(
            "appearance_background_color",
            "appearance_alpha",
            "appearance_image_pick",
            "appearance_key_fill",
            "appearance_candidate_bar",
            "appearance_contrast_note",
            "appearance_reset",
        )) {
            assertFalse(layout.contains("@+id/$old"))
            assertFalse(activity.contains("R.id.$old"))
        }
        for (name in listOf(
            "theme_editor_title",
            "theme_undo",
            "theme_reset",
            "theme_legibility_ok",
            "theme_legibility_bad",
            "theme_legibility_fix",
            "theme_position_done",
            "theme_position_center",
        )) {
            assertTrue(strings.contains("name=\"$name\""))
        }
        assertTrue(strings.contains("編輯主題"))
        assertTrue(strings.contains("按鍵和候選字都看得清楚。"))
        assertTrue(strings.contains("%1\$s和底色太接近，不容易看清楚。"))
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
        val preview2 = activity.substringAfter("fun refreshKeyboardPreview").substringBefore("// ---")
        assertFalse(preview2.contains("keyboardTheme()"))
    }

    @Test
    fun settingsSystemPageOffersLexiconUpdateAndLatency() {
        val layout = systemLayout()
        val strings = readProjectFile("src/main/res/values/strings.xml")
        val activity = readProjectFile("src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt")
        assertTrue(layout.contains("@+id/lexicon_status"))
        assertTrue(layout.contains("@+id/lexicon_download"))
        assertTrue(layout.contains("@+id/update_check"))
        assertTrue(layout.contains("@+id/update_install"))
        assertTrue(layout.contains("@+id/key_latency_value"))
        assertTrue(layout.contains("@+id/key_latency_reset"))
        assertTrue(strings.contains("name=\"lexicon_section\""))
        assertTrue(strings.contains("name=\"update_section\""))
        assertTrue(strings.contains("name=\"key_latency_label\""))
        assertTrue(activity.contains("LexiconDownload.missing"))
        assertTrue(activity.contains("AppUpdater"))
        assertTrue(activity.contains("KeyLatency.stats.clear()"))
    }
}
