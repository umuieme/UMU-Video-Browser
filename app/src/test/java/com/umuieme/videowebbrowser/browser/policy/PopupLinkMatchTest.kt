package com.umuieme.videowebbrowser.browser.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupLinkMatchTest {

    @Test
    fun `equal urls match`() {
        assertTrue(PopupLinkMatch.isLinkClick("https://a.com/x?y=1", "https://a.com/x?y=1"))
    }

    @Test
    fun `fragment is ignored`() {
        assertTrue(PopupLinkMatch.isLinkClick("https://a.com/x#top", "https://a.com/x"))
    }

    @Test
    fun `empty path equals slash`() {
        assertTrue(PopupLinkMatch.isLinkClick("https://a.com", "https://a.com/"))
        assertTrue(PopupLinkMatch.isLinkClick("https://a.com?q=1", "https://a.com/?q=1"))
    }

    @Test
    fun `scheme and host case are ignored`() {
        assertTrue(PopupLinkMatch.isLinkClick("HTTPS://A.Com/x", "https://a.com/x"))
    }

    @Test
    fun `path case matters`() {
        assertFalse(PopupLinkMatch.isLinkClick("https://a.com/X", "https://a.com/x"))
    }

    @Test
    fun `different query or path does not match`() {
        assertFalse(PopupLinkMatch.isLinkClick("https://a.com/x?y=1", "https://a.com/x?y=2"))
        assertFalse(PopupLinkMatch.isLinkClick("https://a.com/x", "https://a.com/x/"))
    }

    @Test
    fun `missing or non-http anchor never matches`() {
        assertFalse(PopupLinkMatch.isLinkClick("https://a.com/x", null))
        assertFalse(PopupLinkMatch.isLinkClick("https://a.com/x", "javascript:void(0)"))
        assertFalse(PopupLinkMatch.isLinkClick("javascript:void(0)", "javascript:void(0)"))
    }

    @Test
    fun `same page compares with the current url`() {
        assertTrue(PopupLinkMatch.isSamePage("https://a.com/watch#x", "https://a.com/watch"))
        assertFalse(PopupLinkMatch.isSamePage("https://a.com/other", "https://a.com/watch"))
        assertFalse(PopupLinkMatch.isSamePage("https://a.com/watch", null))
        assertFalse(PopupLinkMatch.isSamePage("https://a.com/watch", "about:blank"))
    }
}
