package com.fskeyboard.ime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The rules of docs/settings.md that can be checked: one question for each category, and a page for each. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW")
class SettingsCategoryTest {
    private val app = RuntimeEnvironment.getApplication()
    private val all = SettingsCategory.values().toList()

    @Test
    fun eachCategoryHasItsOwnNameAndQuestion() {
        for (part in listOf<(SettingsCategory) -> Int>({ it.title }, { it.asks }, { it.holds })) {
            val said = all.map { app.getString(part(it)) }
            assertEquals(said.size, said.toSet().size)
        }
        // A name with an "and" in it holds two questions.
        for (category in all) assertFalse(app.getString(category.title), '與' in app.getString(category.title))
    }

    @Test
    fun everyPageUnderTheMenuIsACategoryAndGroupsStayTogether() {
        assertEquals(SettingsPage.values().filter { it.parent == SettingsPage.ROOT }.toSet(), all.map { it.page }.toSet())
        assertEquals(all.map { it.group }.distinct(), SettingsGroup.values().toList())
        assertEquals(all, all.sortedBy { it.group.ordinal })
    }

    @Test
    fun theDocumentListsWhatTheMenuShows() {
        val document = java.io.File("../docs/settings.md").readText()
        for (category in all) {
            val name = app.getString(category.title)
            assertTrue(name, "| $name | ${app.getString(category.asks)} |" in document)
        }
    }
}
