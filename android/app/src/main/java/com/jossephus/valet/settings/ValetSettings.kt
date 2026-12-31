package com.jossephus.valet.settings

import android.content.Context
import com.jossephus.valet.ui.keyboard.AmharicLayout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the Settings screen controls (Wereket board 17). */
data class Settings(
    val vibrate: Boolean = true,
    val sound: Boolean = false,
    /** The letter pops up above the finger while a key is held. */
    val keyBubble: Boolean = true,
    val amharicLayout: AmharicLayout = AmharicLayout.Phonetic,
    /** A tap on the logo stops at the end of the sentence; off, it listens until ✓. */
    val stopOnTap: Boolean = true,
    /** Keep copied text for the keyboard's clipboard page. */
    val clipboard: Boolean = true,
    /** Amharic word suggestions above the keys. */
    val suggestions: Boolean = true,
)

/**
 * Settings shared by the app and the keyboard. Both run in one process, so
 * the keyboard picks up a change the next time it opens ([read] in
 * onStartInputView). Stored in the "keyboard" preferences the keyboard
 * already used for its layout, so that choice carries over.
 */
object ValetSettings {
    const val PREFS = "keyboard"
    const val KEY_AMHARIC_LAYOUT = "amharic_layout"
    private const val KEY_VIBRATE = "vibrate"
    private const val KEY_SOUND = "sound"
    private const val KEY_BUBBLE = "key_bubble"
    private const val KEY_STOP_ON_TAP = "stop_on_tap"
    private const val KEY_CLIPBOARD = "clipboard"
    private const val KEY_SUGGESTIONS = "suggestions"

    private val _state = MutableStateFlow(Settings())
    @Volatile private var loaded = false

    /** Live settings for the app's screens; call [read] once first. */
    val state: StateFlow<Settings> = _state.asStateFlow()

    fun read(context: Context): Settings {
        val prefs = prefs(context)
        val defaults = Settings()
        val layout = prefs.getString(KEY_AMHARIC_LAYOUT, null)
            ?.let { name -> AmharicLayout.entries.firstOrNull { it.name == name } } ?: defaults.amharicLayout
        val settings = Settings(
            vibrate = prefs.getBoolean(KEY_VIBRATE, defaults.vibrate),
            sound = prefs.getBoolean(KEY_SOUND, defaults.sound),
            keyBubble = prefs.getBoolean(KEY_BUBBLE, defaults.keyBubble),
            amharicLayout = layout,
            stopOnTap = prefs.getBoolean(KEY_STOP_ON_TAP, defaults.stopOnTap),
            clipboard = prefs.getBoolean(KEY_CLIPBOARD, defaults.clipboard),
            suggestions = prefs.getBoolean(KEY_SUGGESTIONS, defaults.suggestions),
        )
        _state.value = settings
        loaded = true
        return settings
    }

    fun update(context: Context, change: (Settings) -> Settings) {
        val next = change(if (loaded) _state.value else read(context))
        prefs(context).edit()
            .putBoolean(KEY_VIBRATE, next.vibrate)
            .putBoolean(KEY_SOUND, next.sound)
            .putBoolean(KEY_BUBBLE, next.keyBubble)
            .putString(KEY_AMHARIC_LAYOUT, next.amharicLayout.name)
            .putBoolean(KEY_STOP_ON_TAP, next.stopOnTap)
            .putBoolean(KEY_CLIPBOARD, next.clipboard)
            .putBoolean(KEY_SUGGESTIONS, next.suggestions)
            .apply()
        _state.value = next
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
