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
import com.jossephus.valet.settings.AmharicLayout
import com.jossephus.valet.settings.KeyboardLanguage
import com.jossephus.valet.ui.theme.ValetTheme

/** One clipboard entry as the keyboard shows it; [at] is when it was copied, in epoch ms. */
data class ClipItem(val text: String, val at: Long, val pinned: Boolean)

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
    /** Syllable picker: the vowel forms of the consonant just tapped, for the top row. */
    val syllableForms: List<String> = emptyList(),
    val feedback: KeyFeedback = KeyFeedback(),
    val clipboardEnabled: Boolean = true,
    /** Clipboard history, newest first. */
    val clips: List<ClipItem> = emptyList(),
    /** Just copied: offered as "Paste …" in the bar. */
    val freshClipText: String? = null,
    /** Word suggestions, as the bar's slots (best in the middle); empty hides the bar. */
    val suggestions: List<String> = emptyList(),
) {
    val amharic: Boolean
        get() = language == KeyboardLanguage.Amharic

    val syllablePicker: Boolean
        get() = amharic && amharicLayout == AmharicLayout.Syllables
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
    var page by remember(state.clipboardEnabled) { mutableStateOf(KeyboardPage.Letters) }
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
                    page =
                        if (page == KeyboardPage.Menu) KeyboardPage.Letters else KeyboardPage.Menu
                },
                clipboardOpen = page == KeyboardPage.Clipboard,
                onClipboard = {
                    page =
                        if (page == KeyboardPage.Clipboard) KeyboardPage.Letters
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
                                state.syllableForms,
                                state.enterLabel,
                                actions,
                                onPage = { page = it },
                            )
                        else
                            KeyGrid(
                                page,
                                state.amharic,
                                state.shift,
                                state.enterLabel,
                                actions,
                                onPage = { page = it },
                            )
                    KeyboardPage.Symbols,
                    KeyboardPage.MoreSymbols ->
                        KeyGrid(
                            page,
                            state.amharic,
                            state.shift,
                            state.enterLabel,
                            actions,
                            onPage = { page = it },
                        )
                    KeyboardPage.Emoji ->
                        EmojiPanel(actions, onBack = { page = KeyboardPage.Letters })
                    KeyboardPage.Menu ->
                        MenuPanel(
                            state.amharicLayout,
                            actions,
                            onBack = { page = KeyboardPage.Letters },
                        )
                    KeyboardPage.Clipboard ->
                        ClipboardPanel(
                            state.clips,
                            actions,
                            onBack = { page = KeyboardPage.Letters },
                        )
                }
            }
        }
    }
}
