package com.fskeyboard.ime.ui

import java.nio.charset.StandardCharsets

/** The typeface family of the text on the keys. [SANS] is the system font the keyboard always used. */
internal enum class LabelFont {
    SANS, ROUND, SOFT, KAI, SERIF;

    companion object {
        fun of(stored: String?): LabelFont? = values().firstOrNull { it.name == stored }
    }
}

/** What is drawn under the text so it reads on any face. */
internal enum class LabelBacking {
    NONE, SHADOW, OUTLINE;

    companion object {
        fun of(stored: String?): LabelBacking? = values().firstOrNull { it.name == stored }
    }
}

/** Where the main text sits on its key. */
internal enum class LabelAlign {
    CENTER, TOP, TOP_LEFT;

    companion object {
        fun of(stored: String?): LabelAlign? = values().firstOrNull { it.name == stored }
    }
}

/** The small text printed in a key corner. */
internal enum class CornerHint {
    NONE, QWERTY;

    companion object {
        fun of(stored: String?): CornerHint? = values().firstOrNull { it.name == stored }
    }
}

/** One font file to load, or the system font. [file] is the name under `res/font`. */
internal data class FontPick(val font: LabelFont, val file: String?, val weight: Int, val fakeBold: Boolean)

/**
 * The text rules of a theme. No Android types, so the unit tests run it on the JVM.
 */
internal object KeyText {
    const val WEIGHT_REGULAR = 400
    const val WEIGHT_MEDIUM = 500
    const val WEIGHT_BOLD = 700
    val WEIGHTS = listOf(WEIGHT_REGULAR, WEIGHT_MEDIUM, WEIGHT_BOLD)

    const val LABEL_SP_MIN = 14
    const val LABEL_SP_MAX = 28
    const val LABEL_SP_DEFAULT = 20
    const val TONE_SP_MIN = 18
    const val TONE_SP_MAX = 38

    /** Tone size not chosen: the keyboard draws the tone as it always did. */
    const val TONE_UNSET = -1

    /** The size the tone has before the user moves the slider. Same as a plain label. */
    const val TONE_SP_SHOWN = 20
    const val ICON_DP_MIN = 14
    const val ICON_DP_MAX = 26

    /** Icon size not chosen: the icon is 48% of the key's short side. */
    const val ICON_UNSET = -1

    /** The icon size shown before the user moves the slider. */
    const val ICON_DP_SHOWN = 22
    const val CORNER_HINT_SP = 9.5f
    const val SPACE_TEXT_MAX = 8

    /** Room kept at the left and right edge of a key. */
    const val SIDE_MARGIN_DP = 2f
    const val TOP_PAD_DP = 3f
    const val LEFT_PAD_DP = 5f
    const val OUTLINE_DP = 3f
    const val OUTLINE_ALPHA_PERCENT = 80
    const val SHADOW_DP = 1.5f

    /** Files that exist in `res/font`, by font. [LabelFont.SANS] is the system font. */
    private val FILES: Map<LabelFont, List<Int>> = mapOf(
        LabelFont.ROUND to listOf(400, 500, 700),
        LabelFont.SOFT to listOf(400),
        LabelFont.KAI to listOf(400, 700),
        LabelFont.SERIF to listOf(400, 500, 700),
    )

    private val FILE_STEM = mapOf(
        LabelFont.ROUND to "keys_round_",
        LabelFont.SOFT to "keys_soft_",
        LabelFont.KAI to "keys_kai_",
        LabelFont.SERIF to "keys_serif_",
    )

    /** Glyphs no bundled font has. They are drawn with the system font. */
    val MISSING_EVERYWHERE = setOf('⇪')
    val MISSING_IN_SOFT = setOf('⇧', '␣')

    fun weightOf(stored: Int): Int = WEIGHTS.minByOrNull { kotlin.math.abs(it - stored) } ?: WEIGHT_REGULAR

    /**
     * The file to use for [font] at [weight], or the system font. A weight the font has no file for
     * takes the nearest one; a bold request that lands on a lighter file is faked bold.
     */
    fun pick(font: LabelFont, weight: Int): FontPick {
        val want = weightOf(weight)
        val have = FILES[font]
        if (have == null) return FontPick(font, null, want, fakeBold = false)
        val nearest = have.minByOrNull { kotlin.math.abs(it - want) } ?: WEIGHT_REGULAR
        return FontPick(font, FILE_STEM.getValue(font) + nearest, nearest, fakeBold = want >= WEIGHT_BOLD && nearest < 600)
    }

