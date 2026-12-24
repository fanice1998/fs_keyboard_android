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

/** 聲母 that are not a syllable by themselves. Typed alone they stand for any syllable that starts with them. */
internal const val LONE_INITIALS = "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒ"

/** True for ㄅ, ㄋ, ㄏ … typed with nothing after it. ㄓ ㄔ ㄕ ㄖ ㄗ ㄘ ㄙ are whole syllables and are not. */
internal fun isLoneInitial(syllable: String): Boolean {
    val body = syllable.trimEnd('ˊ', 'ˇ', 'ˋ', '˙')
    return body.length == 1 && body[0] in LONE_INITIALS
}

/** A reading with at least one [isLoneInitial] syllable: some words were typed by their 聲母 only. */
internal fun isAbbreviated(syllables: List<String>): Boolean = syllables.any { isLoneInitial(it) }
