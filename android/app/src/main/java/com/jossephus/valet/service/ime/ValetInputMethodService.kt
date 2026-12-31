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

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        uiState = uiState.copy(
            language = enumPref(PREF_LANGUAGE, KeyboardLanguage.English),
            amharicLayout = ValetSettings.read(this).amharicLayout,
        )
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
            finishAmharicComposing()
            ic.commitText(text, 1)
        }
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

    override fun onToggleLanguage() {
        finishAmharicComposing()
        val next = if (uiState.amharic) KeyboardLanguage.English else KeyboardLanguage.Amharic
        prefs.edit().putString(PREF_LANGUAGE, next.name).apply()
        uiState = uiState.copy(language = next, shift = ShiftState.Off)
        updateAutoCaps()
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
    }

    override fun onSpace() {
        finishAmharicComposing()
        currentInputConnection?.commitText(" ", 1)
        updateAutoCaps()
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        // Backspace inside a phonetic word removes one keystroke: ሻ (sha) → ሽ (sh).
        if (phonetic.isNotEmpty()) {
            phonetic.setLength(phonetic.length - 1)
            ic.setComposingText(AmharicPhonetic.transliterate(phonetic.toString()), 1)
            if (phonetic.isEmpty()) ic.finishComposingText()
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
    }

    override fun onEnter() {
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
