package com.umuieme.videowebbrowser.data.sites

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaviconRulesTest {

    @Test
    fun `first icon is always stored`() {
        assertTrue(FaviconRules.shouldReplace(16, null))
    }

    @Test
    fun `larger icon replaces`() {
        assertTrue(FaviconRules.shouldReplace(192, 16))
    }

    @Test
    fun `same size replaces so a changed icon redraws`() {
        assertTrue(FaviconRules.shouldReplace(64, 64))
    }

    @Test
    fun `smaller icon never replaces`() {
        assertFalse(FaviconRules.shouldReplace(16, 192))
    }

    @Test
    fun `empty icon is rejected`() {
        assertFalse(FaviconRules.shouldReplace(0, null))
        assertFalse(FaviconRules.shouldReplace(-1, 32))
    }
}
