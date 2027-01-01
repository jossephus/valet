package com.jossephus.valet.typing

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import com.jossephus.valet.settings.AmharicLayout
import com.jossephus.valet.settings.KeyboardLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** An editor with committed text, a composing region at the cursor and an optional selection. */
private class FakeTypingEditor : TypingEditor {
    var text = ""
    var region = ""
    var selection = ""
    override var connected = true
    var inputType: Int? = InputType.TYPE_CLASS_TEXT
    var capsMode = 0
    var action: Int? = null
    val keys = mutableListOf<Int>()
    val actions = mutableListOf<Int>()
    val visible
        get() = text + region

    override fun textBeforeCursor(length: Int) = text.takeLast(length)

    override fun setComposing(text: String) {
        region = text
    }

    override fun commit(text: String) {
        selection = ""
        this.text += text
        region = ""
    }

    override fun finishComposing() = commit(region)

    override fun deleteBeforeCursor(length: Int) {
        text = text.dropLast(length)
    }

    override fun batch(block: () -> Unit) = block()

    override fun selectedText() = selection

    override fun sendKey(keyCode: Int) {
        keys += keyCode
        if (keyCode == KeyEvent.KEYCODE_DEL) text = text.dropLast(1)
    }

    override fun editorAction() = action

    override fun performEditorAction(action: Int) {
        actions += action
    }

    override fun inputType() = inputType

    override fun cursorCapsMode(inputType: Int) = capsMode
}

class TypingSessionTest {
    private val editor = FakeTypingEditor()
    private var now = 10_000L
    private val endedWords = mutableListOf<String>()
    private var finishedCompositions = 0
    private val session =
        TypingSession(
            editor,
            clock = { now },
            onWordEnding = { endedWords += it.toString() },
            onCompositionFinished = { finishedCompositions++ },
        )

    private fun amharic(layout: AmharicLayout = AmharicLayout.Phonetic) =
        session.startField(KeyboardLanguage.Amharic, layout)

    private fun type(latin: String) = latin.forEach { session.text(it.toString()) }

    @Test
    fun phoneticKeystrokesComposeUntilSpace() {
        amharic()
        type("selam")
        assertEquals("", editor.text)
        assertEquals("ሰላም", editor.region)
        assertEquals("selam", session.composing.toString())

        session.space()
        assertEquals("ሰላም ", editor.visible)
        assertEquals("", editor.region)
        assertEquals("", session.composing.toString())
        assertEquals(listOf("selam"), endedWords)
        assertEquals(1, finishedCompositions)
    }

    @Test
    fun laterKeystrokesChangeEarlierSyllables() {
        amharic()
        type("s")
        assertEquals("ስ", editor.region)
        type("h")
        assertEquals("ሽ", editor.region)
        type("a")
        assertEquals("ሻ", editor.region)
    }

    @Test
    fun punctuationEndsThePhoneticWord() {
        amharic()
        type("selam")
        session.text("!")
        assertEquals("ሰላም!", editor.visible)
        assertEquals("", editor.region)
        assertEquals(listOf("selam"), endedWords)
    }

    @Test
    fun backspaceInsidePhoneticWordRemovesOneKeystroke() {
        amharic()
        type("sha")
        session.backspace()
        assertEquals("ሽ", editor.region)
        session.backspace()
        assertEquals("ስ", editor.region)
        session.backspace()
        assertEquals("", editor.visible)
        assertEquals("", session.composing.toString())
        assertTrue(editor.keys.isEmpty())
    }

    @Test
    fun backspaceOutsideAWordDeletesOrClearsTheSelection() {
        editor.text = "abc"
        session.backspace()
        assertEquals("ab", editor.text)
        assertEquals(listOf(KeyEvent.KEYCODE_DEL), editor.keys)

        editor.selection = "b"
        session.backspace()
        assertEquals(1, editor.keys.size)
        assertEquals("", editor.selection)
    }

    @Test
    fun syllablePickerComposesBaseThenCommitsForm() {
        amharic(AmharicLayout.Syllables)
        session.syllableBase('ለ')
        assertEquals("ለ", editor.region)
        assertEquals('ለ', session.pendingSyllable)
        assertEquals(listOf("ለ", "ሉ", "ሊ", "ላ", "ሌ", "ል", "ሎ", "ሏ"), session.syllableForms)

        session.syllableForm("ላ")
        assertEquals("ላ", editor.visible)
        assertEquals("", editor.region)
        assertNull(session.pendingSyllable)
        assertEquals(emptyList<String>(), session.syllableForms)
    }

