package com.fskeyboard.ime.emoji

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * LRU history of used emoji, persisted in SharedPreferences as a JSON array
 * ordered most-recently-used first. Long-press removal deletes the entry; using
 * the emoji again re-inserts it at the front.
 */
internal class EmojiHistory(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun all(): List<String> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun record(emoji: String) {
        val list = ArrayList(all())
        list.remove(emoji)
        list.add(0, emoji)
        while (list.size > MAX) list.removeAt(list.size - 1)
        save(list)
    }

    fun remove(emoji: String) {
        val list = ArrayList(all())
        if (list.remove(emoji)) save(list)
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun save(list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        prefs.edit().putString(KEY, arr.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "emoji_history"
        const val KEY = "lru"
        const val MAX = 100
    }
}
