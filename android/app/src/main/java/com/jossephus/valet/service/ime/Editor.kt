package com.jossephus.valet.service.ime

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import com.jossephus.valet.service.words.trailingWord

/** Resolve the active connection for each edit; Android replaces it between fields. */
internal class Editor(private val connection: () -> InputConnection?) : TextSink {
    override fun textBeforeCursor(length: Int): CharSequence? =
        connection()?.getTextBeforeCursor(length, 0)

    override fun setComposing(text: String) {
        connection()?.setComposingText(text, 1)
    }

    override fun commit(text: String) {
        connection()?.commitText(text, 1)
    }

    override fun finishComposing() {
        connection()?.finishComposingText()
    }

    override fun deleteBeforeCursor(length: Int) {
        connection()?.deleteSurroundingText(length, 0)
    }

    override fun batch(block: () -> Unit) {
        val ic = connection() ?: return block()
        ic.beginBatchEdit()
        try {
            block()
        } finally {
            ic.endBatchEdit()
        }
    }
}

/** Bound the text read from the host app for each word. */
internal const val MAX_WORD = 32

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

internal fun EditorInfo.editorAction(): Int? {
    if (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
    val action = imeOptions and EditorInfo.IME_MASK_ACTION
    return action.takeIf {
        it != EditorInfo.IME_ACTION_NONE && it != EditorInfo.IME_ACTION_UNSPECIFIED
    }
}

internal fun EditorInfo.enterLabel(): String =
    when (editorAction()) {
        EditorInfo.IME_ACTION_GO -> "Go"
        EditorInfo.IME_ACTION_SEARCH -> "🔍"
        EditorInfo.IME_ACTION_SEND -> "➤"
        EditorInfo.IME_ACTION_NEXT -> "→"
        EditorInfo.IME_ACTION_DONE -> "✓"
        else -> "↵"
    }
