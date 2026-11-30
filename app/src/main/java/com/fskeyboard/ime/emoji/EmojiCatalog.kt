package com.fskeyboard.ime.emoji

import android.content.Context
import org.json.JSONObject

/**
 * Built-in emoji catalog loaded from assets/emoji.json. Each category has an
 * id, a display label, and a list of emoji strings (codepoints). Bundled with
 * the APK, so the emoji keyboard works offline.
 */
internal data class EmojiCategory(
    val id: String,
    val label: String,
    val items: List<String>,
)

internal object EmojiCatalog {
    const val HISTORY_ID = "__history__"
    const val HISTORY_LABEL = "歷史"

    @Volatile private var cached: List<EmojiCategory>? = null

    fun load(context: Context): List<EmojiCategory> {
        cached?.let { return it }
        val json = context.assets.open("emoji.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        val cats = ArrayList<EmojiCategory>()
        val arr = root.getJSONArray("categories")
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val items = ArrayList<String>()
            val ia = c.getJSONArray("items")
            for (j in 0 until ia.length()) items += ia.getString(j)
            cats += EmojiCategory(c.getString("id"), c.getString("label"), items)
        }
        cached = cats
        return cats
    }

    /** Category list with the history page prepended. */
    fun withHistory(context: Context, history: List<String>): List<EmojiCategory> {
        val cats = load(context).toMutableList()
        return listOf(EmojiCategory(HISTORY_ID, HISTORY_LABEL, history)) + cats
    }
}
