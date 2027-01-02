package com.jossephus.valet.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The tip cards on home (Wereket 14/15), in the order they're shown. */
enum class Tip {
    /** selam → ሰላም */
    Phonetic,
    /** Long-press ። for ፡ and ፣ for ፤. */
    Punctuation,
    /** The logo key starts dictation. */
    Talk,
}

/**
 * Which tips are done, used or dismissed. Saved so a ticked tip stays ticked after a restart. Kept
 * in its own prefs file: only the app reads it, and the IME shouldn't load it with [ValetSettings].
 */
object HomeTips {
    private const val PREFS = "home"
    private const val KEY_DONE = "tips_done"

    private val _done = MutableStateFlow<Set<Tip>>(emptySet())
    private var loaded = false

    val done: StateFlow<Set<Tip>> = _done.asStateFlow()

    /** Loads the saved ticks once. Small enough to read on the main thread, like [ValetSettings]. */
    fun load(context: Context) {
        if (loaded) return
        val saved = prefs(context).getStringSet(KEY_DONE, null).orEmpty()
        _done.value = Tip.entries.filterTo(mutableSetOf()) { it.name in saved }
        loaded = true
    }

    fun markDone(context: Context, tip: Tip) {
        load(context)
        if (tip in _done.value) return
        val next = _done.value + tip
        prefs(context).edit { putStringSet(KEY_DONE, next.mapTo(mutableSetOf()) { it.name }) }
        _done.value = next
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
