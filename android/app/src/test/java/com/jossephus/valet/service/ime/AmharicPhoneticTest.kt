package com.jossephus.valet.service.ime

import com.jossephus.valet.ui.keyboard.Ethiopic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AmharicPhoneticTest {
    private fun t(latin: String) = AmharicPhonetic.transliterate(latin)

    @Test
    fun commonWords() {
        assertEquals("ሰላም", t("selam"))
        assertEquals("አበበ", t("abebe"))
        assertEquals("ኢትዮጵያ", t("ityoPya"))
        assertEquals("አማርኛ", t("amarNa"))
        assertEquals("አማርኛ", t("amarnya"))
        assertEquals("ቤት", t("bEt"))
        assertEquals("ሻይ", t("shay"))
        assertEquals("እንዴት", t("endEt"))
        assertEquals("ጤና", t("TEna"))
        assertEquals("ፀሐይ", t("^SeHey"))
        assertEquals("ጸሀይ", t("tsehey"))
    }

    @Test
    fun allVowelOrders() {
        assertEquals(
            "ለሉሊላሌልሎ",
            listOf("le", "lu", "li", "la", "lE", "l", "lo").joinToString("") { t(it) },
        )
        assertEquals("ሌሌ", t("lie") + t("lee"))
        assertEquals("አኡኢኤእኦ", t("a") + t("u") + t("i") + t("E") + t("e") + t("o"))
    }

    @Test
    fun labializedForms() {
        assertEquals("ሏ", t("lwa"))
        assertEquals("ኳ", t("kwa"))
        assertEquals("ጐ", t("gwe"))
        assertEquals("ቈቊቌ", t("qwe") + t("qwi") + t("qwE"))
        // ሀ has neither, so w starts a new syllable.
        assertEquals("ህዋ", t("hwa"))
        // ለ has only the wa slot.
        assertEquals("ልዌ", t("lwE"))
    }

    @Test
    fun separatorAndIncrementalTyping() {
        assertEquals("ልአ", t("l'a"))
        assertEquals("ስ", t("s"))
        assertEquals("ሽ", t("sh"))
        assertEquals("ሻ", t("sha"))
    }

    @Test
    fun acceptsOnlyWordCharacters() {
        assertTrue(AmharicPhonetic.accepts("k", midWord = false))
        assertTrue(AmharicPhonetic.accepts("'", midWord = true))
        assertFalse(AmharicPhonetic.accepts("'", midWord = false))
        assertFalse(AmharicPhonetic.accepts("1", midWord = true))
        assertFalse(AmharicPhonetic.accepts("።", midWord = true))
    }

    @Test
    fun pickerForms() {
        assertEquals(listOf("ለ", "ሉ", "ሊ", "ላ", "ሌ", "ል", "ሎ", "ሏ"), Ethiopic.forms('ለ'))
        assertEquals(
            listOf("ገ", "ጉ", "ጊ", "ጋ", "ጌ", "ግ", "ጎ", "ጐ", "ጒ", "ጓ", "ጔ", "ጕ"),
            Ethiopic.forms('ገ'),
        )
        assertEquals(7, Ethiopic.forms('ሀ').size)
    }
}
