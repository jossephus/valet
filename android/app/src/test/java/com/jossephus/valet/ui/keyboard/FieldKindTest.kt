package com.jossephus.valet.ui.keyboard

import android.text.InputType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FieldKindTest {
    @Test
    fun digitOnlyClassesGetThePad() {
        assertEquals(FieldKind.Number(), FieldKind.of(InputType.TYPE_CLASS_NUMBER))
        // A numeric PIN is still a number field; the variation only hides what's typed.
        assertEquals(
            FieldKind.Number(),
            FieldKind.of(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD),
        )
        assertEquals(
            FieldKind.Number(signed = true, decimal = true),
            FieldKind.of(
                InputType.TYPE_CLASS_NUMBER or
                    InputType.TYPE_NUMBER_FLAG_SIGNED or
                    InputType.TYPE_NUMBER_FLAG_DECIMAL
            ),
        )
        assertEquals(FieldKind.Phone, FieldKind.of(InputType.TYPE_CLASS_PHONE))
        assertEquals(
            FieldKind.DateTime,
            FieldKind.of(InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME),
        )
    }

    @Test
    fun everythingElseGetsLetters() {
        val fields =
            listOf(
                InputType.TYPE_NULL,
                InputType.TYPE_CLASS_TEXT,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            )
        for (field in fields) assertEquals(FieldKind.Text, FieldKind.of(field))
    }

    @Test
    fun padShowsOnlyKeysTheFieldAccepts() {
        assertEquals(Pair(null, null), Layouts.numberPadSides(FieldKind.Number()))
        val (sign, point) = Layouts.numberPadSides(FieldKind.Number(signed = true, decimal = true))
        assertEquals("-", sign?.label)
        assertEquals(".", point?.label)
        assertEquals("+", Layouts.zero(FieldKind.Phone).hint)
        assertNull(Layouts.zero(FieldKind.Number()).hint)
    }
}
