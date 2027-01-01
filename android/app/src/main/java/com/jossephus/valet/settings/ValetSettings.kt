package com.jossephus.valet.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

enum class KeyboardLanguage {
    English,
    Amharic,
}

/**
 * How Amharic is typed: Latin letters transliterated (`selam` → ሰላም), or a consonant then its vowel
 * form.
 */
enum class AmharicLayout {
    Phonetic,
    Syllables,
}

/** Light or dark colours for the app and keyboard; [System] follows the phone's dark mode. */
enum class ThemeMode {
    System,
    Light,
    Dark,
}

/** What the Settings screen controls (Wereket board 17). */
data class Settings(
    val language: KeyboardLanguage = KeyboardLanguage.English,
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
    val theme: ThemeMode = ThemeMode.System,
)

/**
 * The app and IME run in the same process. Both use this main-thread store so reopening the
 * keyboard doesn't have to reread every preference.
 */
object ValetSettings {
    private const val PREFS = "keyboard"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_AMHARIC_LAYOUT = "amharic_layout"
    private const val KEY_VIBRATE = "vibrate"
    private const val KEY_SOUND = "sound"
    private const val KEY_BUBBLE = "key_bubble"
    private const val KEY_STOP_ON_TAP = "stop_on_tap"
    private const val KEY_CLIPBOARD = "clipboard"
    private const val KEY_SUGGESTIONS = "suggestions"
    private const val KEY_THEME = "theme"

    private val _state = MutableStateFlow(Settings())
    private var loaded = false

    /** Live settings for the app's screens; call [read] once first. */
    val state: StateFlow<Settings> = _state.asStateFlow()

    fun read(context: Context): Settings {
        if (loaded) return _state.value
        return publish(readPreferences(context))
    }

    /** The IME can be the first component started after a cold process launch. */
    suspend fun preload(context: Context) {
        if (loaded) return
        val saved = withContext(Dispatchers.IO) { readPreferences(context) }
        // The activity may have opened and changed settings in the meantime.
        if (!loaded) publish(saved)
    }

    private fun publish(settings: Settings): Settings {
        _state.value = settings
        loaded = true
        return settings
    }

    private fun readPreferences(context: Context): Settings {
        val prefs = prefs(context)
        val defaults = Settings()
        val layout = prefs.getString(KEY_AMHARIC_LAYOUT, null)
        val language = prefs.getString(KEY_LANGUAGE, null)
        val theme = prefs.getString(KEY_THEME, null)
        return Settings(
            language =
                KeyboardLanguage.entries.firstOrNull { it.name == language } ?: defaults.language,
            vibrate = prefs.getBoolean(KEY_VIBRATE, defaults.vibrate),
            sound = prefs.getBoolean(KEY_SOUND, defaults.sound),
            keyBubble = prefs.getBoolean(KEY_BUBBLE, defaults.keyBubble),
            amharicLayout =
                AmharicLayout.entries.firstOrNull { it.name == layout } ?: defaults.amharicLayout,
            stopOnTap = prefs.getBoolean(KEY_STOP_ON_TAP, defaults.stopOnTap),
            clipboard = prefs.getBoolean(KEY_CLIPBOARD, defaults.clipboard),
            suggestions = prefs.getBoolean(KEY_SUGGESTIONS, defaults.suggestions),
            theme = ThemeMode.entries.firstOrNull { it.name == theme } ?: defaults.theme,
        )
    }

    fun update(context: Context, change: (Settings) -> Settings) {
        val next = change(read(context))
        if (next == _state.value) return
        prefs(context).edit {
            putString(KEY_LANGUAGE, next.language.name)
            putBoolean(KEY_VIBRATE, next.vibrate)
            putBoolean(KEY_SOUND, next.sound)
            putBoolean(KEY_BUBBLE, next.keyBubble)
            putString(KEY_AMHARIC_LAYOUT, next.amharicLayout.name)
            putBoolean(KEY_STOP_ON_TAP, next.stopOnTap)
            putBoolean(KEY_CLIPBOARD, next.clipboard)
            putBoolean(KEY_SUGGESTIONS, next.suggestions)
            putString(KEY_THEME, next.theme.name)
        }
        _state.value = next
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
