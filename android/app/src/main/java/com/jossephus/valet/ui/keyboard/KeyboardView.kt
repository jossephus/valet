package com.jossephus.valet.ui.keyboard

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.jossephus.valet.clipboard.Clip
import com.jossephus.valet.settings.AmharicLayout
import com.jossephus.valet.settings.KeyboardLanguage
import com.jossephus.valet.ui.theme.ValetTheme

enum class Recording {
    Idle,
    Listening,
    Finishing,
}

/** What the keyboard shows; owned by the IME service. */
data class KeyboardUiState(
    val recording: Recording = Recording.Idle,
    /** One-line status: model loading, errors, permission hints. */
    val status: String? = null,
    val enterLabel: String = "↵",
    val shift: ShiftState = ShiftState.Off,
    val language: KeyboardLanguage = KeyboardLanguage.English,
    val amharicLayout: AmharicLayout = AmharicLayout.Phonetic,
    /** Syllable picker: the consonant just tapped, whose vowel forms the top row offers. */
    val pendingSyllable: Char? = null,
    val feedback: KeyFeedback = KeyFeedback(),
    val clipboardEnabled: Boolean = true,
    /** Clipboard history, newest first. */
    val clips: List<Clip> = emptyList(),
    /** Just copied: offered as "Paste …" in the bar. */
    val freshClip: Clip? = null,
    /** Word suggestions, as the bar's slots (best in the middle); empty hides the bar. */
    val suggestions: List<String> = emptyList(),
    /** What the focused field accepts; digit-only fields open on the number pad. */
    val fieldKind: FieldKind = FieldKind.Text,
    /** Bumped for every newly focused field, so the keyboard reopens on that field's home page. */
    val fieldSession: Int = 0,
) {
    val amharic: Boolean
        get() = language == KeyboardLanguage.Amharic

    val syllablePicker: Boolean
        get() = amharic && amharicLayout == AmharicLayout.Syllables

    /** Where the keyboard opens, and where ?123 leads in a digit-only field. */
    val homePage: KeyboardPage
        get() = if (fieldKind == FieldKind.Text) KeyboardPage.Letters else KeyboardPage.Numbers
}

interface KeyboardActions {
    /** The logo went down: starts dictation, or stops one that is running. */
    fun onTalkPress()

    /** The logo came up; [held] means it was a hold (push-to-talk), not a tap. */
    fun onTalkRelease(held: Boolean)

    /** ✕ while listening: stop and remove what this dictation typed. */
    fun onCancelDictation()

    fun onText(text: String)

    fun onShift()

    fun onSpace()

    fun onBackspace()

    fun onEnter()

    fun onSwitchKeyboard()

    fun onPickKeyboard()

    /** Opens the app on its Settings screen. */
    fun onOpenSettings()

    fun onPasteClip(text: String)

    /** A word from the suggestion bar: replaces the word being typed and adds a space. */
    fun onSuggestion(word: String)

    fun onToggleClipPin(text: String)

    fun onDeleteClip(text: String)

    /** Clears every clip that isn't pinned. */
    fun onClearClips()

    fun onToggleLanguage()

    fun onToggleAmharicLayout()

    /** Syllable picker: a consonant key; types its first form and offers the rest. */
    fun onSyllableBase(base: Char)

    /** Syllable picker: one of the offered forms; replaces the consonant just typed. */
    fun onSyllableForm(form: String)
}

/**
 * QWERTY keyboard with a top bar: status on the left, "Valet menu" and the Valet logo on the right.
 * Tap the logo to dictate Amharic (stops at the end of the sentence), or hold it to talk and let go
 * to stop.
 */
@Composable
fun KeyboardView(state: KeyboardUiState, bottomInsetPx: Int, actions: KeyboardActions) {
    val colors = ValetTheme.colors
    val bottomInset = with(LocalDensity.current) { bottomInsetPx.toDp() }
    var page by
        remember(state.clipboardEnabled, state.fieldSession) { mutableStateOf(state.homePage) }
    // In a digit-only field ?123 goes back to the pad rather than to the symbols.
    val onPage: (KeyboardPage) -> Unit = {
        val toPad = it == KeyboardPage.Symbols && page == KeyboardPage.Letters
        page = if (toPad && state.fieldKind != FieldKind.Text) KeyboardPage.Numbers else it
    }
    CompositionLocalProvider(LocalKeyFeedback provides state.feedback) {
        Column(
            modifier =
                Modifier.fillMaxWidth()
                    .background(colors.background)
                    .padding(bottom = bottomInset)
                    .padding(start = 4.dp, end = 4.dp, bottom = 6.dp)
        ) {
            TopBar(
                state = state,
                menuOpen = page == KeyboardPage.Menu,
                onMenu = {
                    page = if (page == KeyboardPage.Menu) state.homePage else KeyboardPage.Menu
                },
                clipboardOpen = page == KeyboardPage.Clipboard,
                onClipboard = {
                    page =
                        if (page == KeyboardPage.Clipboard) state.homePage
                        else KeyboardPage.Clipboard
                },
                actions = actions,
            )
            // Every page of a layout keeps the same height so the app's layout doesn't jump.
            val height =
                if (state.syllablePicker) PickerRowHeight * 5 + PickerRowGap * 4
                else RowHeight * 4 + RowGap * 3
            Box(Modifier.fillMaxWidth().height(height)) {
                when (page) {
                    KeyboardPage.Letters ->
                        if (state.syllablePicker)
                            SyllableGrid(
                                state.pendingSyllable,
                                state.enterLabel,
                                actions,
                                onPage = onPage,
                            )
                        else
                            KeyGrid(
                                page,
                                state.amharic,
                                state.shift,
                                state.enterLabel,
                                actions,
                                onPage = onPage,
                            )
                    KeyboardPage.Symbols,
                    KeyboardPage.MoreSymbols ->
                        KeyGrid(
                            page,
                            state.amharic,
                            state.shift,
                            state.enterLabel,
                            actions,
                            onPage = onPage,
                        )
                    KeyboardPage.Numbers ->
                        NumberPad(state.fieldKind, state.amharic, state.enterLabel, actions, onPage)
                    KeyboardPage.Emoji ->
                        EmojiPanel(actions, onBack = { page = KeyboardPage.Letters })
                    KeyboardPage.Menu ->
                        MenuPanel(state.amharicLayout, actions, onBack = { page = state.homePage })
                    KeyboardPage.Clipboard ->
                        ClipboardPanel(state.clips, actions, onBack = { page = state.homePage })
                }
            }
        }
    }
}
