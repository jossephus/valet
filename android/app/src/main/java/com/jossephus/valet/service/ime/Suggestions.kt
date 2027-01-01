package com.jossephus.valet.service.ime

import android.content.Context
import com.jossephus.valet.service.words.Dictionaries
import com.jossephus.valet.service.words.Lexicon
import com.jossephus.valet.service.words.UserWords
import com.jossephus.valet.service.words.UserWordsStore
import com.jossephus.valet.service.words.barSlots
import com.jossephus.valet.service.words.trailingWord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Keep field policy at the boundary, before reading text or touching personal history. */
internal class Suggestions(private val context: Context, private val editor: Editor) {
    private val store by lazy { UserWordsStore(context) }
    private val personal by lazy { store.load() }
    private val anonymous = UserWords()
    private var lexicon: Lexicon? = null
    private var loading: Job? = null
    private var mode = SuggestionMode.Off

    fun start(mode: SuggestionMode, scope: CoroutineScope, refresh: () -> Unit) {
        stop()
        this.mode = mode
        if (mode == SuggestionMode.Off || lexicon != null) return
        loading =
            scope.launch {
                lexicon = Dictionaries.load(context)
                refresh()
            }
    }

    fun stop() {
        mode = SuggestionMode.Off
        loading?.cancel()
        loading = null
    }

    fun slots(composing: CharSequence, phonetic: Boolean): List<String> {
        val words = lexicon ?: return emptyList()
        val history =
            when (mode) {
                SuggestionMode.Off -> return emptyList()
                SuggestionMode.DictionaryOnly -> anonymous
                SuggestionMode.Personalized -> personal
            }
        val before = editor.textBeforeCursor(2 * MAX_WORD)?.toString().orEmpty()
        val typed =
            when {
                composing.isNotEmpty() -> AmharicPhonetic.transliterate(composing.toString())
                phonetic -> "" // Don't replace an already committed phonetic word.
                else -> trailingWord(before.takeLast(MAX_WORD))
            }
        if (typed.isEmpty() && !before.endsWith(' ')) return emptyList()
        val head = before.removeSuffix(typed)
        val previous = if (head.endsWith(' ')) trailingWord(head.trimEnd()) else null
        return barSlots(typed, words.suggest(typed, previous, history))
    }

    fun learnBeforeCursor(composing: CharSequence) {
        if (mode != SuggestionMode.Personalized) return
        val word =
            if (composing.isNotEmpty()) AmharicPhonetic.transliterate(composing.toString())
            else trailingWord(editor.textBeforeCursor(MAX_WORD) ?: "")
        learn(word)
    }

    fun learn(word: String) {
        if (mode != SuggestionMode.Personalized || word.length < 2) return
        personal.learn(word)
        store.save(personal)
    }
}
