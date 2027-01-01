package com.jossephus.valet.service.ime

import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class KeyboardClipboard(
    private val context: Context,
    private val scope: CoroutineScope,
    private val publish: (List<Clip>, Clip?, Boolean) -> Unit,
) {
    private var enabled = false
    private val clipStore by lazy { ClipboardStore(context) }
    private val clipHistory by lazy { ClipboardHistory(clipStore.load()) }

    /** When a clip was last pasted from the bar; hides the "Paste" chip until the next copy. */
    private var clipUsedAt = 0L
    private var clipChipExpiry: Job? = null
    private val clipboardManager by lazy { context.getSystemService(ClipboardManager::class.java) }

    // Android only tells the default keyboard about copies, and only while it's in use.
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClipboard() }

    fun start() {
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
    }

    fun close() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        clipChipExpiry?.cancel()
    }

    fun refresh(enabled: Boolean) {
        this.enabled = enabled
        if (!enabled && clipHistory.clips.isNotEmpty()) {
            clipHistory.clearAll()
            clipStore.clear()
        }
        captureClipboard()
        publishClips()
    }

    fun pasted() {
        clipUsedAt = System.currentTimeMillis()
        publishClips()
    }

    fun togglePin(text: String) {
        clipHistory.togglePin(text)
        saveClips()
    }

    fun delete(text: String) {
        clipHistory.delete(text)
        saveClips()
    }

    fun clear() {
        clipHistory.clearUnpinned()
        saveClips()
    }

    /**
     * Reads the system clipboard into the history, unless it's off or the app marked the text
     * sensitive.
     */
    private fun captureClipboard() {
        if (!enabled) return
        val clip = runCatching { clipboardManager?.primaryClip }.getOrNull() ?: return
        // Password managers and banking apps set this (ClipDescription.EXTRA_IS_SENSITIVE, API 33).
        if (clip.description?.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true) return
        if (clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(context)?.toString()?.trim().orEmpty()
        if (text.isEmpty() || text.length > MAX_CLIP_CHARS) return
        // Seeing the same clip again on reopen isn't a new copy; keep its time so the chip doesn't
        // come back.
        if (clipHistory.clips.firstOrNull()?.text == text) return
        clipHistory.add(text, System.currentTimeMillis())
        saveClips()
    }

    private fun saveClips() {
        clipStore.save(clipHistory.clips)
        publishClips()
    }

    private fun publishClips() {
        val now = System.currentTimeMillis()
        clipHistory.prune(now)
        val fresh = if (enabled) clipHistory.fresh(now, clipUsedAt) else null
        publish(clipHistory.clips, fresh, enabled)
        clipChipExpiry?.cancel()
        if (fresh != null) {
            clipChipExpiry =
                scope.launch {
                    delay(ClipboardHistory.FRESH_MS - (now - fresh.at))
                    publishClips()
                }
        }
    }

    private companion object {
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        const val MAX_CLIP_CHARS = 5_000
    }
}