    @Test
    fun aSecondBaseKeepsTheFirstAsTyped() {
        amharic(AmharicLayout.Syllables)
        session.syllableBase('ለ')
        session.syllableBase('መ')
        assertEquals("ለ", editor.text)
        assertEquals("መ", editor.region)
        assertEquals('መ', session.pendingSyllable)
    }

    @Test
    fun backspaceDropsThePendingSyllable() {
        amharic(AmharicLayout.Syllables)
        editor.text = "ሰ"
        session.syllableBase('ለ')
        session.backspace()
        assertEquals("ሰ", editor.visible)
        assertNull(session.pendingSyllable)
        assertTrue(editor.keys.isEmpty())
    }

    @Test
    fun movingTheCursorAwayKeepsTheWordAsTyped() {
        amharic()
        type("selam")
        session.selectionChanged(newSelStart = 4, newSelEnd = 4, candidatesEnd = 4)
        assertEquals("ሰላም", editor.region)

        session.selectionChanged(newSelStart = 1, newSelEnd = 1, candidatesEnd = 4)
        assertEquals("ሰላም", editor.text)
        assertEquals("", editor.region)
        assertEquals("", session.composing.toString())
        assertEquals(1, finishedCompositions)
        assertTrue("moving the cursor doesn't learn the word", endedWords.isEmpty())
    }

    @Test
    fun acceptingASuggestionForgetsTheComposition() {
        amharic(AmharicLayout.Syllables)
        session.syllableBase('ለ')
        session.suggestionAccepted()
        assertNull(session.pendingSyllable)
        assertEquals("", session.composing.toString())
    }

    @Test
    fun autoCapsFollowsTheField() {
        editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        editor.capsMode = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        session.startField(KeyboardLanguage.English, AmharicLayout.Phonetic)
        assertEquals(Shift.Once, session.shift)

        editor.capsMode = 0
        session.text("H")
        assertEquals(Shift.Off, session.shift)
    }

    @Test
    fun noAutoCapsWithoutCapsFlagsOrInAmharic() {
        editor.capsMode = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        session.startField(KeyboardLanguage.English, AmharicLayout.Phonetic)
        assertEquals(Shift.Off, session.shift)

        editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        amharic()
        assertEquals(Shift.Off, session.shift)
    }

    @Test
    fun shiftOnceAppliesToOneLetter() {
        session.shift()
        assertEquals(Shift.Once, session.shift)
        session.text("A")
        assertEquals(Shift.Off, session.shift)
    }

    @Test
    fun doubleTapLocksShiftAndLockSurvivesTyping() {
        editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        session.shift()
        now += 399
        session.shift()
        assertEquals(Shift.Locked, session.shift)

        session.text("A")
        session.space()
        assertEquals(Shift.Locked, session.shift)
        session.shift()
        assertEquals(Shift.Off, session.shift)
    }

    @Test
    fun slowSecondTapTurnsShiftOff() {
        session.shift()
        now += 400
        session.shift()
        assertEquals(Shift.Off, session.shift)
    }

    @Test
    fun togglingLanguageKeepsTheWordAndResetsShift() {
        amharic()
        type("selam")
        assertEquals(KeyboardLanguage.English, session.toggleLanguage())
        assertEquals("ሰላም", editor.visible)
        assertEquals("", editor.region)
        assertEquals(KeyboardLanguage.English, session.language)
        assertEquals(Shift.Off, session.shift)
        assertTrue(endedWords.isEmpty())
    }

    @Test
    fun switchingLayoutMeansTypingAmharic() {
        session.startField(KeyboardLanguage.English, AmharicLayout.Phonetic)
        session.toggleLayout()
        assertEquals(KeyboardLanguage.Amharic, session.language)
        assertEquals(AmharicLayout.Syllables, session.layout)
        assertTrue(session.syllablePicker)
    }

    @Test
    fun englishWordsAreNotReportedAsEnding() {
        type("hi")
        session.space()
        assertEquals("hi ", editor.text)
        assertTrue(endedWords.isEmpty())
    }

    @Test
    fun enterRunsTheFieldActionOrSendsAKey() {
        session.enter()
        assertEquals(listOf(KeyEvent.KEYCODE_ENTER), editor.keys)

        editor.action = EditorInfo.IME_ACTION_SEND
        session.enter()
        assertEquals(listOf(EditorInfo.IME_ACTION_SEND), editor.actions)
    }

    @Test
    fun withoutAConnectionTextAndBackspaceDoNothing() {
        amharic()
        editor.connected = false
        type("s")
        session.backspace()
        assertEquals("", editor.visible)
        assertEquals("", session.composing.toString())
    }

    @Test
    fun newFieldDropsKeystrokesWithoutTouchingText() {
        amharic()
        type("se")
        session.clearComposing()
        type("l")
        assertEquals("ል", editor.region)
    }
}
