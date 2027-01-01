package com.jossephus.valet.service.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionModeTest {
    private val text = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
    private val privateOptions =
        EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_SEND

    @Test
    fun sensitiveFieldsOverrideOtherFlags() {
        val fields =
            listOf(
                text or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
                text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
                text or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                InputType.TYPE_NULL,
            )
        for (field in fields) {
            assertEquals(SuggestionMode.Off, SuggestionMode.forField(field, 0, true))
            assertEquals(SuggestionMode.Off, SuggestionMode.forField(field, privateOptions, true))
        }
    }

    @Test
    fun personalizationDependsOnTheCurrentFieldAndPreference() {
        assertEquals(
            SuggestionMode.Personalized,
            SuggestionMode.forField(text, EditorInfo.IME_ACTION_SEND, true),
        )
        assertEquals(
            SuggestionMode.DictionaryOnly,
            SuggestionMode.forField(text, privateOptions, true),
        )
        assertEquals(SuggestionMode.Off, SuggestionMode.forField(text, privateOptions, false))
        assertEquals(SuggestionMode.Off, SuggestionMode.forField(text, 0, false))
    }
}
