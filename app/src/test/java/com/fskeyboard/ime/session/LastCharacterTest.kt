package com.fskeyboard.ime.session

import android.app.Activity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.fskeyboard.ime.emoji.EmojiCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One delete takes one character away, however many parts its emoji has. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LastCharacterTest {
    private val whole = listOf(
        "😀", // a surrogate pair
        "❤️", "☺️", "🅰️", // with a variation selector
        "👍🏽", "☝🏿", "✌🏻", // with a skin tone
        "🇹🇼", "🇯🇵", // two regional letters
        "1️⃣", "#️⃣", "*⃣", // keycaps
        "👨‍👩‍👧‍👦", "👩🏽‍💻", "🧑🏻‍🤝‍🧑🏿", "🤷🏼‍♀️", "🏳️‍🌈", "🏴‍☠️", "👁️‍🗨️", "❤️‍🔥", "👩🏻‍❤️‍💋‍👨🏿", "⛹🏽‍♂️", // joined
        "🏴󠁧󠁢󠁥󠁮󠁧󠁿", // a flag made of tags
    )

    @Test
    fun everyEmojiIsOneCharacter() {
        for (emoji in whole) for (before in listOf("", "字", "a", "1", "😀", "👍🏽", "🇹🇼", "❤️")) {
            assertEquals("$before then $emoji", emoji.length, lastCharacterLength(before + emoji))
        }
    }

    @Test
    fun everyEmojiOfThePanelIsOneCharacter() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val all = EmojiCatalog.load(activity).flatMap { it.items }
        assertTrue(all.size > 100)
        assertEquals(emptyList<String>(), all.filter { lastCharacterLength("字$it") != it.length })
    }

    @Test
    fun plainTextGoesOneCodePointAtATime() {
        assertEquals(0, lastCharacterLength(""))
        for (text in listOf("字", "a", "\n", "ㄅ", "1", "é", "。")) assertEquals(text, 1, lastCharacterLength("字$text"))
        // A rare Han character takes two units.
        assertEquals(2, lastCharacterLength("字𠮷"))
        // An accent goes before its letter.
        assertEquals(1, lastCharacterLength("e\u0301"))
        // A joiner between letters joins nothing here.
        assertEquals(1, lastCharacterLength("a\u200Db"))
        assertEquals(1, lastCharacterLength("a⃣"))
    }

    @Test
    fun aHalfTypedFlagGoesAlone() {
        val letter = "🇹🇼".substring(0, 2)
        assertEquals(2, lastCharacterLength("🇹🇼$letter"))
        assertEquals(4, lastCharacterLength("🇹🇼🇯🇵"))
    }

    /** With a real text field, one press per emoji empties it and never leaves half of one. */
    @Test
    fun aRealFieldLosesOneEmojiPerPress() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val field = EditText(activity)
        activity.setContentView(field)
        val connection = field.onCreateInputConnection(EditorInfo())
        val session = EditorSession { connection }
        for (emoji in whole) connection.commitText(emoji, 1)
        for (left in whole.indices.reversed()) {
            session.beginDeletePress()
            assertTrue(session.deleteOne())
            assertEquals(whole.take(left).joinToString(""), field.text.toString())
        }
    }
}
