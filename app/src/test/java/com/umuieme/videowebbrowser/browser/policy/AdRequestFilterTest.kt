package com.umuieme.videowebbrowser.browser.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdRequestFilterTest {

    private val blocker = AdBlocker.parse("ads.example.com\ntracker.net".reader().buffered())
    private val exempt = setOf("tracker.net")

    private fun block(
        blocker: AdBlocker? = this.blocker,
        enabled: Boolean = true,
        host: String? = "ads.example.com",
        isMainFrame: Boolean = false,
        exemptDomains: Set<String> = emptySet(),
    ) = AdRequestFilter.shouldBlock(blocker, enabled, host, isMainFrame, exemptDomains)

    @Test
    fun `no list loaded blocks nothing`() = assertFalse(block(blocker = null))

    @Test
    fun `disabled blocks nothing even for a listed host`() = assertFalse(block(enabled = false))

    @Test
    fun `enabled blocks a listed host and its subdomains`() {
        assertTrue(block())
        assertTrue(block(host = "x.y.ads.example.com"))
    }

    @Test
    fun `unlisted hosts pass`() = assertFalse(block(host = "example.com"))

    @Test
    fun `main frame documents are left to the navigation policy`() = assertFalse(block(isMainFrame = true))

    @Test
    fun `exempt domains are never blocked`() = assertFalse(block(host = "tracker.net", exemptDomains = exempt))
}
