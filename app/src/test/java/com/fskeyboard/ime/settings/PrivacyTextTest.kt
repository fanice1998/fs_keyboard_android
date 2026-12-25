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
            add("## " + context.getString(R.string.privacy_contact))
            add(context.getString(R.string.privacy_mail_to_note, context.getString(R.string.privacy_mail_address)))
            add(context.getString(R.string.privacy_contact_note))
            add("<" + context.getString(R.string.privacy_contact_url) + ">")
            add(context.getString(R.string.privacy_end))
        }
        val paragraphs = document.split("\n\n").map { it.trim() }.filter { it.isNotEmpty() }
        // The document also has its own title, a line on this rule, and a heading over the last line.
        assertEquals(page, paragraphs.drop(2).filter { it != "## 變更" })
    }

    @Test
    fun theContactIsTheOnlyAddress() {
        assertFalse(document.replace(context.getString(R.string.privacy_mail_address), "").contains('@'))
    }
}
