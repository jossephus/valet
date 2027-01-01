package com.jossephus.valet

/**
 * The slice of InputConnection that dictation and suggestions edit through. Lives outside the IME
 * so those features can be unit tested and do not depend on the keyboard service.
 */
interface TextSink {
    fun textBeforeCursor(length: Int): CharSequence?

    fun setComposing(text: String)

    /** Commits [text], replacing the current composing region if any. */
    fun commit(text: String)

    fun finishComposing()

    fun deleteBeforeCursor(length: Int)

    fun batch(block: () -> Unit)
}

/** Bound the text read from the host app for each word. */
internal const val MAX_WORD = 32
