package com.fskeyboard.ime.settings

import androidx.annotation.StringRes
import com.fskeyboard.ime.R

/**
 * A demo drawing: [text] with one stroke over the characters [from] until [to].
 * [points] are x0,y0,x1,y1,... in 0..1, x across the covered characters, y down the text line.
 */
internal class GestureDemo(
    val text: String,
    val from: Int,
    val to: Int,
    val points: FloatArray,
)

internal class GestureEntry(
    val id: String,
    @StringRes val name: Int,
    @StringRes val description: Int,
    val demo: GestureDemo,
    /** What the gesture does, in a word: 刪除、選取、插入、換行、合併／分開. Feeds the settings row summary. */
    val action: String,
    /** A gesture that can't be told apart from writing stays off, and the help page does not show it. */
    val enabled: Boolean,
)

/**
 * The pen gestures the help page lists. A new gesture issue adds one entry here with
 * `enabled = true`; the page layout does not change.
 */
internal object GestureCatalog {
    const val DEMO_TEXT = "飛雪鍵盤好用"

    val all: List<GestureEntry> = listOf(
        GestureEntry(
            id = "scribble-delete",
            name = R.string.gesture_scribble_name,
            description = R.string.gesture_scribble_desc,
            demo = GestureDemo(
                text = DEMO_TEXT,
                from = 4,
                to = 6,
                points = floatArrayOf(
                    0.00f, 0.30f, 1.00f, 0.42f, 0.00f, 0.54f, 1.00f, 0.66f, 0.00f, 0.78f, 1.00f, 0.88f,
                ),
            ),
            action = "刪除",
            enabled = true,
        ),
        GestureEntry(
            id = "circle-underline-select",
            name = R.string.gesture_select_name,
            description = R.string.gesture_select_desc,
            demo = GestureDemo(
                text = DEMO_TEXT,
                from = 2,
                to = 4,
                points = floatArrayOf(
                    0.50f, 0.00f, 0.76f, 0.07f, 0.94f, 0.26f, 1.00f, 0.52f, 0.92f, 0.78f, 0.72f, 0.95f, 0.45f, 1.00f, 0.20f, 0.90f, 0.04f, 0.69f, 0.00f, 0.43f, 0.11f, 0.19f, 0.33f, 0.03f, 0.59f, 0.01f,
                ),
            ),
            action = "選取",
            enabled = true,
        ),
        GestureEntry(
            id = "caret-insert",
            name = R.string.gesture_insert_name,
            description = R.string.gesture_insert_desc,
            demo = GestureDemo(
                text = DEMO_TEXT,
                from = 2,
                to = 4,
                points = floatArrayOf(0.25f, 0.95f, 0.50f, 0.20f, 0.75f, 0.95f),
            ),
            action = "插入",
            enabled = true,
        ),
        GestureEntry(
            id = "return-newline",
            name = R.string.gesture_newline_name,
            description = R.string.gesture_newline_desc,
            demo = GestureDemo(
                text = DEMO_TEXT,
                from = 2,
                to = 4,
                points = floatArrayOf(0.50f, 0.10f, 0.50f, 0.90f, 0.05f, 0.90f),
            ),
            action = "換行",
            enabled = true,
        ),
        GestureEntry(
            id = "strike-delete",
            name = R.string.gesture_strike_name,
            description = R.string.gesture_strike_desc,
            demo = GestureDemo(
                text = DEMO_TEXT,
                from = 4,
                to = 6,
                points = floatArrayOf(0.00f, 0.50f, 1.00f, 0.50f),
            ),
            action = "刪除",
            enabled = true,
        ),
        GestureEntry(
            id = "join-split",
            name = R.string.gesture_joinsplit_name,
            description = R.string.gesture_joinsplit_desc,
            demo = GestureDemo(
                text = "Fly Snow",
                from = 2,
                to = 4,
                points = floatArrayOf(0.10f, 0.35f, 0.25f, 0.80f, 0.50f, 0.95f, 0.75f, 0.80f, 0.90f, 0.35f),
            ),
            action = "合併／分開",
            enabled = true,
        ),
    )

    fun listed(entries: List<GestureEntry> = all): List<GestureEntry> = entries.filter { it.enabled }

    /** The settings row subtitle, built from the enabled gestures only; empty when none is enabled. */
    fun summary(entries: List<GestureEntry> = all): String {
        val actions = listed(entries).map { it.action }.distinct()
        return if (actions.isEmpty()) "" else "用筆在字上" + actions.joinToString("、")
    }

    /** The line above the cards: only shown while exactly one gesture is listed. */
    @StringRes
    fun introFor(count: Int): Int? = if (count == 1) R.string.gestures_intro_one else null
}

internal object GestureColumns {
    const val BIG_FONT_SCALE = 1.5f
    const val MIN_TWO_COLUMN_WIDTH_DP = 360

    fun count(fontScale: Float, widthDp: Int): Int =
        if (fontScale >= BIG_FONT_SCALE || widthDp < MIN_TWO_COLUMN_WIDTH_DP) 1 else 2
}
