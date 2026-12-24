package com.fskeyboard.ime.settings

import com.fskeyboard.ime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** docs/privacy.md is what a store links to, so it has to say the same as the page in the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rTW")
class PrivacyTextTest {
    private val context = RuntimeEnvironment.getApplication()
    private val document = File("../docs/privacy.md").readText()

    @Test
    fun theDocumentHasTheWordsOfThePage() {
        val page = buildList {
            add(context.getString(R.string.privacy_intro))
            for (group in PrivacyText.GROUPS) {
                add("## " + context.getString(group.title))
                for ((name, note) in group.rows) {
                    add("### " + context.getString(name))
                    add(context.getString(note))
                }
            }
            add(context.getString(R.string.privacy_end))
        }
        val paragraphs = document.split("\n\n").map { it.trim() }.filter { it.isNotEmpty() }
        // The document also has its own title, a line on this rule, and the heading and place for a contact.
        assertEquals(page, paragraphs.drop(2).dropLast(2).filter { it != "## 變更" })
    }

    @Test
    fun theDocumentGivesNobodysAddress() {
        assertFalse(document.contains('@'))
    }
}
