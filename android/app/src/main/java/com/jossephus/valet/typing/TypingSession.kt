package com.jossephus.valet.typing

import android.text.InputType
import android.view.KeyEvent
import com.jossephus.valet.TextSink
import com.jossephus.valet.settings.AmharicLayout
import com.jossephus.valet.settings.KeyboardLanguage

/** The editor calls typing needs on top of [TextSink]; the IME implements it over Android. */
interface TypingEditor : TextSink {
    /** False between fields, when Android has no input connection for the keyboard. */
    val connected: Boolean

    fun selectedText(): CharSequence?

    /** Sends a key down and up, for keys the field handles itself (delete, newline). */
    fun sendKey(keyCode: Int)

    /** The field's IME action (Go, Send…), or null when Enter should insert a newline. */
    fun editorAction(): Int?

    fun performEditorAction(action: Int)

    /** The field's input type, or null when there is no field. */
    fun inputType(): Int?

    fun cursorCapsMode(inputType: Int): Int
}

enum class Shift {
    Off,
    Once,
    Locked,
}

/**
 * Typing state for one keyboard: the Amharic word or syllable being composed, shift and auto-caps.
 *
 * Every action that ends a word (space, enter, punctuation, moving the cursor, switching language)
 * finishes the composition here, so IME handlers can't forget to. Edits go through [editor], which
 * keeps this testable on the JVM.
 *
 * @param clock milliseconds, for telling a double tap on shift from two taps.
 * @param onWordEnding called with the phonetic keystrokes (empty outside a phonetic word) before an
 *   Amharic word is ended by space, enter or punctuation, while the editor still shows it.
 * @param onCompositionFinished called after a composing word or syllable is kept as typed.
 */
