package com.jossephus.valet.service.ime

import com.jossephus.valet.service.asr.AsrEvent
import com.jossephus.valet.service.asr.AsrText

/** The slice of InputConnection the composer needs; lets the logic run in unit tests. */
interface TextSink {
    fun textBeforeCursor(length: Int): CharSequence?

    fun setComposing(text: String)

    /** Commits [text], replacing the current composing region if any. */
    fun commit(text: String)

    fun finishComposing()

    fun deleteBeforeCursor(length: Int)

    fun batch(block: () -> Unit)
}

/**
 * Turns ASR events into editor edits: partial words become composing text (underlined,
 * replaceable), commits become real text, and a finish-time `replace` swaps the session's text for
 * tinypar's paragraphed version, but only if the user hasn't moved or edited around it since.
 */
class DictationComposer(private val sink: TextSink) {
    private var before: String = ""
    private val committed = StringBuilder()
    private var composing = ""

    val isComposing: Boolean
        get() = composing.isNotEmpty()

    /** Call when recording starts, with the cursor where dictation goes. */
    fun begin() {
        before = sink.textBeforeCursor(1)?.toString().orEmpty()
        committed.setLength(0)
        composing = ""
    }

    fun apply(events: List<AsrEvent>) {
        if (events.isEmpty()) return
        sink.batch {
            for (event in events) {
                when (event) {
                    is AsrEvent.Commit -> commit(AsrText.join(event.words, context()))
                    is AsrEvent.Partial -> compose(AsrText.join(event.words, context()))
                    is AsrEvent.Replace -> replaceSession(event)
                    is AsrEvent.EndOfUtterance -> Unit
                }
            }
        }
    }

    /** Call after the final events: keeps any leftover composing text as typed text. */
    fun end() {
        if (composing.isNotEmpty()) {
            sink.finishComposing()
            committed.append(composing)
            composing = ""
        }
    }

    /**
     * Removes what this session typed (the ✕ on the listening pill). Committed text goes only if it
     * is still right before the cursor, so a user who moved away or edited around it keeps their
     * text.
     */
    fun discard() {
        if (composing.isNotEmpty()) {
            sink.setComposing("")
            sink.finishComposing()
            composing = ""
        }
        val ours = committed.toString()
        if (ours.isNotEmpty() && sink.textBeforeCursor(ours.length)?.toString() == ours)
            sink.deleteBeforeCursor(ours.length)
        committed.setLength(0)
    }

    private fun context(): CharSequence = if (committed.isEmpty()) before else committed

    private fun commit(text: String) {
        if (text.isEmpty() && composing.isEmpty()) return
        sink.commit(text)
        committed.append(text)
        composing = ""
    }

    private fun compose(text: String) {
        if (text == composing) return
        sink.setComposing(text)
        composing = text
    }

    private fun replaceSession(event: AsrEvent.Replace) {
        if (composing.isNotEmpty()) return
        val ours = committed.toString()
        if (ours.isEmpty() || sink.textBeforeCursor(ours.length)?.toString() != ours) return
        val replacement = AsrText.join(event.words, before)
        if (replacement == ours) return
        sink.deleteBeforeCursor(ours.length)
        sink.commit(replacement)
        committed.setLength(0)
        committed.append(replacement)
    }
}
