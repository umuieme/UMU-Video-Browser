package com.umuieme.videowebbrowser.browser.policy

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeDomainsTest {

    @Test
    fun `same domain gives one entry`() {
        assertEquals(setOf("example.com"), HomeDomains.initial("https://example.com", "https://www.example.com/deep"))
    }

    @Test
    fun `resume url on a redirect domain is added`() {
        assertEquals(
            setOf("example.com", "cdn.net"),
            HomeDomains.initial("https://example.com", "https://video.cdn.net/p"),
        )
    }

    @Test
    fun `unparsable open url adds nothing`() {
        assertEquals(setOf("example.com"), HomeDomains.initial("https://example.com", "garbage"))
        assertEquals(setOf("example.com"), HomeDomains.initial("https://example.com", "about:blank"))
    }

    @Test
    fun `unparsable site url still keeps the open url domain`() {
        assertEquals(setOf("example.com"), HomeDomains.initial("about:blank", "https://example.com/x"))
    }

    @Test
    fun `both unparsable gives an empty set`() {
        assertEquals(emptySet<String>(), HomeDomains.initial("about:blank", "about:blank#b"))
    }
}