class TypingSession(
    private val editor: TypingEditor,
    private val clock: () -> Long,
    private val onWordEnding: (composing: CharSequence) -> Unit,
    private val onCompositionFinished: () -> Unit,
) {
    var language = KeyboardLanguage.English
        private set

    var layout = AmharicLayout.Phonetic
        private set

    var shift = Shift.Off
        private set

    /** Syllable picker: the consonant just tapped, still composing until a form is picked. */
    var pendingSyllable: Char? = null
        private set

    /** Phonetic Amharic: the Latin keystrokes of the word being composed. */
    private val phonetic = StringBuilder()
    private var lastShiftTapAt = 0L

    /** The phonetic keystrokes of the word being composed; empty when none. */
    val composing: CharSequence
        get() = phonetic

    val amharic: Boolean
        get() = language == KeyboardLanguage.Amharic

    val phoneticActive: Boolean
        get() = amharic && layout == AmharicLayout.Phonetic

    val syllablePicker: Boolean
        get() = amharic && layout == AmharicLayout.Syllables

    /** The vowel forms the picker offers for [pendingSyllable]; empty when none is pending. */
    val syllableForms: List<String>
        get() = pendingSyllable?.let(Ethiopic::forms).orEmpty()

    /** A new field: forget the last field's keystrokes without editing the new one. */
    fun clearComposing() {
        phonetic.clear()
    }

    /** Applies the saved language and layout to a new field. */
    fun startField(language: KeyboardLanguage, layout: AmharicLayout) {
        this.language = language
        this.layout = layout
        shift = Shift.Off
        pendingSyllable = null
        updateAutoCaps()
    }

    fun text(text: String) {
        if (!editor.connected) return
        if (phoneticActive && AmharicPhonetic.accepts(text, midWord = phonetic.isNotEmpty())) {
            phonetic.append(text)
            editor.setComposing(AmharicPhonetic.transliterate(phonetic.toString()))
        } else {
            endWord()
            editor.commit(text)
        }
        if (shift == Shift.Once) shift = Shift.Off
        updateAutoCaps()
    }

    fun shift() {
        val now = clock()
        shift =
            when (shift) {
                Shift.Off -> Shift.Once
                Shift.Once -> if (now - lastShiftTapAt < DOUBLE_TAP_MS) Shift.Locked else Shift.Off
                Shift.Locked -> Shift.Off
            }
        lastShiftTapAt = now
    }

    fun space() {
        endWord()
        editor.commit(" ")
        updateAutoCaps()
    }

    fun enter() {
        endWord()
        val action = editor.editorAction()
        if (action != null) editor.performEditorAction(action)
        else editor.sendKey(KeyEvent.KEYCODE_ENTER)
        updateAutoCaps()
    }

    fun backspace() {
        if (!editor.connected) return
        // Backspace inside a phonetic word removes one keystroke: ሻ (sha) → ሽ (sh).
        if (phonetic.isNotEmpty()) {
            phonetic.setLength(phonetic.length - 1)
            editor.setComposing(AmharicPhonetic.transliterate(phonetic.toString()))
            if (phonetic.isEmpty()) editor.finishComposing()
            return
        }
        if (pendingSyllable != null) {
            editor.setComposing("")
            editor.finishComposing()
            pendingSyllable = null
            return
        }
        val selected = editor.selectedText()
        if (!selected.isNullOrEmpty()) editor.commit("") else editor.sendKey(KeyEvent.KEYCODE_DEL)
        updateAutoCaps()
    }

    fun syllableBase(base: Char) {
        finishComposing()
        // Composing, so a form picked next replaces it rather than adding to it.
        editor.setComposing(base.toString())
        pendingSyllable = base
    }

    fun syllableForm(form: String) {
        editor.commit(form)
        pendingSyllable = null
    }

    /** A suggestion replaced the composing word; the editor already has the result. */
    fun suggestionAccepted() {
        phonetic.clear()
        pendingSyllable = null
    }

    /** The cursor moved or the app changed the text; keep a word the cursor left as typed. */
    fun selectionChanged(newSelStart: Int, newSelEnd: Int, candidatesEnd: Int) {
        val composingAmharic = phonetic.isNotEmpty() || pendingSyllable != null
        if (composingAmharic && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd))
            finishComposing()
    }

    /** Switches between English and Amharic and returns the new language, for saving. */
    fun toggleLanguage(): KeyboardLanguage {
        finishComposing()
        language = if (amharic) KeyboardLanguage.English else KeyboardLanguage.Amharic
        shift = Shift.Off
        updateAutoCaps()
        return language
    }

    /** Switches the Amharic layout; picking a layout means wanting to type Amharic now. */
    fun toggleLayout() {
        finishComposing()
        layout =
            when (layout) {
                AmharicLayout.Phonetic -> AmharicLayout.Syllables
                AmharicLayout.Syllables -> AmharicLayout.Phonetic
            }
        language = KeyboardLanguage.Amharic
        shift = Shift.Off
    }

    /** Keeps whatever Amharic is being composed as typed and resets the composing state. */
    fun finishComposing() {
        if (phonetic.isEmpty() && pendingSyllable == null) return
        editor.finishComposing()
        phonetic.clear()
        pendingSyllable = null
        onCompositionFinished()
    }

    private fun endWord() {
        if (amharic) onWordEnding(phonetic)
        finishComposing()
    }

    /** Shift on at the start of a sentence, when the field asks for it. Caps lock is left alone. */
    private fun updateAutoCaps() {
        if (shift == Shift.Locked) return
        // Ge'ez has no case, and phonetic capitals mean other consonants (T ጠ, S ጸ).
        if (amharic) {
            shift = Shift.Off
            return
        }
        val inputType = editor.inputType() ?: return
        if (inputType and CAPS_FLAGS == 0) {
            shift = Shift.Off
            return
        }
        val caps = inputType != 0 && editor.cursorCapsMode(inputType) != 0
        shift = if (caps) Shift.Once else Shift.Off
    }

    private companion object {
        const val CAPS_FLAGS =
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES

        /** Two shift taps closer than this lock caps, as on stock Android keyboards. */
        const val DOUBLE_TAP_MS = 400L
    }
}
