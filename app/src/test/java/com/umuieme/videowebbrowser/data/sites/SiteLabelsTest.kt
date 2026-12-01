package com.umuieme.videowebbrowser.data.sites

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteLabelsTest {

    @Test
    fun `default name is the host without www`() {
        assertEquals("example.com", SiteLabels.defaultName("https://www.example.com/watch?v=1"))
        assertEquals("video.example.com", SiteLabels.defaultName("https://video.example.com"))
        assertEquals("fixture.test", SiteLabels.defaultName("https://fixture.test"))
    }

    @Test
    fun `default name ignores the port and credentials`() {
        assertEquals("example.com", SiteLabels.defaultName("http://user:pw@example.com:8080/x"))
    }

    @Test
    fun `default name falls back to the trimmed input when there is no host`() {
        assertEquals("about:blank", SiteLabels.defaultName("  about:blank "))
        assertEquals("not a url", SiteLabels.defaultName("not a url"))
    }

    @Test
    fun `letter comes from the name first`() {
        assertEquals("M", SiteLabels.letter("my site", "https://example.com"))
    }

    @Test
    fun `letter uses the default name when the name is blank`() {
        assertEquals("E", SiteLabels.letter("   ", "https://www.example.com"))
        assertEquals("E", SiteLabels.letter("", "https://www.example.com"))
    }

    @Test
    fun `letter skips leading symbols and accepts digits`() {
        assertEquals("T", SiteLabels.letter("--tv", "https://x.com"))
        assertEquals("9", SiteLabels.letter("9gag", "https://x.com"))
    }

    @Test
    fun `letter is a question mark when nothing usable`() {
        assertEquals("?", SiteLabels.letter("!!!", "https://x.com"))
    }

    @Test
    fun `tile colour index is stable and pinned to FNV-1a`() {
        // Pinned values: the definition must never change, or tiles would change colour on update.
        assertEquals(6, SiteLabels.tileColorIndex("https://example.com", 8))
        assertEquals(4, SiteLabels.tileColorIndex("https://www.bbc.co.uk/news", 8))
    }

    @Test
    fun `subdomains share the colour of the registrable domain`() {
        val base = SiteLabels.tileColorIndex("https://example.com", 8)
        assertEquals(base, SiteLabels.tileColorIndex("https://www.example.com/a", 8))
        assertEquals(base, SiteLabels.tileColorIndex("http://video.example.com", 8))
    }

    @Test
    fun `index stays inside the palette`() {
        val urls = listOf("https://a.com", "https://b.org", "https://c.net", "https://d.io", "not a url", "")
        for (palette in listOf(1, 2, 8, 13)) {
            for (url in urls) {
                val index = SiteLabels.tileColorIndex(url, palette)
                assertTrue("$url / $palette -> $index", index in 0 until palette)
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `palette size must be positive`() {
        SiteLabels.tileColorIndex("https://example.com", 0)
    }
}
