package com.jossephus.valet.service.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.view.KeyEvent
import android.util.DisplayMetrics
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import android.content.ClipboardManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.jossephus.valet.service.asr.DownloadState
import com.jossephus.valet.service.words.Dictionaries
import com.jossephus.valet.service.words.Lexicon
import com.jossephus.valet.service.words.UserWordsStore
import com.jossephus.valet.service.words.barSlots
import com.jossephus.valet.service.words.trailingWord
import com.jossephus.valet.settings.Settings
import com.jossephus.valet.settings.ValetSettings
import com.jossephus.valet.ui.keyboard.KeyFeedback
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.AsrEvent
import com.jossephus.valet.service.asr.Dictation
import com.jossephus.valet.service.asr.DictationListener
import com.jossephus.valet.service.asr.DictationOptions
import com.jossephus.valet.service.asr.DictationStats
import com.jossephus.valet.ui.keyboard.AmharicLayout
import com.jossephus.valet.ui.keyboard.KeyboardActions
import com.jossephus.valet.ui.keyboard.KeyboardLanguage
import com.jossephus.valet.ui.keyboard.KeyboardUiState
import com.jossephus.valet.ui.keyboard.KeyboardView
import com.jossephus.valet.ui.keyboard.ShiftState
import com.jossephus.valet.MainActivity
import com.jossephus.valet.ui.permission.MicPermissionActivity
import com.jossephus.valet.ui.theme.ValetTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * The Valet keyboard. Hosts a Compose [KeyboardView]: English or Amharic keys
 * (phonetic QWERTY or a syllable picker) plus the Valet logo, which streams
 * mic audio through tinyasr and types the Amharic result into the focused field.
 *
 * InputMethodService isn't a LifecycleOwner, so it provides the owners Compose
 * expects on the window's decor view itself.
 */
class ValetInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner,
    KeyboardActions {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var uiState by mutableStateOf(KeyboardUiState())
    private var bottomInsetPx by mutableIntStateOf(0)
    private var dictation: Dictation? = null
    private var engineStatus: String? = null
    private val composer = DictationComposer(InputConnectionSink())

    /** The current dictation was started by a logo press that hasn't been released yet. */
    private var talkPressPending = false

    /** ✕ was tapped: drop whatever the stopping session still delivers. */
    private var discarding = false
    private var lastShiftTapAt = 0L

    /** Phonetic Amharic: the Latin keystrokes of the word being composed. */
    private val phonetic = StringBuilder()
    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private var settings = Settings()

    private var lexicon: Lexicon? = null
    private val userWordsStore by lazy { UserWordsStore(this) }
    private val userWords by lazy { userWordsStore.load() }

    private val clipStore by lazy { ClipboardStore(this) }
    private val clipHistory by lazy { ClipboardHistory(clipStore.load()) }

    /** When a clip was last pasted from the bar; hides the "Paste" chip until the next copy. */
    private var clipUsedAt = 0L
    private var clipChipExpiry: Job? = null
    private val clipboardManager by lazy { getSystemService(ClipboardManager::class.java) }

    // Android only tells the default keyboard about copies, and only while it's in use.
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        uiState = uiState.copy(
            language = enumPref(PREF_LANGUAGE, KeyboardLanguage.English),
            amharicLayout = ValetSettings.read(this).amharicLayout,
        )
        settings = ValetSettings.read(this)
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        scope.launch {
            AsrEngine.state.collectLatest { state ->
                engineStatus = when (state) {
                    AsrEngine.State.Loading -> "Loading Amharic model…"
                    AsrEngine.State.NeedsModel -> "Voice needs a one-time download"
                    is AsrEngine.State.Failed -> "Model error: ${state.message}"
                    else -> null
                }
                if (dictation == null) uiState = uiState.copy(status = engineStatus)
            }
        }
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            // On some devices (Pixel) the keyboard is laid out behind the
            // navigation bar and its IME back/switch buttons; on others
            // (Samsung) the IME frame already lifts it above the bar. Compose's
            // navigationBars insets read 0 inside an IME either way, so pad by
            // however much of the bar the keyboard view actually overlaps.
            ViewCompat.setOnApplyWindowInsetsListener(decor) { view, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.tappableElement())
                navBarPx = bars.bottom
                inputView?.let(::updateBottomInset)
                ViewCompat.onApplyWindowInsets(view, insets)
            }
        }
        return ComposeView(this).apply {
            inputView = this
            // The view's bottom edge is where its parent puts it, so it doesn't move with our own padding.
            addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> updateBottomInset(view) }
            setContent { ValetTheme { KeyboardView(uiState, bottomInsetPx, this@ValetInputMethodService) } }
        }
    }

    private var navBarPx = 0
    private var inputView: View? = null

    private fun updateBottomInset(view: View) {
        if (view.height == 0) return
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val windowBottom = location[1] + view.height
        val overlap = windowBottom - (screenHeightPx() - navBarPx)
        val inset = overlap.coerceIn(0, navBarPx)
        if (inset != bottomInsetPx) bottomInsetPx = inset
    }

    private fun screenHeightPx(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds.height()
        } else {
            @Suppress("DEPRECATION")
            DisplayMetrics().also { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(it) }.heightPixels
        }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        phonetic.clear()
        // Settings may have changed in the app since the keyboard was last open.
        settings = ValetSettings.read(this)
        uiState = uiState.copy(
            enterLabel = enterLabel(info),
            shift = ShiftState.Off,
            pendingSyllable = null,
            amharicLayout = settings.amharicLayout,
            feedback = KeyFeedback(vibrate = settings.vibrate, sound = settings.sound, bubble = settings.keyBubble),
        )
        // Turning the history off in Settings forgets it, pinned clips too.
        if (!settings.clipboard && clipHistory.clips.isNotEmpty()) {
            clipHistory.clearAll()
            clipStore.clear()
        }
        if (settings.suggestions) prepareWords()
        refreshSuggestions()
        // A copy made while another keyboard was up, or before this one opened.
        captureClipboard()
        publishClips()
        updateAutoCaps()
        // Warm the model while the user decides what to say.
        scope.launch { runCatching { AsrEngine.ensureLoaded(this@ValetInputMethodService) } }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        dictation?.stop()
        finishAmharicComposing()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        dictation?.stop()
        scope.cancel()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
        super.onDestroy()
    }

    // ---- KeyboardActions ----

    override fun onTalkPress() {
        val current = dictation
        if (current != null) {
            current.stop()
            talkPressPending = false
            uiState = uiState.copy(stopping = true)
            return
        }
        if (AsrEngine.state.value == AsrEngine.State.NeedsModel) {
            // Typing works without it; only dictation waits for the download, which lives in the app.
            onOpenApp()
            uiState = uiState.copy(status = "Download the voice model in Valet, then tap again")
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            // An IME has no Activity to request permissions from.
            startActivity(Intent(this, MicPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            uiState = uiState.copy(status = "Allow microphone access, then tap Valet again")
            return
        }
        startDictation()
        talkPressPending = true
    }

    override fun onTalkRelease(held: Boolean) {
        if (!talkPressPending) return
        talkPressPending = false
        val current = dictation ?: return
        // Holding is push-to-talk: letting go ends it. A tap keeps listening
        // until the sentence ends (or the next tap).
        if (held) {
            current.stop()
            uiState = uiState.copy(stopping = true)
        } else {
            current.stopOnEndOfUtterance = settings.stopOnTap
        }
    }

    /** The user moved the cursor away from the word being composed: keep it as typed. */
    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        val composingAmharic = phonetic.isNotEmpty() || uiState.pendingSyllable != null
        if (composingAmharic && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) finishAmharicComposing()
        // The user moved the cursor (or the app changed the text): the bar may be stale.
        if (phonetic.isEmpty()) refreshSuggestions()
    }

    override fun onCancelDictation() {
        val current = dictation ?: return
        discarding = true
        talkPressPending = false
        currentInputConnection?.let { ic ->
            ic.beginBatchEdit()
            composer.discard()
            ic.endBatchEdit()
        }
        current.stop()
        uiState = uiState.copy(stopping = true)
    }

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return
        if (phoneticActive() && AmharicPhonetic.accepts(text, midWord = phonetic.isNotEmpty())) {
            phonetic.append(text)
            ic.setComposingText(AmharicPhonetic.transliterate(phonetic.toString()), 1)
        } else {
            learnWordBeforeCursor()
            finishAmharicComposing()
            ic.commitText(text, 1)
        }
        refreshSuggestions()
        if (uiState.shift == ShiftState.Once) uiState = uiState.copy(shift = ShiftState.Off)
        updateAutoCaps()
    }

    override fun onShift() {
        val now = SystemClock.uptimeMillis()
        val next = when (uiState.shift) {
            ShiftState.Off -> ShiftState.Once
            ShiftState.Once -> if (now - lastShiftTapAt < DOUBLE_TAP_MS) ShiftState.Locked else ShiftState.Off
            ShiftState.Locked -> ShiftState.Off
        }
        lastShiftTapAt = now
        uiState = uiState.copy(shift = next)
    }

    override fun onOpenApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onOpenSettings() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    override fun onPasteClip(text: String) {
        finishAmharicComposing()
        currentInputConnection?.commitText(text, 1)
        clipUsedAt = System.currentTimeMillis()
        publishClips()
    }

    override fun onToggleClipPin(text: String) {
        clipHistory.togglePin(text)
        saveClips()
    }

    override fun onDeleteClip(text: String) {
        clipHistory.delete(text)
        saveClips()
    }

    override fun onClearClips() {
        clipHistory.clearUnpinned()
        saveClips()
    }

    /** Reads the system clipboard into the history, unless it's off or the app marked the text sensitive. */
    private fun captureClipboard() {
        if (!settings.clipboard) return
        val clip = runCatching { clipboardManager?.primaryClip }.getOrNull() ?: return
        // Password managers and banking apps set this (ClipDescription.EXTRA_IS_SENSITIVE, API 33).
        if (clip.description?.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true) return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(this)?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_CLIP_CHARS) return
        // Seeing the same clip again on reopen isn't a new copy; keep its time so the chip doesn't come back.
        if (clipHistory.clips.firstOrNull()?.text == text) return
        clipHistory.add(text, System.currentTimeMillis())
        saveClips()
    }

    private fun saveClips() {
        clipStore.save(clipHistory.clips)
        publishClips()
    }

    private fun publishClips() {
        val now = System.currentTimeMillis()
        clipHistory.prune(now)
        val fresh = if (settings.clipboard) clipHistory.fresh(now, clipUsedAt) else null
        uiState = uiState.copy(clips = clipHistory.clips, freshClip = fresh, clipboardEnabled = settings.clipboard)
        clipChipExpiry?.cancel()
        if (fresh != null) {
            clipChipExpiry = scope.launch {
                delay(ClipboardHistory.FRESH_MS - (now - fresh.at))
                publishClips()
            }
        }
    }

    override fun onToggleLanguage() {
        finishAmharicComposing()
        val next = if (uiState.amharic) KeyboardLanguage.English else KeyboardLanguage.Amharic
        prefs.edit().putString(PREF_LANGUAGE, next.name).apply()
        uiState = uiState.copy(language = next, shift = ShiftState.Off)
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onToggleAmharicLayout() {
        finishAmharicComposing()
        val next = when (uiState.amharicLayout) {
            AmharicLayout.Phonetic -> AmharicLayout.Syllables
            AmharicLayout.Syllables -> AmharicLayout.Phonetic
        }
        ValetSettings.update(this) { it.copy(amharicLayout = next) }
        settings = settings.copy(amharicLayout = next)
        // Picking a layout means wanting to type Amharic now.
        prefs.edit().putString(PREF_LANGUAGE, KeyboardLanguage.Amharic.name).apply()
        uiState = uiState.copy(amharicLayout = next, language = KeyboardLanguage.Amharic, shift = ShiftState.Off)
    }

    override fun onSyllableBase(base: Char) {
        finishAmharicComposing()
        // Composing, so a form picked next replaces it rather than adding to it.
        currentInputConnection?.setComposingText(base.toString(), 1)
        uiState = uiState.copy(pendingSyllable = base)
    }

    override fun onSyllableForm(form: String) {
        currentInputConnection?.commitText(form, 1)
        uiState = uiState.copy(pendingSyllable = null)
        refreshSuggestions()
    }

    override fun onSpace() {
        learnWordBeforeCursor()
        finishAmharicComposing()
        currentInputConnection?.commitText(" ", 1)
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onSuggestion(word: String) {
        val ic = currentInputConnection ?: return
        val typed = typedWord()
        when {
            // The phonetic word is still composing: replace it in place.
            phonetic.isNotEmpty() -> {
                ic.setComposingText(word, 1)
                ic.finishComposingText()
                phonetic.clear()
            }
            else -> {
                if (uiState.pendingSyllable != null) {
                    ic.setComposingText("", 1)
                    ic.finishComposingText()
                    uiState = uiState.copy(pendingSyllable = null)
                }
                // Picker words are committed letter by letter; swap the whole word.
                val committed = trailingWord(ic.getTextBeforeCursor(MAX_WORD, 0) ?: "")
                if (typed.isNotEmpty() && committed.isNotEmpty()) ic.deleteSurroundingText(committed.length, 0)
                ic.commitText(word, 1)
            }
        }
        ic.commitText(" ", 1)
        userWords.learn(word)
        userWordsStore.save(userWords)
        refreshSuggestions()
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        // Backspace inside a phonetic word removes one keystroke: ሻ (sha) → ሽ (sh).
        if (phonetic.isNotEmpty()) {
            phonetic.setLength(phonetic.length - 1)
            ic.setComposingText(AmharicPhonetic.transliterate(phonetic.toString()), 1)
            if (phonetic.isEmpty()) ic.finishComposingText()
            refreshSuggestions()
            return
        }
        if (uiState.pendingSyllable != null) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
            uiState = uiState.copy(pendingSyllable = null)
            return
        }
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) ic.commitText("", 1) else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onEnter() {
        learnWordBeforeCursor()
        finishAmharicComposing()
        val info = currentInputEditorInfo
        val action = info?.let { editorAction(it) }
        if (action != null) currentInputConnection?.performEditorAction(action) else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        updateAutoCaps()
    }

    override fun onSwitchKeyboard() {
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToNextInputMethod(false)
        } else {
            @Suppress("DEPRECATION")
            inputMethodManager().switchToNextInputMethod(window.window?.attributes?.token, false)
        }
        if (!switched) onPickKeyboard()
    }

    override fun onPickKeyboard() {
        inputMethodManager().showInputMethodPicker()
    }

    // ---- Dictation ----

    private fun startDictation() {
        finishAmharicComposing()
        discarding = false
        composer.begin()
        uiState = uiState.copy(listening = true, stopping = false, status = engineStatus ?: "Listening…")
        // Off until the press turns out to be a tap; see onTalkRelease.
        val options = DictationOptions(stopOnEndOfUtterance = false)
        dictation = AsrEngine.startDictation(this, scope, options, object : DictationListener {
            override fun onStarted() {
                uiState = uiState.copy(status = "ያዳምጣል… / Listening…")
            }

            override fun onEvents(events: List<AsrEvent>, stats: DictationStats) {
                if (discarding) return
                composer.apply(events)
                if (!uiState.stopping) {
                    uiState = uiState.copy(status = "Listening… %.0f× realtime".format(stats.speedup))
                }
            }

            override fun onFinished(error: String?) {
                if (discarding) composer.discard() else composer.end()
                discarding = false
                dictation = null
                uiState = uiState.copy(listening = false, stopping = false, status = error ?: engineStatus)
            }
        })
    }

    /** Shift on at the start of a sentence, when the field asks for it. Caps lock is left alone. */
    private fun updateAutoCaps() {
        if (uiState.shift == ShiftState.Locked) return
        // Ge'ez has no case, and phonetic capitals mean other consonants (T ጠ, S ጸ).
        if (uiState.amharic) {
            if (uiState.shift != ShiftState.Off) uiState = uiState.copy(shift = ShiftState.Off)
            return
        }
        val info = currentInputEditorInfo ?: return
        val caps = info.inputType != 0 && (currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0) != 0
        uiState = uiState.copy(shift = if (caps) ShiftState.Once else ShiftState.Off)
    }

    private fun phoneticActive() = uiState.amharic && uiState.amharicLayout == AmharicLayout.Phonetic

    /** Loads the word list if it's on the phone, or fetches it (0.9 MB) if not. */
    private fun prepareWords() {
        if (lexicon != null) return
        scope.launch {
            lexicon = Dictionaries.lexicon(this@ValetInputMethodService)
            if (lexicon == null) {
                Dictionaries.refresh(this@ValetInputMethodService)
                if (Dictionaries.state.value == DownloadState.Missing) Dictionaries.download(this@ValetInputMethodService)
            }
            refreshSuggestions()
        }
    }

    /** The Amharic word being typed: the composing phonetic word, or the letters before the cursor. */
    private fun typedWord(): String {
        if (phonetic.isNotEmpty()) return AmharicPhonetic.transliterate(phonetic.toString())
        // A finished phonetic word stays finished; only the picker edits committed letters.
        if (phoneticActive()) return ""
        return trailingWord(currentInputConnection?.getTextBeforeCursor(MAX_WORD, 0) ?: "")
    }

    /** Recomputes the bar after anything that changes the text around the cursor. */
    private fun refreshSuggestions() {
        val words = lexicon
        if (words == null || !settings.suggestions || !uiState.amharic || dictation != null) {
            if (uiState.suggestions.isNotEmpty()) uiState = uiState.copy(suggestions = emptyList())
            return
        }
        val typed = typedWord()
        val before = currentInputConnection?.getTextBeforeCursor(MAX_WORD * 2, 0)?.toString().orEmpty()
        // The word before this one: the composing word isn't in `before` yet; a picker word is.
        val head = if (phonetic.isNotEmpty() || typed.isEmpty()) before else before.dropLast(typed.length)
        val previous = trailingWord(head.trimEnd()).takeIf { it.isNotEmpty() && head.endsWith(" ") }
        // Right after a non-space (punctuation, a Latin word) there's nothing to go on.
        val ranked = if (typed.isEmpty() && !before.endsWith(" ")) emptyList() else words.suggest(typed, previous, userWords)
        uiState = uiState.copy(suggestions = barSlots(typed, ranked))
    }

    /** Counts the word just finished (by space, Enter or punctuation) as one this user writes. */
    private fun learnWordBeforeCursor() {
        if (!settings.suggestions || !uiState.amharic) return
        val word = typedWord().ifEmpty { trailingWord(currentInputConnection?.getTextBeforeCursor(MAX_WORD, 0) ?: "") }
        if (word.isEmpty()) return
        userWords.learn(word)
        userWordsStore.save(userWords)
    }

    /** Keeps whatever Amharic is being composed as typed and resets the composing state. */
    private fun finishAmharicComposing() {
        if (phonetic.isEmpty() && uiState.pendingSyllable == null) return
        currentInputConnection?.finishComposingText()
        phonetic.clear()
        uiState = uiState.copy(pendingSyllable = null)
    }

    private inline fun <reified T : Enum<T>> enumPref(key: String, default: T): T =
        prefs.getString(key, null)?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: default

    private fun inputMethodManager() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun editorAction(info: EditorInfo): Int? {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        return action.takeIf { it != EditorInfo.IME_ACTION_NONE && it != EditorInfo.IME_ACTION_UNSPECIFIED }
    }

    private fun enterLabel(info: EditorInfo): String =
        when (editorAction(info)) {
            EditorInfo.IME_ACTION_GO -> "Go"
            EditorInfo.IME_ACTION_SEARCH -> "🔍"
            EditorInfo.IME_ACTION_SEND -> "➤"
            EditorInfo.IME_ACTION_NEXT -> "→"
            EditorInfo.IME_ACTION_DONE -> "✓"
            else -> "↵"
        }

    private companion object {
        const val DOUBLE_TAP_MS = 400L
        const val PREFS = ValetSettings.PREFS
        const val PREF_LANGUAGE = "language"
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

        /** Longest Amharic word worth looking back for. */
        const val MAX_WORD = 32

        /** Bigger clips (a pasted document) aren't worth a card. */
        const val MAX_CLIP_CHARS = 5_000
    }

    private inner class InputConnectionSink : TextSink {
        override fun textBeforeCursor(length: Int): CharSequence? = currentInputConnection?.getTextBeforeCursor(length, 0)

        override fun setComposing(text: String) {
            currentInputConnection?.setComposingText(text, 1)
        }

        override fun commit(text: String) {
            currentInputConnection?.commitText(text, 1)
        }

        override fun finishComposing() {
            currentInputConnection?.finishComposingText()
        }

        override fun deleteBeforeCursor(length: Int) {
            currentInputConnection?.deleteSurroundingText(length, 0)
        }

        override fun batch(block: () -> Unit) {
            val ic = currentInputConnection ?: return block()
            ic.beginBatchEdit()
            try {
                block()
            } finally {
                ic.endBatchEdit()
            }
        }
    }
}
