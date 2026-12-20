package com.fskeyboard.ime.keyboard

import android.text.InputType

/**
 * Which digit pad a field wants, if any.
 * [from] is the only way onto this keyboard. Letter and symbol keys never select it.
 * [kind] picks the right column and the bottom row: phone and date fields get their own
 * symbols. A minus or a decimal point appears only when a number field asks for one.
 */
internal enum class NumberPadKind { NUMBER, PHONE, DATETIME }

internal data class NumberPad(
    val kind: NumberPadKind = NumberPadKind.NUMBER,
    val signed: Boolean = false,
    val decimal: Boolean = false,
) {
    companion object {
        val NONE = NumberPad()

        fun from(inputType: Int): NumberPad? {
            val clazz = inputType and InputType.TYPE_MASK_CLASS
            if (clazz != InputType.TYPE_CLASS_NUMBER &&
                clazz != InputType.TYPE_CLASS_PHONE &&
                clazz != InputType.TYPE_CLASS_DATETIME
            ) {
                return null
            }
            val number = clazz == InputType.TYPE_CLASS_NUMBER
            val kind = when (clazz) {
                InputType.TYPE_CLASS_PHONE -> NumberPadKind.PHONE
                InputType.TYPE_CLASS_DATETIME -> NumberPadKind.DATETIME
                else -> NumberPadKind.NUMBER
            }
            return NumberPad(
                kind = kind,
                signed = number && inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0,
                decimal = number && inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0,
            )
        }
    }
}
