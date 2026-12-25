package com.fskeyboard.ime.settings

import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.widget.CheckBox
import android.widget.ScrollView
import android.widget.Toast
import com.fskeyboard.ime.R
import com.fskeyboard.ime.candidate.LearnedPart
import com.fskeyboard.ime.candidate.clearLearned
import com.fskeyboard.ime.ui.dp

/** Asks what to forget, everything unless told otherwise, and forgets it. */
internal object ClearMemory {
    private class Choice(val part: LearnedPart, val id: Int, val name: Int, val note: Int)

    private val choices = listOf(
        Choice(LearnedPart.WORDS, R.id.clear_words, R.string.clear_words, R.string.clear_words_note),
        Choice(LearnedPart.TYPING, R.id.clear_typing, R.string.clear_typing, R.string.clear_typing_note),
        Choice(LearnedPart.EMOJI, R.id.clear_emoji, R.string.clear_emoji, R.string.clear_emoji_note),
        Choice(LearnedPart.TOUCHES, R.id.clear_touches, R.string.clear_touches, R.string.clear_touches_note),
        Choice(LearnedPart.LOGS, R.id.clear_logs, R.string.clear_logs, R.string.clear_logs_note),
    )

    fun ask(activity: Activity) {
        val chosen = choices.mapTo(LinkedHashSet()) { it.part }
        val side = activity.dp(24)
        val list = SettingsKit.column(activity)
        list.setPadding(side, activity.dp(8), side, 0)
        list.addView(
            SettingsKit.note(activity, activity.getString(R.string.clear_memory_ask)),
            SettingsKit.fullWidth().apply { bottomMargin = activity.dp(8) },
        )
        lateinit var dialog: AlertDialog
        for (choice in choices) {
            val box = CheckBox(activity).apply {
                id = choice.id
                text = SettingsKit.nameAndNote(activity, activity.getString(choice.name), activity.getString(choice.note))
                textSize = SettingsKit.NAME_SP
                setTextColor(activity.getColor(R.color.settings_text))
                minHeight = activity.dp(SettingsKit.ROW_DP)
                setPadding(activity.dp(8), activity.dp(8), 0, activity.dp(8))
                isChecked = true
                setOnCheckedChangeListener { _, on ->
                    if (on) chosen += choice.part else chosen -= choice.part
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = chosen.isNotEmpty()
                }
            }
            list.addView(box, SettingsKit.fullWidth())
        }
        dialog = AlertDialog.Builder(activity)
            .setTitle(R.string.clear_memory_title)
            .setView(ScrollView(activity).apply { addView(list) })
            .setPositiveButton(R.string.log_clear_ok) { _, _ ->
                clearLearned(activity, chosen)
                Toast.makeText(activity, R.string.clear_memory_done, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setTextColor(activity.getColor(R.color.settings_danger))
    }
}
