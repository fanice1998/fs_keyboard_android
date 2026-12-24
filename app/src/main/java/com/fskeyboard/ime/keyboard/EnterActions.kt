package com.fskeyboard.ime.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** What the enter key does for one field: a new line, or [actionId]. */
internal data class EnterChoice(
    val actionId: Int = EditorInfo.IME_ACTION_NONE,
    /** The field has something to run, even when its own [actionId] is 0. */
    val runs: Boolean = false,
    /** Choosing a candidate. The key draws a check instead of the return arrow. */
    val confirming: Boolean = false,
) {
    val newline: Boolean
        get() = !runs && !confirming
}

/**
 * The field decides the key. [EditorInfo.IME_FLAG_NO_ENTER_ACTION] is a newline.
 * A custom [EditorInfo.actionLabel] runs its own id. With no action, a multi-line field breaks
 * the line and a single-line field is done. The key shows a picture for all of them.
 */
internal object EnterActions {
    fun choose(info: EditorInfo?): EnterChoice {
        if (info == null) return EnterChoice()
        val input = info.inputType
        val text = input and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT
        val multiline = text && input and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        return choose(
            action = info.imeOptions and EditorInfo.IME_MASK_ACTION,
            noEnterAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0,
            actionLabel = info.actionLabel?.toString(),
            actionId = info.actionId,
            multiline = multiline,
        )
    }

    fun choose(
        action: Int,
        noEnterAction: Boolean,
        actionLabel: String?,
        actionId: Int,
        multiline: Boolean,
    ): EnterChoice {
        if (noEnterAction) return EnterChoice()
        if (!actionLabel.isNullOrBlank()) return EnterChoice(actionId, runs = true)
        if (action in NAMED) return EnterChoice(action, runs = true)
        if (multiline) return EnterChoice()
        return EnterChoice(EditorInfo.IME_ACTION_DONE, runs = true)
    }

    private val NAMED = setOf(
        EditorInfo.IME_ACTION_GO,
        EditorInfo.IME_ACTION_SEARCH,
        EditorInfo.IME_ACTION_SEND,
        EditorInfo.IME_ACTION_NEXT,
        EditorInfo.IME_ACTION_DONE,
        EditorInfo.IME_ACTION_PREVIOUS,
    )
}
