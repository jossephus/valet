package com.jossephus.valet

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
