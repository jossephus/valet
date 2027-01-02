package com.jossephus.valet.ui.keyboard

import android.text.InputType

/**
 * What the focused field accepts, from its `inputType`. Digit-only fields (PINs, amounts, OTPs,
 * phone numbers, dates) open on a number pad instead of letters, as Gboard and SwiftKey do.
 */
sealed interface FieldKind {
    data object Text : FieldKind

    /** [signed] and [decimal] come from the field's flags; keys it would reject aren't shown. */
    data class Number(val signed: Boolean = false, val decimal: Boolean = false) : FieldKind

    data object Phone : FieldKind

    data object DateTime : FieldKind

    companion object {
        fun of(inputType: Int): FieldKind =
            when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_NUMBER ->
                    Number(
                        signed = inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0,
                        decimal = inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0,
                    )
                InputType.TYPE_CLASS_PHONE -> Phone
                InputType.TYPE_CLASS_DATETIME -> DateTime
                // TYPE_NULL too: those fields take raw key events, so letters are the safe choice.
                else -> Text
            }
    }
}
