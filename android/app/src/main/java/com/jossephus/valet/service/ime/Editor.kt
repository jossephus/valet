package com.jossephus.valet.service.ime

import android.inputmethodservice.InputMethodService
import android.view.inputmethod.EditorInfo
import com.jossephus.valet.typing.TypingEditor

/** Resolve the active connection for each edit; Android replaces it between fields. */
internal class Editor(private val service: InputMethodService) : TypingEditor {
    private val connection
        get() = service.currentInputConnection

    override val connected: Boolean
        get() = connection != null

    override fun textBeforeCursor(length: Int): CharSequence? =
        connection?.getTextBeforeCursor(length, 0)

    override fun setComposing(text: String) {
        connection?.setComposingText(text, 1)
    }

    override fun commit(text: String) {
        connection?.commitText(text, 1)
    }

    override fun finishComposing() {
        connection?.finishComposingText()
    }

    override fun deleteBeforeCursor(length: Int) {
        connection?.deleteSurroundingText(length, 0)
    }

    override fun batch(block: () -> Unit) {
        val ic = connection ?: return block()
        ic.beginBatchEdit()
        try {
            block()
        } finally {
            ic.endBatchEdit()
        }
    }

    override fun selectedText(): CharSequence? = connection?.getSelectedText(0)

    override fun sendKey(keyCode: Int) = service.sendDownUpKeyEvents(keyCode)

    override fun editorAction(): Int? = service.currentInputEditorInfo?.editorAction()

    override fun performEditorAction(action: Int) {
        connection?.performEditorAction(action)
    }

    override fun inputType(): Int? = service.currentInputEditorInfo?.inputType

    override fun cursorCapsMode(inputType: Int): Int = connection?.getCursorCapsMode(inputType) ?: 0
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
