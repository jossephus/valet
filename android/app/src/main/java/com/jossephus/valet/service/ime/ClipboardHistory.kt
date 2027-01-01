package com.jossephus.valet.service.ime

/** One copied text. [at] is when it was (last) copied, in epoch millis. */
data class Clip(val text: String, val at: Long, val pinned: Boolean = false)

/**
 * The keyboard's clipboard history (Wereket board 21–22): newest first, at most [MAX] items,
 * unpinned ones gone after [TTL_MS]. Pure, so the rules are testable; the service persists [clips]
 * and feeds it the system clipboard.
 *
 * The hour limit is a privacy choice, like Gboard's: copied text is often a code or an address that
 * shouldn't sit on the phone forever.
 */
class ClipboardHistory(clips: List<Clip> = emptyList()) {
    var clips: List<Clip> = clips
        private set

    /** Records a copy. Copying the same text again moves it to the top, keeping its pin. */
    fun add(text: String, now: Long) {
        if (text.isBlank()) return
        val old = clips.firstOrNull { it.text == text }
        clips = listOf(Clip(text, now, old?.pinned == true)) + clips.filter { it.text != text }
        prune(now)
    }

    /** Drops expired unpinned clips, then the oldest unpinned ones beyond [MAX]. */
    fun prune(now: Long) {
        val live = clips.filter { it.pinned || now - it.at < TTL_MS }
        val overflow = (live.size - MAX).coerceAtLeast(0)
        val drop = live.filter { !it.pinned }.takeLast(overflow).toSet()
        clips = live.filter { it !in drop }
    }

    fun togglePin(text: String) {
        clips = clips.map { if (it.text == text) it.copy(pinned = !it.pinned) else it }
    }

    fun delete(text: String) {
        clips = clips.filter { it.text != text }
    }

    /** Clear keeps pinned clips: pinning is how you say "keep this". */
    fun clearUnpinned() {
        clips = clips.filter { it.pinned }
    }

    fun clearAll() {
        clips = emptyList()
    }

    /**
     * The clip to offer as "Paste …" in the keyboard bar: the newest one, if it was copied in the
     * last [FRESH_MS] and hasn't been pasted or dismissed.
     */
    fun fresh(now: Long, usedAt: Long): Clip? =
        clips.firstOrNull()?.takeIf { now - it.at < FRESH_MS && it.at > usedAt }

    companion object {
        const val MAX = 20
        const val TTL_MS = 60 * 60 * 1000L
        const val FRESH_MS = 60 * 1000L
    }
}
