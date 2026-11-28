package com.umuieme.videowebbrowser.data.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryPolicyTest {

    @Test
    fun `http and https pages are recorded`() {
        assertTrue(HistoryPolicy.shouldRecord("https://example.com/a"))
        assertTrue(HistoryPolicy.shouldRecord("http://example.com"))
    }

    @Test
    fun `other schemes and empty urls are not`() {
        listOf("about:blank", "data:text/html,hi", "intent://x", "chrome-error://chromewebdata/", "").forEach {
            assertFalse(it, HistoryPolicy.shouldRecord(it))
        }
    }

    @Test
    fun `a normal title is trimmed and kept`() {
        assertEquals("Cat video", HistoryPolicy.usableTitle("  Cat video ", "https://example.com/v"))
    }

    @Test
    fun `blank, missing and url-as-title are not usable`() {
        assertNull(HistoryPolicy.usableTitle("", "https://example.com"))
        assertNull(HistoryPolicy.usableTitle("   ", "https://example.com"))
        assertNull(HistoryPolicy.usableTitle(null, "https://example.com"))
        assertNull(HistoryPolicy.usableTitle("https://example.com", "https://example.com"))
    }
}
