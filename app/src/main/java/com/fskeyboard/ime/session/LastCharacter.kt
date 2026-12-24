package com.fskeyboard.ime.session

/**
 * How many UTF-16 units the last character of [text] takes, as the person who deletes it sees it.
 * An emoji is one character with its skin tone, its variation selector and everything joined to it,
 * and so are a flag and a keycap. Every other code point is a character of its own, so a combining
 * accent goes before its letter, the way Android's own delete key does it.
 */
internal fun lastCharacterLength(text: CharSequence): Int {
    if (text.isEmpty()) return 0
    val end = text.length
    if (isRegional(Character.codePointBefore(text, end))) {
        // Flags are pairs. A row of them only says from its beginning which two belong together.
        var letters = 0
        var at = end
        while (at > 0 && isRegional(Character.codePointBefore(text, at))) {
            letters += 1
            at -= REGIONAL_UNITS
        }
        return if (letters % 2 == 0) 2 * REGIONAL_UNITS else REGIONAL_UNITS
    }
    var start = pieceStart(text, end)
    while (start > 1 && text[start - 1] == JOINER && isPictograph(Character.codePointAt(text, start))) {
        val before = pieceStart(text, start - 1)
        if (!isPictograph(Character.codePointAt(text, before))) break
        start = before
    }
    return end - start
}

/** Where the code point before [end] starts, with the base it belongs to when it is a mark on an emoji. */
private fun pieceStart(text: CharSequence, end: Int): Int {
    val last = Character.codePointBefore(text, end)
    val alone = end - Character.charCount(last)
    if (alone == 0) return alone
    return when {
        isVariation(last) -> alone - Character.charCount(Character.codePointBefore(text, alone))
        last == KEYCAP -> {
            val key = skipVariation(text, alone)
            if (key > 0 && text[key - 1] in KEYCAP_KEYS) key - 1 else alone
        }
        last in SKIN_TONES || last in TAGS -> {
            var at = alone
            if (last in TAGS) while (at > 0 && Character.codePointBefore(text, at) in TAGS) at -= TAG_UNITS
            at = skipVariation(text, at)
            if (at == 0) return alone
            val base = Character.codePointBefore(text, at)
            if (isPictograph(base) && base !in SKIN_TONES) at - Character.charCount(base) else alone
        }
        else -> alone
    }
}

private fun skipVariation(text: CharSequence, end: Int): Int =
    if (end > 0 && text[end - 1] == EMOJI_VARIATION) end - 1 else end

private fun isRegional(code: Int): Boolean = code in 0x1F1E6..0x1F1FF

private fun isVariation(code: Int): Boolean = code in 0xFE00..0xFE0F || code in 0xE0100..0xE01EF

/** The blocks that emoji come from. Only asked about what stands beside a joiner, a skin tone or a tag. */
private fun isPictograph(code: Int): Boolean = code in 0x1F000..0x1FAFF || code in 0x2190..0x21FF ||
    code in 0x2300..0x23FF || code in 0x25A0..0x27BF || code in 0x2900..0x297F || code in 0x2B00..0x2BFF

private const val JOINER = '\u200D'
private const val EMOJI_VARIATION = '\uFE0F'
private const val KEYCAP = 0x20E3
private const val KEYCAP_KEYS = "0123456789#*"
private const val REGIONAL_UNITS = 2
private const val TAG_UNITS = 2
private val SKIN_TONES = 0x1F3FB..0x1F3FF
private val TAGS = 0xE0020..0xE007F
