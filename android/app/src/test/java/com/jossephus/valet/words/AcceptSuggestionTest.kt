package com.jossephus.valet.words

import com.jossephus.valet.FakeEditor
import org.junit.Assert.assertEquals
import org.junit.Test

class AcceptSuggestionTest {
    @Test
    fun phoneticPickReplacesOnlyTheComposingRegion() {
        val editor = FakeEditor("ሰላም ").apply { region = "እን" }
        editor.acceptSuggestion("እንዴት", picker = false, pendingSyllable = false)
        assertEquals("ሰላም እንዴት ", editor.visible)
        assertEquals("", editor.region)
    }

    @Test
    fun pickerReplacesCommittedPrefixAndPendingSyllable() {
        val editor = FakeEditor("ሰላም እን").apply { region = "ደ" }
        editor.acceptSuggestion("እንዴት", picker = true, pendingSyllable = true)
        assertEquals("ሰላም እንዴት ", editor.visible)
    }

    @Test
    fun nextWordPreservesPreviousWord() {
        val editor = FakeEditor("ሰላም ")
        editor.acceptSuggestion("እንዴት", picker = true, pendingSyllable = false)
        assertEquals("ሰላም እንዴት ", editor.visible)
    }
}
