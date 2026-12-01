package com.umuieme.videowebbrowser.browser.policy

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumePolicyTest {

    private val home = setOf("example.com")

    @Test
    fun `page on the home domain is remembered`() {
        assertTrue(ResumePolicy.shouldRemember("https://example.com/watch?v=1", home))
    }

    @Test
    fun `subdomain of home is remembered`() {
        assertTrue(ResumePolicy.shouldRemember("https://video.example.com/a", home))
        assertTrue(ResumePolicy.shouldRemember("http://www.example.com", home))
    }

    @Test
    fun `other domain is not remembered`() {
        assertFalse(ResumePolicy.shouldRemember("https://other.org/", home))
        assertFalse(ResumePolicy.shouldRemember("https://example.com.evil.org/", home))
    }

    @Test
    fun `about blank data and intent are not remembered`() {
        assertFalse(ResumePolicy.shouldRemember("about:blank", home))
        assertFalse(ResumePolicy.shouldRemember("data:text/html,hi", home))
        assertFalse(ResumePolicy.shouldRemember("intent://example.com#Intent;end", home))
        assertFalse(ResumePolicy.shouldRemember("javascript:alert(1)", home))
    }

    @Test
    fun `empty home set remembers nothing`() {
        assertFalse(ResumePolicy.shouldRemember("https://example.com", emptySet()))
    }

    @Test
    fun `garbage is not remembered`() {
        assertFalse(ResumePolicy.shouldRemember("", home))
        assertFalse(ResumePolicy.shouldRemember("not a url", home))
    }

    @Test
    fun `multi-label suffix home domain`() {
        assertTrue(ResumePolicy.shouldRemember("https://www.bbc.co.uk/news", setOf("bbc.co.uk")))
        assertFalse(ResumePolicy.shouldRemember("https://other.co.uk/", setOf("bbc.co.uk")))
    }
}
