package com.fskeyboard.ime.keyboard

internal enum class ZhuyinClass {
    INITIAL,
    MEDIAL,
    FINAL,
    TONE,
}

internal object ZhuyinPhonology {
    private val initials = setOf(
        'ㄅ', 'ㄆ', 'ㄇ', 'ㄈ',
        'ㄉ', 'ㄊ', 'ㄋ', 'ㄌ',
        'ㄍ', 'ㄎ', 'ㄏ',
        'ㄐ', 'ㄑ', 'ㄒ',
        'ㄓ', 'ㄔ', 'ㄕ', 'ㄖ',
        'ㄗ', 'ㄘ', 'ㄙ',
    )
    private val medials = setOf('ㄧ', 'ㄨ', 'ㄩ')
    private val finals = setOf(
        'ㄚ', 'ㄛ', 'ㄜ', 'ㄝ',
        'ㄞ', 'ㄟ', 'ㄠ', 'ㄡ',
        'ㄢ', 'ㄣ', 'ㄤ', 'ㄥ',
        'ㄦ',
    )
    private val tones = setOf('ˊ', 'ˇ', 'ˋ', '˙')

    fun classify(ch: Char): ZhuyinClass? = when (ch) {
        in initials -> ZhuyinClass.INITIAL
        in medials -> ZhuyinClass.MEDIAL
        in finals -> ZhuyinClass.FINAL
        in tones -> ZhuyinClass.TONE
        else -> null
    }

    /** Taiwan bopomofo: a medial only follows the initials that can take it. */
    fun medialFits(initial: Char?, medial: Char): Boolean {
        val head = initial ?: return true
        return when (head) {
            'ㄅ', 'ㄆ', 'ㄇ' -> medial != 'ㄩ'
            'ㄈ' -> medial == 'ㄨ'
            'ㄉ', 'ㄊ', 'ㄋ', 'ㄌ' -> true
            'ㄍ', 'ㄎ', 'ㄏ' -> medial == 'ㄨ'
            'ㄐ', 'ㄑ', 'ㄒ' -> medial == 'ㄧ' || medial == 'ㄩ'
            'ㄓ', 'ㄔ', 'ㄕ', 'ㄖ', 'ㄗ', 'ㄘ', 'ㄙ' -> medial == 'ㄨ'
            else -> true
        }
    }
}

/**
 * 平聲 has no glyph. [ZhuyinTone.NONE] means the syllable is still unfinished,
 * so an unmarked reading is not the same as first tone.
 */
internal enum class ZhuyinTone {
    NONE,
    LEVEL,
    SECOND,
    THIRD,
    FOURTH,
    NEUTRAL,
    ;

    val mark: String
        get() = when (this) {
            NONE, LEVEL -> ""
            SECOND -> "ˊ"
            THIRD -> "ˇ"
            FOURTH -> "ˋ"
            NEUTRAL -> "˙"
        }

    val chosen: Boolean
        get() = this != NONE
}
