package com.fskeyboard.ime.settings

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.EditText

/** A focused text field so instrumentation can start [com.fskeyboard.ime.FsKeyboardService]. */
class ImeHostActivity : Activity() {
    lateinit var field: EditText
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        field = EditText(this).apply {
            hint = "ime-host"
            inputType = InputType.TYPE_CLASS_TEXT
            isFocusableInTouchMode = true
        }
        setContentView(field)
        field.requestFocus()
    }
}
