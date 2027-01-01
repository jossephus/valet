package com.jossephus.valet.service.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.SystemClock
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
import com.jossephus.valet.MainActivity
import com.jossephus.valet.clipboard.KeyboardClipboard
import com.jossephus.valet.service.asr.AsrEngine
import com.jossephus.valet.service.asr.Dictation
import com.jossephus.valet.settings.ValetSettings
import com.jossephus.valet.typing.AmharicPhonetic
import com.jossephus.valet.typing.Shift
import com.jossephus.valet.typing.TypingSession
import com.jossephus.valet.ui.keyboard.ClipItem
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
    private val editor = Editor(this)
    private val composer = DictationComposer(editor)

    /** The current dictation was started by a logo press that hasn't been released yet. */
    private var talkPressPending = false

    private val typing =
        TypingSession(
            editor,
            clock = SystemClock::uptimeMillis,
            onWordEnding = { composing -> suggestions.learnBeforeCursor(composing) },
            onCompositionFinished = { suggestions.resetComposition() },
        )
    private val settings
        get() = ValetSettings.state.value

    private val suggestions by lazy {
        Suggestions(applicationContext, editor, AmharicPhonetic::transliterate)
    }
    private val clipboard by lazy {
        KeyboardClipboard(this, scope) { clips, fresh, enabled ->
            uiState =
                uiState.copy(
                    clips = clips.map { ClipItem(it.text, it.at, it.pinned) },
                    freshClipText = fresh?.text,
                    clipboardEnabled = enabled,
                )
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
                ValetTheme { KeyboardView(uiState, bottomInsetPx, this@ValetInputMethodService) }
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
        typing.clearComposing()
        startField?.cancel()
        startField =
            scope.launch {
                preferences.join()
                applyFieldSettings(info)
            }
        // Warm the model while the user decides what to say.
        scope.launch { runCatching { AsrEngine.ensureLoaded(this@ValetInputMethodService) } }
    }

    private fun applyFieldSettings(info: EditorInfo) {
        typing.startField(settings.language, settings.amharicLayout)
        uiState =
            uiState.copy(
                enterLabel = info.enterLabel(),
                feedback =
                    KeyFeedback(
                        vibrate = settings.vibrate,
                        sound = settings.sound,
                        bubble = settings.keyBubble,
                    ),
            )
        showTyping()
        clipboard.refresh(settings.clipboard)
        val mode = SuggestionMode.forField(info.inputType, info.imeOptions, settings.suggestions)
        suggestions.start(mode, scope, ::refreshSuggestions)
        refreshSuggestions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        startField?.cancel()
        suggestions.stop()
        cancelDictation(discard = false)
        typing.finishComposing()
        showTyping()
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
        typing.selectionChanged(newSelStart, newSelEnd, candidatesEnd)
        showTyping()
        // The user moved the cursor (or the app changed the text): the bar may be stale.
        if (typing.composing.isEmpty()) refreshSuggestions()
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
        typing.text(text)
        showTyping()
        refreshSuggestions()
    }

    override fun onShift() {
        typing.shift()
        showTyping()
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
        typing.finishComposing()
        showTyping()
        editor.commit(text)
        clipboard.pasted()
    }

    override fun onToggleClipPin(text: String) = clipboard.togglePin(text)

    override fun onDeleteClip(text: String) = clipboard.delete(text)

    override fun onClearClips() = clipboard.clear()

    override fun onToggleLanguage() {
        val next = typing.toggleLanguage()
        ValetSettings.update(this) { it.copy(language = next) }
        showTyping()
        refreshSuggestions()
    }

    override fun onToggleAmharicLayout() {
        typing.toggleLayout()
        ValetSettings.update(this) {
            it.copy(amharicLayout = typing.layout, language = typing.language)
        }
        showTyping()
        refreshSuggestions()
    }

    override fun onSyllableBase(base: Char) {
        typing.syllableBase(base)
        showTyping()
    }

    override fun onSyllableForm(form: String) {
        typing.syllableForm(form)
        showTyping()
        refreshSuggestions()
    }

    override fun onSpace() {
        typing.space()
        showTyping()
        refreshSuggestions()
    }

    override fun onSuggestion(word: String) {
        if (currentInputConnection == null || word.isEmpty() || word !in uiState.suggestions) return
        editor.acceptSuggestion(word, typing.syllablePicker, typing.pendingSyllable != null)
        typing.suggestionAccepted()
        showTyping()
        suggestions.learn(word)
        refreshSuggestions()
    }

    override fun onBackspace() {
        typing.backspace()
        showTyping()
        refreshSuggestions()
    }

    override fun onEnter() {
        typing.enter()
        showTyping()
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
        typing.finishComposing()
        showTyping()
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

    /** Projects typing state onto the keyboard; unchanged values don't recompose. */
    private fun showTyping() {
        uiState =
            uiState.copy(
                language = typing.language,
                amharicLayout = typing.layout,
                shift =
                    when (typing.shift) {
                        Shift.Off -> ShiftState.Off
                        Shift.Once -> ShiftState.Once
                        Shift.Locked -> ShiftState.Locked
                    },
                syllableForms = typing.syllableForms,
            )
    }

    private fun refreshSuggestions() {
        val slots =
            if (typing.amharic && dictation == null) {
                suggestions.slots(typing.composing, typing.phoneticActive)
            } else emptyList()
        if (slots != uiState.suggestions) uiState = uiState.copy(suggestions = slots)
    }

    private fun inputMethodManager() =
        getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
}