    /** Whether [font] draws every glyph of [text] by its own knowledge of the files. */
    fun fontCovers(font: LabelFont, text: String): Boolean {
        if (font == LabelFont.SANS) return true
        return text.none { it in MISSING_EVERYWHERE || (font == LabelFont.SOFT && it in MISSING_IN_SOFT) }
    }

    fun labelSp(stored: Int): Int = stored.coerceIn(LABEL_SP_MIN, LABEL_SP_MAX)

    fun toneSp(stored: Int): Int = if (stored < 0) TONE_UNSET else stored.coerceIn(TONE_SP_MIN, TONE_SP_MAX)

    fun iconDp(stored: Int): Int = if (stored < 0) ICON_UNSET else stored.coerceIn(ICON_DP_MIN, ICON_DP_MAX)

    /** The size the keyboard draws a label at when the user left the size alone is [base]. */
    fun scaled(base: Float, labelSp: Int): Float = base * labelSp / LABEL_SP_DEFAULT.toFloat()

    /**
     * The biggest size not above [size] at which text that is [textWidth] wide and [glyphHeight]
     * tall at [size] fits a face of [faceW]×[faceH] px. Both sides keep [sideMargin] px. With a
     * corner hint of [hintW]×[hintBottom] px (right edge to its left, top edge to its bottom) the
     * text also stays out of that corner. [align] decides which side the text hangs from.
     */
    fun fit(
        size: Float,
        textWidth: Float,
        glyphHeight: Float,
        faceW: Float,
        faceH: Float,
        sideMargin: Float,
        align: LabelAlign,
        hintW: Float = 0f,
        hintBottom: Float = 0f,
        leftPad: Float = sideMargin,
    ): Float {
        if (size <= 0f || textWidth <= 0f || glyphHeight <= 0f) return size
        val hasHint = hintW > 0f
        var availW = faceW - 2f * sideMargin
        var availH = faceH - 2f * sideMargin
        if (align == LabelAlign.TOP_LEFT) {
            availW = faceW - leftPad - (if (hasHint) hintW + sideMargin else sideMargin)
        }
        var fitted = size
        if (availW > 0f && textWidth > availW) fitted = size * availW / textWidth
        if (availH > 0f && glyphHeight > availH) fitted = minOf(fitted, size * availH / glyphHeight)
        if (hasHint && align != LabelAlign.TOP_LEFT) {
            // A centered or top-centered text only reaches the corner when it is wide enough.
            val half = textWidth * fitted / size / 2f
            if (half > faceW / 2f - hintW - sideMargin) {
                val clear = if (align == LabelAlign.CENTER) faceH - 2f * hintBottom else faceH - hintBottom - sideMargin
                if (clear > 0f && glyphHeight * fitted / size > clear) fitted = size * clear / glyphHeight
            }
        }
        return fitted.coerceAtLeast(MIN_FIT_PX).coerceAtMost(size)
    }

    private const val MIN_FIT_PX = 6f

    /** The baseline of the main text. [ascent] is negative like Android's. */
    fun baseline(align: LabelAlign, top: Float, centerY: Float, ascent: Float, descent: Float, topPad: Float): Float =
        if (align == LabelAlign.CENTER) centerY - (ascent + descent) / 2f else top + topPad - ascent

    fun anchorX(align: LabelAlign, left: Float, centerX: Float, leftPad: Float): Float =
        if (align == LabelAlign.TOP_LEFT) left + leftPad else centerX

    fun leftAligned(align: LabelAlign): Boolean = align == LabelAlign.TOP_LEFT

    /**
     * The tone mark is drawn about its own glyph when the user changed its size, or when the keys
     * are short (landscape). Otherwise it keeps the stock place.
     */
    fun toneByGlyph(toneSp: Int, shortKey: Boolean): Boolean = shortKey || toneSp != TONE_UNSET

    /** What lies under the text: the color, or 0 for nothing. Light themes use white, dark black. */
    fun backingColor(night: Boolean): Int = if (night) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()

    // ---------------------------------------------------------------
    // Space key text
    // ---------------------------------------------------------------

    /** The first [SPACE_TEXT_MAX] characters, with line breaks turned into nothing. */
    fun cleanSpaceText(raw: String): String {
        val flat = raw.filter { it != '\n' && it != '\r' && it != ' ' && it != ' ' }
        val points = flat.codePoints().toArray()
        if (points.size <= SPACE_TEXT_MAX) return flat
        return String(points, 0, SPACE_TEXT_MAX)
    }

