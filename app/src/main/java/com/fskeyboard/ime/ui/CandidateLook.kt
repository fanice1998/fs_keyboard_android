package com.fskeyboard.ime.ui

/** How a candidate is marked. [CHIP] is the box the keyboard always drew. */
internal enum class CandidateStyle {
    CHIP, LINE, DIVIDER, PLAIN;

    companion object {
        fun of(stored: String?): CandidateStyle? = values().firstOrNull { it.name == stored }
    }
}

/** Where the reading of the unfinished word is shown. */
internal enum class ReadingPlace {
    BUBBLE, BAR, OFF;

    companion object {
        fun of(stored: String?): ReadingPlace? = values().firstOrNull { it.name == stored }
    }
}

/** A tool that can sit in the candidate bar while nothing is typed. */
internal enum class IdleTool {
    EMOJI, HANDWRITING, VOICE, CLIPBOARD, SETTINGS, HIDE, SWITCH_THEME;

    companion object {
        fun of(stored: String?): IdleTool? = values().firstOrNull { it.name == stored }
    }
}

/**
 * Everything the candidate row needs to size and draw itself apart from colors. The defaults are
 * what the row drew before themes had these settings. No Android types.
 */
internal data class CandidateLook(
    val style: CandidateStyle = CandidateStyle.CHIP,
    /** Bar height in dp. [BAR_UNSET] lets the content decide, as it always did. */
    val barDp: Int = BAR_UNSET,
    val sp: Int = DEFAULT_SP,
    val firstBig: Boolean = false,
    val cornerDp: Int = DEFAULT_CORNER_DP,
) {
    /** Text size for the candidate at [index]. The first one is larger while [firstBig] is on. */
    fun textSp(index: Int): Float = sp + if (firstBig && index == 0) BIG_EXTRA_SP else 0f

    /** True when the first candidate is drawn heavier than the rest. */
    fun bold(index: Int): Boolean = index == 0 && (firstBig || style == CandidateStyle.PLAIN)

    /** The size of the largest text in the row. The row and the chip height are worked from it. */
    val largestSp: Float get() = textSp(0).coerceAtLeast(sp.toFloat())

    /** Chips and boxes are drawn only in the [CandidateStyle.CHIP] style. */
    val boxed: Boolean get() = style == CandidateStyle.CHIP

    /**
     * The bar height to ask for in dp, or null to keep the content-sized row. A set height is never
     * smaller than what the largest text needs.
     */
    fun requestedBarDp(): Int? = if (barDp == BAR_UNSET) null else barDp.coerceAtLeast(CandidateRules.neededBarDp(this))

    companion object {
        const val BAR_UNSET = -1
        const val BAR_MIN_DP = 38
        const val BAR_MAX_DP = 64
        const val SP_MIN = 15
        const val SP_MAX = 26
        const val DEFAULT_SP = 18
        const val DEFAULT_CORNER_DP = 8
        const val CORNER_MAX_DP = 22
        const val BIG_EXTRA_SP = 5f
        val STOCK = CandidateLook()

        fun barDp(raw: Int): Int = if (raw < 0) BAR_UNSET else raw.coerceIn(BAR_MIN_DP, BAR_MAX_DP)
    }
}

/** Pure rules of the candidate row. Tested without a screen. */
internal object CandidateRules {
    /** Text height, as a share of the size, plus the room above and below a chip. */
    private const val LINE_FACTOR = 1.3
    private const val PAD_DP = 12

    /**
     * The bar's minimum height in dp. A tool row needs room for its 40 dp buttons, and the bar
     * keeps that room even while the tools are hidden, so showing them never moves the keys.
     */
    fun barMinDp(look: CandidateLook, hasTools: Boolean): Int {
        val base = look.requestedBarDp() ?: STOCK_BAR_DP
        return if (hasTools) maxOf(base, IdleTools.MIN_HEIGHT_DP + BAR_PADDING_DP) else base
    }

    /** Height of a cell in the expanded panel and the middle block. 44 dp until the text outgrows it. */
    fun cellDp(look: CandidateLook): Int =
        maxOf(STOCK_CELL_DP, kotlin.math.ceil(look.sp * LINE_FACTOR + CELL_PAD_DP).toInt())

    /** Text size in the panel chips. They were 20 sp when the strip was 18, and keep that gap. */
    fun panelSp(look: CandidateLook): Float = PANEL_BASE_SP + (look.sp - CandidateLook.DEFAULT_SP)

