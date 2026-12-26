package com.fskeyboard.ime.pet

/** How many characters make a pet grow, and what counts as one. */
internal object PetGrowth {
    private val STAGE_AT = intArrayOf(0, 50, 1_000, 5_000, 20_000)
    private val COAT_AT = intArrayOf(0, 5_000, 20_000, 30_000)

    private val LOOK_AT = intArrayOf(0, 10_000, 25_000)

    val STAGES = STAGE_AT.size
    val COATS = COAT_AT.size
    val LOOKS = LOOK_AT.size

    /** The first stage that is big enough to wear something. */
    const val LOOK_STAGE = 2

    /** The characters that [stage] starts at. */
    fun stageAt(stage: Int): Int = STAGE_AT[stage]

    /** The characters that [coat] is given at. */
    fun coatAt(coat: Int): Int = COAT_AT[coat]

    /** The characters that [look] is given at. */
    fun lookAt(look: Int): Int = LOOK_AT[look]

    fun stageOf(count: Int): Int = STAGE_AT.indexOfLast { count >= it }.coerceAtLeast(0)

    fun hasCoat(coat: Int, count: Int): Boolean = coat in COAT_AT.indices && count >= COAT_AT[coat]

    fun hasLook(look: Int, count: Int): Boolean = look in LOOK_AT.indices && count >= LOOK_AT[look]

    /** How far [count] is from its stage to the next, from 0 to 1. 1 when there is no next. */
    fun progress(count: Int): Float {
        val stage = stageOf(count)
        if (stage == STAGES - 1) return 1f
        return ((count - STAGE_AT[stage]).toFloat() / (STAGE_AT[stage + 1] - STAGE_AT[stage])).coerceIn(0f, 1f)
    }

    /**
     * The characters in [text] that are fed to the pet, one after the other. Spaces and line ends are
     * none, and an emoji made of several parts is one.
     */
    fun bites(text: String): List<String> {
        val found = ArrayList<String>()
        var joined = false
        var at = 0
        while (at < text.length) {
            val code = text.codePointAt(at)
            val length = Character.charCount(code)
            val part = text.substring(at, at + length)
            at += length
            when {
                code == ZERO_WIDTH_JOINER -> {
                    joined = found.isNotEmpty()
                    if (joined) found[found.lastIndex] += part
                }
                joined || found.isNotEmpty() && belongsToTheOneBefore(code) -> {
                    found[found.lastIndex] += part
                    joined = false
                }
                Character.isWhitespace(code) || Character.isSpaceChar(code) || Character.isISOControl(code) -> Unit
                Character.getType(code) == Character.FORMAT.toInt() -> Unit
                else -> found += part
            }
        }
        return found
    }

    private fun belongsToTheOneBefore(code: Int): Boolean = code in SKIN_TONES || when (Character.getType(code).toByte()) {
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> false
    }

    private const val ZERO_WIDTH_JOINER = 0x200D
    private val SKIN_TONES = 0x1F3FB..0x1F3FF
}
