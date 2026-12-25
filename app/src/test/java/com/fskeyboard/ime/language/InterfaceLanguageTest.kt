package com.fskeyboard.ime.language

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.view.View
import android.widget.TextView
import com.fskeyboard.ime.R
import com.fskeyboard.ime.settings.ImeSettingsActivity
import com.fskeyboard.ime.settings.KeyboardPreferences
import com.fskeyboard.ime.settings.SettingsLink
import com.fskeyboard.ime.settings.SettingsPageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "zh-rTW")
class InterfaceLanguageTest {
    private val app: Context = RuntimeEnvironment.getApplication()

    private fun inLanguages(vararg tags: String): Context = app.createConfigurationContext(
        Configuration().apply { setLocales(LocaleList.forLanguageTags(tags.joinToString(","))) },
    )

    private fun title(context: Context) = context.getString(R.string.menu_language)

    @Test
    fun everyKindOfChineseReadsChineseAndTheRestEnglish() {
        for (tag in listOf("zh-TW", "zh-Hant-HK", "zh-HK", "zh-MO", "zh-CN", "zh-Hans-SG", "zh")) {
            assertEquals(tag, "介面語言", title(inLanguages(tag)))
        }
        for (tag in listOf("en-US", "en-GB", "ja-JP", "de-DE", "ar-EG")) assertEquals(tag, "App language", title(inLanguages(tag)))
    }

    /** The debug build has English names of its own, which must not reach a phone in Chinese. */
    @Test
    fun theHomeScreenAndTheKeyboardListShowTheChineseNameOnAPhoneInChinese() {
        for (name in listOf(R.string.app_name, R.string.ime_name)) {
            for (tag in listOf("zh-TW", "zh-HK", "zh-CN")) assertEquals(tag, "飛雪鍵盤", inLanguages(tag).getString(name))
            assertTrue(inLanguages("en-US").getString(name).startsWith("FsKeyboard"))
        }
    }

    /** The libraries must not bring words in Japanese, or the system would stop there and show English. */
    @Test
    fun theNextLanguageOfThePhoneIsUsedWhenTheFirstHasNoText() {
        assertEquals("介面語言", title(inLanguages("ja-JP", "zh-TW")))
        assertEquals("App language", title(inLanguages("ja-JP", "en-US", "zh-TW")))
    }

    @Test
    fun aPickChangesTheSettingsAndFollowingThePhoneBringsItBack() {
        assertNull(InterfaceLanguage.chosen(app))
        fun open() = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        assertEquals("介面語言", title(open()))

        assertTrue(InterfaceLanguage.choose(app, AppLanguage.ENGLISH))
        val english = open()
        assertEquals("App language", title(english))
        assertEquals("English", english.findViewById<SettingsLink>(R.id.menu_language).value)
        // Only the language is another one.
        assertEquals(app.resources.configuration.fontScale, english.resources.configuration.fontScale, 0f)
        assertEquals(app.resources.configuration.screenWidthDp, english.resources.configuration.screenWidthDp)

        InterfaceLanguage.choose(app, null)
        assertEquals("跟手機一樣", open().findViewById<SettingsLink>(R.id.menu_language).value)
    }

    @Test
    fun theLanguagePageListsEachLanguageInItself() {
        val activity = Robolectric.buildActivity(ImeSettingsActivity::class.java).setup().get()
        activity.findViewById<View>(R.id.menu_language).performClick()
        val page = activity.findViewById<SettingsPageView>(R.id.page_language)
        assertEquals(View.VISIBLE, page.visibility)
        val said = texts(page)
        for (name in listOf("繁體中文", "English", "跟手機一樣", "現在是繁體中文")) assertTrue("$name in $said", name in said)
        val english = views(page).first { it is TextView && it.text.toString() == "English" }
        (english.parent.parent as View).performClick()
        assertEquals(AppLanguage.ENGLISH, InterfaceLanguage.chosen(activity))
    }

    private fun views(view: View): List<View> =
        listOf(view) + ((view as? android.view.ViewGroup)?.let { group -> (0 until group.childCount).flatMap { views(group.getChildAt(it)) } }.orEmpty())

    private fun texts(view: View) = views(view).filterIsInstance<TextView>().map { it.text.toString() }

    /** From Android 13 on the system has the pick, so its own page for this app says the same. */
    @Test
    @Config(sdk = [34], qualifiers = "zh-rTW")
    fun theSystemKeepsThePickOnNewerPhones() {
        assertNull(InterfaceLanguage.chosen(app))
        InterfaceLanguage.choose(app, AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, InterfaceLanguage.chosen(app))
        assertNull(KeyboardPreferences(app).interfaceLanguage())
        InterfaceLanguage.choose(app, null)
        assertNull(InterfaceLanguage.chosen(app))
    }

    @Test
    fun theTextOfTheKeyboardFollowsThePick() {
        val base: Activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val picked = InterfaceLanguage.context(base, AppLanguage.ENGLISH)
        assertEquals("Back", picked.getString(R.string.key_back))
        assertEquals("返回", base.getString(R.string.key_back))
        assertEquals(base.resources.configuration.orientation, picked.resources.configuration.orientation)
    }
}
