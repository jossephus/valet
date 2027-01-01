package com.jossephus.valet.words

import android.content.Context
import com.jossephus.valet.MAX_WORD
import com.jossephus.valet.TextSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Keep field policy at the boundary, before reading text or touching personal history.
 *
 * [transliterate] turns the phonetic composing buffer into Amharic. It is passed in so this package
 * doesn't depend on the typing code.
 */
internal class Suggestions(
    private val context: Context,
    private val editor: TextSink,
    private val transliterate: (String) -> String,
) {
    private var personal: UserWords? = null
    private val anonymous = UserWords()
    private var lexicon: Lexicon? = null
    private var loading: Job? = null
    private var mode = SuggestionMode.Off
    private var composingPrefix: String? = null

    fun start(mode: SuggestionMode, scope: CoroutineScope, refresh: () -> Unit) {
        stop()
        this.mode = mode
        if (mode == SuggestionMode.Off) return
        loading =
            scope.launch {
                if (mode == SuggestionMode.Personalized) personal = UserWordsStore.load(context)
                if (lexicon == null) lexicon = Dictionaries.load(context)
                refresh()
            }
    }

    fun stop() {
        mode = SuggestionMode.Off
        resetComposition()
        loading?.cancel()
        loading = null
    }

    fun resetComposition() {
        composingPrefix = null
    }

    fun slots(composing: CharSequence, phonetic: Boolean): List<String> {
        val words = lexicon ?: return emptyList()
        val history =
            when (mode) {
                SuggestionMode.Off -> return emptyList()
                SuggestionMode.DictionaryOnly -> anonymous
                SuggestionMode.Personalized -> personal ?: anonymous
            }
        // The text before a composing word doesn't change as the word grows or shrinks.
        // Avoid a synchronous cross-process editor read for each subsequent keystroke.
        if (composing.isEmpty()) composingPrefix = null
        val before = composingPrefix ?: editor.textBeforeCursor(2 * MAX_WORD)?.toString().orEmpty()
        val typed =
            when {
                composing.isNotEmpty() -> transliterate(composing.toString())
                phonetic -> "" // Don't replace an already committed phonetic word.
                else -> trailingWord(before.takeLast(MAX_WORD))
            }
        if (typed.isEmpty() && !before.endsWith(' ')) return emptyList()
        val head = composingPrefix ?: before.removeSuffix(typed)
        if (composing.isNotEmpty()) composingPrefix = head
        val previous = if (head.endsWith(' ')) trailingWord(head.trimEnd()) else null
        return barSlots(typed, words.suggest(typed, previous, history))
    }

    fun learnBeforeCursor(composing: CharSequence) {
        if (mode != SuggestionMode.Personalized) return
        val word =
            if (composing.isNotEmpty()) transliterate(composing.toString())
            else trailingWord(editor.textBeforeCursor(MAX_WORD) ?: "")
        learn(word)
    }

    fun learn(word: String) {
        if (mode != SuggestionMode.Personalized || word.length < 2) return
        UserWordsStore.learn(context, word)
    }
}

/** Phonetic words are composing; picker words are committed one syllable at a time. */
internal fun TextSink.acceptSuggestion(word: String, picker: Boolean, pendingSyllable: Boolean) {
    batch {
        if (picker) {
            if (pendingSyllable) {
                setComposing("")
                finishComposing()
            }
            val committed = trailingWord(textBeforeCursor(MAX_WORD) ?: "")
            if (committed.isNotEmpty()) deleteBeforeCursor(committed.length)
        }
        // commitText replaces any active phonetic composition.
        commit("$word ")
    }
}
