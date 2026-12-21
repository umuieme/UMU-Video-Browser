package com.umuieme.videowebbrowser.browser.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepeatedPopupTest {

    private val repeated = RepeatedPopup(windowMs = 10_000L)

    @Test
    fun `first pop-up is not a repeat`() {
        assertFalse(repeated.isRepeat("https://a.com/watch/1", nowMs = 0L))
    }

    @Test
    fun `same url within the window is a repeat`() {
        repeated.remember("https://a.com/watch/1", nowMs = 1_000L)
        assertTrue(repeated.isRepeat("https://a.com/watch/1#t", nowMs = 5_000L))
    }

    @Test
    fun `same url after the window is not a repeat`() {
        repeated.remember("https://a.com/watch/1", nowMs = 1_000L)
        assertFalse(repeated.isRepeat("https://a.com/watch/1", nowMs = 11_001L))
    }

    @Test
    fun `another url is not a repeat`() {
        repeated.remember("https://a.com/watch/1", nowMs = 1_000L)
        assertFalse(repeated.isRepeat("https://a.com/ad-landing", nowMs = 2_000L))
    }

    @Test
    fun `a match is used up`() {
        repeated.remember("https://a.com/watch/1", nowMs = 1_000L)
        assertTrue(repeated.isRepeat("https://a.com/watch/1", nowMs = 2_000L))
        assertFalse(repeated.isRepeat("https://a.com/watch/1", nowMs = 3_000L))
    }

    @Test
    fun `clear forgets the pop-up`() {
        repeated.remember("https://a.com/watch/1", nowMs = 1_000L)
        repeated.clear()
        assertFalse(repeated.isRepeat("https://a.com/watch/1", nowMs = 2_000L))
    }
}
