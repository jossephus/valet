package com.jossephus.valet.service.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.collectAsState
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
import com.jossephus.valet.MainActivity
import com.jossephus.valet.clipboard.KeyboardClipboard
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.AsrModels
import com.jossephus.valet.service.asr.Dictation
import com.jossephus.valet.settings.AmharicLayout
import com.jossephus.valet.settings.KeyboardLanguage
import com.jossephus.valet.settings.ValetSettings
import com.jossephus.valet.ui.keyboard.FieldKind
import com.jossephus.valet.ui.keyboard.KeyFeedback
import com.jossephus.valet.ui.keyboard.KeyboardActions
import com.jossephus.valet.ui.keyboard.KeyboardUiState
import com.jossephus.valet.ui.keyboard.KeyboardView
import com.jossephus.valet.ui.keyboard.Recording
import com.jossephus.valet.ui.keyboard.ShiftState
import com.jossephus.valet.ui.permission.MicPermissionActivity
import com.jossephus.valet.ui.theme.ValetTheme
import com.jossephus.valet.words.SuggestionMode
import com.jossephus.valet.words.Suggestions
import com.jossephus.valet.words.acceptSuggestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * InputMethodService isn't a LifecycleOwner, so it provides the owners Compose expects on the
 * window's decor view itself.
 */
class ValetInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner,
    KeyboardActions {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override val viewModelStore = ViewModelStore()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var preferences: Job
    private var startField: Job? = null
    private var uiState by mutableStateOf(KeyboardUiState())
    private var bottomInsetPx by mutableIntStateOf(0)
    private var dictation: Dictation? = null
    private var engineStatus: String? = null
    private val editor = Editor { currentInputConnection }
    private val composer = DictationComposer(editor)

    /** The current dictation was started by a logo press that hasn't been released yet. */
    private var talkPressPending = false

    private var lastShiftTapAt = 0L

    /** Phonetic Amharic: the Latin keystrokes of the word being composed. */
    private val phonetic = StringBuilder()
    private val settings
        get() = ValetSettings.state.value

    private val suggestions by lazy {
        Suggestions(applicationContext, editor, AmharicPhonetic::transliterate)
    }
    private val clipboard by lazy {
        KeyboardClipboard(this, scope) { clips, fresh, enabled ->
            uiState = uiState.copy(clips = clips, freshClip = fresh, clipboardEnabled = enabled)
        }
    }

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        preferences = scope.launch { ValetSettings.preload(applicationContext) }
        clipboard.start()
        scope.launch {
            AsrEngine.state.collectLatest { state ->
                engineStatus =
                    when (state) {
                        AsrEngine.State.Loading ->
                            "Loading ${AsrModels.selected(this@ValetInputMethodService).languageName} model…"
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
                val bars =
                    insets.getInsets(
                        WindowInsetsCompat.Type.navigationBars() or
                            WindowInsetsCompat.Type.tappableElement()
                    )
                navBarPx = bars.bottom
                inputView?.let(::updateBottomInset)
                ViewCompat.onApplyWindowInsets(view, insets)
            }
        }
        return ComposeView(this).apply {
            inputView = this
            // The view's bottom edge is where its parent puts it, so it doesn't move with our own
            // padding.
            addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ -> updateBottomInset(view) }
            setContent {
                val settings by ValetSettings.state.collectAsState()
                ValetTheme(settings.theme) {
                    KeyboardView(uiState, bottomInsetPx, this@ValetInputMethodService)
                }
            }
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
            DisplayMetrics()
                .also {
                    (getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                        .defaultDisplay
                        .getRealMetrics(it)
                }
                .heightPixels
        }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        phonetic.clear()
        startField?.cancel()
        startField =
            scope.launch {
                preferences.join()
                applyFieldSettings(info, restarting)
            }
        // Warm the model while the user decides what to say.
        scope.launch { runCatching { AsrEngine.ensureLoaded(this@ValetInputMethodService) } }
    }

    private fun applyFieldSettings(info: EditorInfo, restarting: Boolean) {
        uiState =
            uiState.copy(
                fieldKind = FieldKind.of(info.inputType),
                // A restart is the same field (the app reset its text, say): keep the page the
                // user is on.
                fieldSession = if (restarting) uiState.fieldSession else uiState.fieldSession + 1,
                language = settings.language,
                enterLabel = info.enterLabel(),
                shift = ShiftState.Off,
                pendingSyllable = null,
                amharicLayout = settings.amharicLayout,
                feedback =
                    KeyFeedback(
                        vibrate = settings.vibrate,
                        sound = settings.sound,
                        bubble = settings.keyBubble,
                    ),
            )
        clipboard.refresh(settings.clipboard)
        val mode = SuggestionMode.forField(info.inputType, info.imeOptions, settings.suggestions)
        suggestions.start(mode, scope, ::refreshSuggestions)
        refreshSuggestions()
        updateAutoCaps()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        startField?.cancel()
        suggestions.stop()
        cancelDictation(discard = false)
        finishAmharicComposing()
        uiState = uiState.copy(suggestions = emptyList())
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        clipboard.close()
        dictation?.cancel()
        scope.cancel()
        AsrEngine.release()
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
            uiState = uiState.copy(recording = Recording.Finishing)
            return
        }
        if (AsrEngine.state.value == AsrEngine.State.NeedsModel) {
            // Typing works without it; only dictation waits for the download, which lives in the
            // app.
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            uiState = uiState.copy(status = "Download the voice model in Valet, then tap again")
            return
        }
        if (
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED
        ) {
            // An IME has no Activity to request permissions from.
            startActivity(
                Intent(this, MicPermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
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
            uiState = uiState.copy(recording = Recording.Finishing)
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
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        val composingAmharic = phonetic.isNotEmpty() || uiState.pendingSyllable != null
        if (composingAmharic && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd))
            finishAmharicComposing()
        // The user moved the cursor (or the app changed the text): the bar may be stale.
        if (phonetic.isEmpty()) refreshSuggestions()
    }

    override fun onCancelDictation() {
        cancelDictation(discard = true)
        refreshSuggestions()
    }

    private fun cancelDictation(discard: Boolean) {
        val current = dictation ?: return
        current.cancel()
        dictation = null
        talkPressPending = false
        if (discard) editor.batch { composer.discard() } else composer.end()
        uiState = uiState.copy(recording = Recording.Idle, status = engineStatus)
    }

    override fun onText(text: String) {
        val ic = currentInputConnection ?: return
        if (phoneticActive() && AmharicPhonetic.accepts(text, midWord = phonetic.isNotEmpty())) {
            phonetic.append(text)
            ic.setComposingText(AmharicPhonetic.transliterate(phonetic.toString()), 1)
        } else {
            if (uiState.amharic) suggestions.learnBeforeCursor(phonetic)
            finishAmharicComposing()
            ic.commitText(text, 1)
        }
        refreshSuggestions()
        if (uiState.shift == ShiftState.Once) uiState = uiState.copy(shift = ShiftState.Off)
        updateAutoCaps()
    }

    override fun onShift() {
        val now = SystemClock.uptimeMillis()
        val next =
            when (uiState.shift) {
                ShiftState.Off -> ShiftState.Once
                ShiftState.Once ->
                    if (now - lastShiftTapAt < DOUBLE_TAP_MS) ShiftState.Locked else ShiftState.Off
                ShiftState.Locked -> ShiftState.Off
            }
        lastShiftTapAt = now
        uiState = uiState.copy(shift = next)
    }

    override fun onOpenSettings() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_SCREEN, MainActivity.SCREEN_SETTINGS)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
        )
    }

    override fun onPasteClip(text: String) {
        finishAmharicComposing()
        currentInputConnection?.commitText(text, 1)
        clipboard.pasted()
    }

    override fun onToggleClipPin(text: String) = clipboard.togglePin(text)

    override fun onDeleteClip(text: String) = clipboard.delete(text)

    override fun onClearClips() = clipboard.clear()

    override fun onToggleLanguage() {
        finishAmharicComposing()
        val next = if (uiState.amharic) KeyboardLanguage.English else KeyboardLanguage.Amharic
        ValetSettings.update(this) { it.copy(language = next) }
        uiState = uiState.copy(language = next, shift = ShiftState.Off)
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onToggleAmharicLayout() {
        finishAmharicComposing()
        val next =
            when (uiState.amharicLayout) {
                AmharicLayout.Phonetic -> AmharicLayout.Syllables
                AmharicLayout.Syllables -> AmharicLayout.Phonetic
            }
        // Picking a layout means wanting to type Amharic now.
        ValetSettings.update(this) {
            it.copy(amharicLayout = next, language = KeyboardLanguage.Amharic)
        }
        uiState =
            uiState.copy(
                amharicLayout = next,
                language = KeyboardLanguage.Amharic,
                shift = ShiftState.Off,
            )
        refreshSuggestions()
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
        if (uiState.amharic) suggestions.learnBeforeCursor(phonetic)
        finishAmharicComposing()
        currentInputConnection?.commitText(" ", 1)
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onSuggestion(word: String) {
        if (currentInputConnection == null || word.isEmpty() || word !in uiState.suggestions) return
        editor.acceptSuggestion(word, uiState.syllablePicker, uiState.pendingSyllable != null)
        phonetic.clear()
        uiState = uiState.copy(pendingSyllable = null)
        suggestions.learn(word)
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
        if (!selected.isNullOrEmpty()) ic.commitText("", 1)
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        updateAutoCaps()
        refreshSuggestions()
    }

    override fun onEnter() {
        if (uiState.amharic) suggestions.learnBeforeCursor(phonetic)
        finishAmharicComposing()
        val info = currentInputEditorInfo
        val action = info?.editorAction()
        if (action != null) currentInputConnection?.performEditorAction(action)
        else sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        updateAutoCaps()
    }

    override fun onSwitchKeyboard() {
        val switched =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                switchToNextInputMethod(false)
            } else {
                @Suppress("DEPRECATION")
                inputMethodManager()
                    .switchToNextInputMethod(window.window?.attributes?.token, false)
            }
        if (!switched) onPickKeyboard()
    }

    override fun onPickKeyboard() {
        inputMethodManager().showInputMethodPicker()
    }

    // ---- Dictation ----

    private fun startDictation() {
        finishAmharicComposing()
        composer.begin()
        uiState = uiState.copy(recording = Recording.Listening, suggestions = emptyList())
        dictation =
            Dictation(
                    onEvents = composer::apply,
                    onFinished = { error ->
                        composer.end()
                        talkPressPending = false
                        dictation = null
                        uiState =
                            uiState.copy(recording = Recording.Idle, status = error ?: engineStatus)
                        refreshSuggestions()
                    },
                )
                .also { it.start(applicationContext, scope) }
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
        if (info.inputType and CAPS_FLAGS == 0) {
            if (uiState.shift != ShiftState.Off) uiState = uiState.copy(shift = ShiftState.Off)
            return
        }
        val caps =
            info.inputType != 0 &&
                (currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0) != 0
        uiState = uiState.copy(shift = if (caps) ShiftState.Once else ShiftState.Off)
    }

    private fun phoneticActive() =
        uiState.amharic && uiState.amharicLayout == AmharicLayout.Phonetic

    private fun refreshSuggestions() {
        val slots =
            if (uiState.amharic && dictation == null) {
                suggestions.slots(phonetic, phoneticActive())
            } else emptyList()
        if (slots != uiState.suggestions) uiState = uiState.copy(suggestions = slots)
    }

    /** Keeps whatever Amharic is being composed as typed and resets the composing state. */
    private fun finishAmharicComposing() {
        if (phonetic.isEmpty() && uiState.pendingSyllable == null) return
        currentInputConnection?.finishComposingText()
        phonetic.clear()
        suggestions.resetComposition()
        uiState = uiState.copy(pendingSyllable = null)
    }

    private fun inputMethodManager() =
        getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private companion object {
        const val CAPS_FLAGS =
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or
                InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        const val DOUBLE_TAP_MS = 400L
    }
}
