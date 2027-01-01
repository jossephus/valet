package com.jossephus.valet.service.ime

import com.jossephus.valet.TextSink
import com.jossephus.valet.service.asr.AsrEvent
import com.jossephus.valet.service.asr.AsrWord
import org.junit.Assert.assertEquals
import org.junit.Test

/** Minimal editor model: committed text plus a composing region at the cursor. */
internal class FakeEditor(var text: String = "") : TextSink {
    var region = ""
    val visible
        get() = text + region

    override fun textBeforeCursor(length: Int) = text.takeLast(length)

    override fun setComposing(text: String) {
        region = text
    }

    override fun commit(text: String) {
        this.text += text
        region = ""
    }

    override fun finishComposing() = commit(region)

    override fun deleteBeforeCursor(length: Int) {
        text = text.dropLast(length)
    }

    override fun batch(block: () -> Unit) = block()
}

private fun words(vararg text: String) = text.map { AsrWord(it) }

class DictationComposerTest {
    @Test
    fun partialsComposeAndCommitsReplaceThem() {
        val editor = FakeEditor("ሰላም")
        val composer = DictationComposer(editor).apply { begin() }

        composer.apply(listOf(AsrEvent.Partial(words("እንዴት"), emptyList())))
        assertEquals("ሰላም", editor.text)
        assertEquals(" እንዴት", editor.region)

        composer.apply(
            listOf(AsrEvent.Commit(words("እንዴት", "ነህ")), AsrEvent.Partial(words("ዛሬ"), emptyList()))
        )
        assertEquals("ሰላም እንዴት ነህ", editor.text)
        assertEquals(" ዛሬ", editor.region)

        composer.end()
        assertEquals("ሰላም እንዴት ነህ ዛሬ", editor.visible)
        assertEquals("", editor.region)
    }

    @Test
    fun replaceSwapsSessionTextWhenCursorIsUntouched() {
        val editor = FakeEditor()
        val composer = DictationComposer(editor).apply { begin() }
        composer.apply(listOf(AsrEvent.Commit(words("ሀ", "ለ"))))
        composer.apply(
            listOf(
                AsrEvent.Replace(listOf(AsrWord("ሀ."), AsrWord("\n", join = true), AsrWord("ለ")))
            )
        )
        assertEquals("ሀ.\nለ", editor.text)
    }

    @Test
    fun replaceIsSkippedWhenTheUserEditedMeanwhile() {
        val editor = FakeEditor()
        val composer = DictationComposer(editor).apply { begin() }
        composer.apply(listOf(AsrEvent.Commit(words("ሀ", "ለ"))))
        editor.text += "!"
        composer.apply(listOf(AsrEvent.Replace(words("X"))))
        assertEquals("ሀ ለ!", editor.text)
    }

    @Test
    fun discardRemovesOnlyThisSessionsText() {
        val editor = FakeEditor("ሰላም ")
        val composer = DictationComposer(editor)
        composer.begin()
        composer.apply(listOf(AsrEvent.Commit(listOf(AsrWord("እንዴት")))))
        composer.apply(listOf(AsrEvent.Partial(words("ነህ"), emptyList())))
        composer.discard()
        assertEquals("ሰላም ", editor.visible)
    }
}
