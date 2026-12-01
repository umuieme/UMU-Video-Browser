package com.umuieme.videowebbrowser.data.sites

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FaviconRulesTest {

    @Test
    fun `first icon is always stored`() {
        assertTrue(FaviconRules.shouldReplace(16, null, savedThisVisit = false))
        assertTrue(FaviconRules.shouldReplace(16, null, savedThisVisit = true))
    }

    @Test
    fun `larger icon replaces`() {
        assertTrue(FaviconRules.shouldReplace(192, 16, savedThisVisit = false))
        assertTrue(FaviconRules.shouldReplace(192, 16, savedThisVisit = true))
    }

    @Test
    fun `same size replaces once per visit so a changed icon still redraws`() {
        assertTrue(FaviconRules.shouldReplace(64, 64, savedThisVisit = false))
        assertFalse(FaviconRules.shouldReplace(64, 64, savedThisVisit = true))
    }

    @Test
    fun `smaller icon never replaces`() {
        assertFalse(FaviconRules.shouldReplace(16, 192, savedThisVisit = false))
        assertFalse(FaviconRules.shouldReplace(16, 192, savedThisVisit = true))
    }

    @Test
    fun `empty icon is rejected`() {
        assertFalse(FaviconRules.shouldReplace(0, null, savedThisVisit = false))
        assertFalse(FaviconRules.shouldReplace(-1, 32, savedThisVisit = false))
    }
}
