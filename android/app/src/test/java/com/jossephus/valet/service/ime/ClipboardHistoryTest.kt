package com.jossephus.valet.service.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardHistoryTest {
    private val hour = ClipboardHistory.TTL_MS

    @Test
    fun newestFirstAndCopyingAgainMovesToTop() {
        val h = ClipboardHistory()
        h.add("a", 1)
        h.add("b", 2)
        h.add("a", 3)
        assertEquals(listOf("a", "b"), h.clips.map { it.text })
        assertEquals(3L, h.clips.first().at)
    }

    @Test
    fun unpinnedExpireAfterAnHourPinnedStay() {
        val h = ClipboardHistory()
        h.add("keep", 0)
        h.togglePin("keep")
        h.add("go", 0)
        h.prune(hour)
        assertEquals(listOf("keep"), h.clips.map { it.text })
    }

    @Test
    fun capDropsOldestUnpinnedFirst() {
        val h = ClipboardHistory()
        h.add("pinned", 0)
        h.togglePin("pinned")
        repeat(ClipboardHistory.MAX + 3) { h.add("c$it", it + 1L) }
        assertEquals(ClipboardHistory.MAX, h.clips.size)
        assertTrue(h.clips.any { it.text == "pinned" })
        assertTrue(h.clips.none { it.text == "c0" })
        assertEquals("c${ClipboardHistory.MAX + 2}", h.clips.first().text)
    }

    @Test
    fun recopyingKeepsThePin() {
        val h = ClipboardHistory()
        h.add("x", 0)
        h.togglePin("x")
        h.add("x", 5)
        assertTrue(h.clips.single().pinned)
    }

    @Test
    fun clearKeepsPinned() {
        val h = ClipboardHistory()
        h.add("a", 0)
        h.add("b", 0)
        h.togglePin("a")
        h.clearUnpinned()
        assertEquals(listOf("a"), h.clips.map { it.text })
    }

    @Test
    fun freshOnlyForAMinuteAndUntilUsed() {
        val h = ClipboardHistory()
        h.add("new", 1_000)
        assertEquals("new", h.fresh(now = 30_000, usedAt = 0)?.text)
        assertNull(h.fresh(now = 1_000 + ClipboardHistory.FRESH_MS, usedAt = 0))
        assertNull(h.fresh(now = 2_000, usedAt = 1_500))
    }

    @Test
    fun blankCopiesAreIgnored() {
        val h = ClipboardHistory()
        h.add("  ", 0)
        assertTrue(h.clips.isEmpty())
    }
}
