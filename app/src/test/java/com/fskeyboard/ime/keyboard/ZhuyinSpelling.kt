package com.fskeyboard.ime.keyboard

/** The key each bopomofo sits on, so a test can type a reading. */
internal object ZhuyinSpelling {
    private val keys = ZhuyinLayout.keys.associate { it.label.single() to it.key }

    fun keysOf(glyphs: String): String = glyphs.map { keys.getValue(it) }.joinToString("")
}
