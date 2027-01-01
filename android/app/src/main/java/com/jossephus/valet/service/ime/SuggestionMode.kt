package com.jossephus.valet.service.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

internal enum class SuggestionMode {
    Off,
    DictionaryOnly,
    Personalized;

    companion object {
        fun forField(inputType: Int, imeOptions: Int, enabled: Boolean): SuggestionMode {
            if (!enabled || inputType and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT)
                return Off
            if (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return Off
            when (inputType and InputType.TYPE_MASK_VARIATION) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> return Off
            }
            return if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0)
                DictionaryOnly
            else Personalized
        }
    }
}