    /** Keeps `=` and line breaks out of the save file. Plain letters stay as they are. */
    fun encodeSpaceText(text: String): String {
        val out = StringBuilder()
        for (b in text.toByteArray(StandardCharsets.UTF_8)) {
            val v = b.toInt() and 0xFF
            val c = v.toChar()
            if (v < 0x80 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '-' || c == '_' || c == '.')) {
                out.append(c)
            } else {
                out.append('%').append(HEX[v shr 4]).append(HEX[v and 15])
            }
        }
        return out.toString()
    }

    /** The text [encodeSpaceText] wrote, or null when [stored] is not valid. */
    fun decodeSpaceText(stored: String): String? {
        val bytes = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < stored.length) {
            val c = stored[i]
            if (c == '%') {
                if (i + 2 >= stored.length) return null
                val hi = Character.digit(stored[i + 1], 16)
                val lo = Character.digit(stored[i + 2], 16)
                if (hi < 0 || lo < 0) return null
                bytes.write(hi * 16 + lo)
                i += 3
            } else {
                if (c.code >= 0x80) return null
                bytes.write(c.code)
                i += 1
            }
        }
        val text = try {
            StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes.toByteArray())).toString()
        } catch (e: java.nio.charset.CharacterCodingException) {
            return null
        }
        return cleanSpaceText(text)
    }

    private const val HEX = "0123456789ABCDEF"
}

/** The English key under each zhuyin key of the standard (Daqian) keyboard. */
internal object QwertyHints {
    private val TABLE: Map<String, String> = linkedMapOf(
        "ㄅ" to "1", "ㄉ" to "2", "ˇ" to "3", "ˋ" to "4", "ㄓ" to "5", "ˊ" to "6", "˙" to "7",
        "ㄚ" to "8", "ㄞ" to "9", "ㄢ" to "0", "ㄦ" to "-",
        "ㄆ" to "q", "ㄊ" to "w", "ㄍ" to "e", "ㄐ" to "r", "ㄔ" to "t", "ㄗ" to "y",
        "ㄧ" to "u", "ㄛ" to "i", "ㄟ" to "o", "ㄣ" to "p",
        "ㄇ" to "a", "ㄋ" to "s", "ㄎ" to "d", "ㄑ" to "f", "ㄕ" to "g", "ㄘ" to "h",
        "ㄨ" to "j", "ㄜ" to "k", "ㄠ" to "l", "ㄤ" to ";",
        "ㄈ" to "z", "ㄌ" to "x", "ㄏ" to "c", "ㄒ" to "v", "ㄖ" to "b", "ㄙ" to "n",
        "ㄩ" to "m", "ㄝ" to ",", "ㄡ" to ".", "ㄥ" to "/",
    )

    /** The 41 zhuyin keys that have a hint. */
    val KEYS: Set<String> get() = TABLE.keys

    /** The English key for a zhuyin [label], or null for any other key. */
    fun of(label: String): String? = TABLE[label]
}

/** The text look the keyboard draws with, worked out once per theme and side. No Android types. */
internal data class KeyTextStyle(
    val font: LabelFont = LabelFont.SANS,
    val weight: Int = KeyText.WEIGHT_REGULAR,
    val backing: LabelBacking = LabelBacking.NONE,
    /** The color under the text for [backing]: white on a light side, black on a dark one. */
    val backingColor: Int = 0xFFFFFFFF.toInt(),
    val labelSp: Int = KeyText.LABEL_SP_DEFAULT,
    val toneSp: Int = KeyText.TONE_UNSET,
    val iconDp: Int = KeyText.ICON_UNSET,
    val align: LabelAlign = LabelAlign.CENTER,
    val cornerHint: CornerHint = CornerHint.NONE,
    val spaceText: String? = null,
) {
    /** The text is drawn the way it was before this setting existed. */
    val isStock: Boolean get() = this == STOCK || copy(backingColor = STOCK.backingColor) == STOCK

    companion object {
        val STOCK = KeyTextStyle()

        fun of(shape: ThemeShape, night: Boolean): KeyTextStyle = KeyTextStyle(
            font = shape.labelFont,
            weight = shape.labelWeight,
            backing = shape.labelBacking,
            backingColor = KeyText.backingColor(night),
            labelSp = shape.labelSp,
            toneSp = shape.toneSp,
            iconDp = shape.iconDp,
            align = shape.labelAlign,
            cornerHint = shape.cornerHint,
            spaceText = shape.spaceText,
        )
    }
}