    const val STOCK_CELL_DP = 44
    private const val CELL_PAD_DP = 16
    private const val PANEL_BASE_SP = 20f
    const val STOCK_BAR_DP = 40
    private const val BAR_PADDING_DP = 4

    /** The smallest bar that holds the largest text of [look]. */
    fun neededBarDp(look: CandidateLook): Int =
        kotlin.math.ceil(look.largestSp * LINE_FACTOR + PAD_DP).toInt()

    /**
     * The color the text sits on. A chip has its own face. The other styles draw straight on the
     * bar, so the check has to use the bar color, or the sample behind the bar when it is clear.
     */
    fun textBackdrop(style: CandidateStyle, face: Int, bar: Int): Int =
        if (style == CandidateStyle.CHIP) face else bar

    /**
     * Colors the text of this style can sit on: the faces for a chip, the bar for the rest. A clear
     * bar is replaced by each of the [samples] behind it.
     */
    fun backdrops(style: CandidateStyle, faces: List<Int>, bar: Int, barClear: Boolean, samples: List<Int>): List<Int> {
        if (style == CandidateStyle.CHIP) return faces
        return if (barClear && samples.isNotEmpty()) samples else listOf(bar)
    }

    /** The line under the chosen candidate keeps its accent color, so it never has to be checked as text. */
    const val LINE_DP = 3f
    const val DIVIDER_DP = 1f

    /** Reading shown in the bar: at most [READING_MAX_CHARS], the start cut off when it is longer. */
    const val READING_MAX_CHARS = 8
    const val READING_SP = 16

    fun readingForBar(reading: String, max: Int = READING_MAX_CHARS): String {
        if (reading.length <= max || max < 2) return reading
        return "…" + reading.takeLast(max - 1)
    }

    /** The same with a [caret] inside: the part around it, and where it stands there. Null stays at the end. */
    fun readingAroundCaret(reading: String, caret: Int?, max: Int = READING_MAX_CHARS): Pair<String, Int?> {
        if (caret == null || reading.length <= max || max < 3) return readingForBar(reading, max) to caret
        val from = (caret - max / 2).coerceIn(0, reading.length - max)
        val until = from + max
        val cut = StringBuilder(reading.substring(from, until))
        if (from > 0) cut[0] = '…'
        if (until < reading.length) cut[cut.lastIndex] = '…'
        return cut.toString() to caret - from
    }

    /** Whether the reading goes to the floating bubble. */
    fun bubbleShown(place: ReadingPlace): Boolean = place == ReadingPlace.BUBBLE

    /** Whether the reading goes in front of the candidates. */
    fun barReadingShown(place: ReadingPlace, reading: String): Boolean = place == ReadingPlace.BAR && reading.isNotEmpty()
}

/** The ordered list of tools in the idle bar. */
internal object IdleTools {
    const val MAX = 6

    /** A tap adds the tool at the end, a second tap takes it out. A full list ignores another add. */
    fun toggle(list: List<IdleTool>, tool: IdleTool): List<IdleTool> = when {
        tool in list -> list - tool
        list.size >= MAX -> list
        else -> list + tool
    }

    fun clean(list: List<IdleTool>): List<IdleTool> = list.distinct().take(MAX)

    fun encode(list: List<IdleTool>): String = clean(list).joinToString(",") { it.name }

    /** Unknown names and repeats are dropped. A blank text is the empty list. */
    fun decode(raw: String?): List<IdleTool> {
        if (raw.isNullOrBlank()) return emptyList()
        return clean(raw.split(',').mapNotNull { IdleTool.of(it.trim()) })
    }

    /**
     * The tools to draw. Handwriting is gone while it is turned off. A password field gets no
     * clipboard and no voice.
     */
    fun visible(list: List<IdleTool>, password: Boolean, handwritingOn: Boolean): List<IdleTool> =
        list.filter { tool ->
            when (tool) {
                IdleTool.HANDWRITING -> handwritingOn
                IdleTool.CLIPBOARD, IdleTool.VOICE -> !password
                else -> true
            }
        }

    /**
     * True only when the row has nothing else to say: no candidates, no status message, and
     * nothing from the clipboard hint, a code or the system autofill.
     */
    fun showing(
        tools: List<IdleTool>,
        candidatesEmpty: Boolean,
        messageEmpty: Boolean,
        inlineSuggestions: Boolean,
        composing: Boolean,
    ): Boolean = tools.isNotEmpty() && candidatesEmpty && messageEmpty && !inlineSuggestions && !composing

    /** Smallest tap target, in dp. */
    const val MIN_WIDTH_DP = 48
    const val MIN_HEIGHT_DP = 40
}
