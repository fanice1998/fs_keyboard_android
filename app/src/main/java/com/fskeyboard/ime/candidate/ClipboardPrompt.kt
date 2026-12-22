package com.fskeyboard.ime.candidate

import android.app.AlertDialog
import android.view.View
import android.view.WindowManager
import com.fskeyboard.ime.R

/** The "clear the clipboard?" dialog, attached to the window of [host]. */
internal class ClipboardPrompt(private val host: View, private val onClear: () -> Unit) {
    private var dialog: AlertDialog? = null

    fun show() {
        val token = host.windowToken
        if (token == null || dialog?.isShowing == true) return
        val created = AlertDialog.Builder(host.context)
            .setTitle(R.string.clipboard_prompt_title)
            .setMessage(R.string.clipboard_prompt_message)
            .setPositiveButton(R.string.clipboard_clear) { _, _ -> onClear() }
            .setNegativeButton(R.string.clipboard_dismiss, null)
            .create()
        created.setOnDismissListener {
            if (dialog === created) dialog = null
        }
        val window = created.window ?: return
        window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
        window.attributes = window.attributes.apply { this.token = token }
        dialog = created
        try {
            created.show()
        } catch (_: Exception) {
            dialog = null
        }
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}
