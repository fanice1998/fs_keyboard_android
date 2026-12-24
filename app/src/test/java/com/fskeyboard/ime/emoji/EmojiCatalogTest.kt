package com.fskeyboard.ime.emoji

import com.fskeyboard.ime.readProjectFile
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class EmojiCatalogTest {
    private val categories = JSONObject(readProjectFile("src/main/assets/emoji.json")).getJSONArray("categories").let { all ->
        (0 until all.length()).associate { at ->
            val items = all.getJSONObject(at).getJSONArray("items")
            all.getJSONObject(at).getString("id") to List(items.length()) { items.getString(it) }
        }
    }

    @Test
    fun everydayEmojiAreOnTheTabs() {
        val all = categories.values.flatten()
        val everyday = "🔥 ✨ 🎉 🎁 🎈 ☀️ 🌧️ ☔ 🌈 ⭐ 🌙 ❄️ ⚡ 💧 🌊 🌹 🌸 💐 🥹 🥲 🫠 🫶 🤦 🤷 🙋 🙇 👑 💍 👗 🔔 📌 ✏️ 🔒 ➡️ ➕ 🧧"
        assertEquals(emptyList<String>(), everyday.split(' ').filter { it !in all })
    }

    @Test
    fun noEmojiIsThereTwice() {
        val all = categories.values.flatten().map { it.replace("\uFE0F", "") }
        assertEquals(emptyList<String>(), all.groupingBy { it }.eachCount().filter { it.value > 1 }.keys.toList())
    }

    @Test
    fun leavesOutWhatTheFontCannotDraw() {
        assertEquals(listOf("😀"), EmojiCatalog.drawable(listOf("😀", "🫪")) { it == "😀" })
        // A font that knows none of them says nothing useful, so the tab is not emptied.
        assertEquals(listOf("😀", "🫪"), EmojiCatalog.drawable(listOf("😀", "🫪")) { false })
    }
}
