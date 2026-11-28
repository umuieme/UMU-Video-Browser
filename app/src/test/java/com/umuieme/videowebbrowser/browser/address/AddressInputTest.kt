package com.umuieme.videowebbrowser.browser.address

import com.umuieme.videowebbrowser.data.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class AddressInputTest {

    private fun search(url: String, query: String) = AddressAction.Search(url, query)

    @Test
    fun `a domain becomes an https address`() {
        assertEquals(AddressAction.Navigate("https://example.com"), AddressInput.parse("example.com"))
    }

    @Test
    fun `an address with a path and an explicit scheme is kept`() {
        assertEquals(AddressAction.Navigate("http://example.com/x?y=1"), AddressInput.parse("http://example.com/x?y=1"))
    }

    @Test
    fun `localhost with a port and an IP address are addresses`() {
        assertEquals(AddressAction.Navigate("https://localhost:8080"), AddressInput.parse("localhost:8080"))
        assertEquals(AddressAction.Navigate("https://192.168.1.20/x"), AddressInput.parse("192.168.1.20/x"))
    }

    @Test
    fun `a single word is a search`() {
        assertEquals(
            search("https://duckduckgo.com/?q=cats", "cats"),
            AddressInput.parse("cats"),
        )
        assertEquals(search("https://duckduckgo.com/?q=youtube", "youtube"), AddressInput.parse("youtube"))
    }

    @Test
    fun `text with spaces is a search with plus signs`() {
        assertEquals(
            search("https://duckduckgo.com/?q=cats+and+dogs", "cats and dogs"),
            AddressInput.parse("cats and dogs"),
        )
    }

    @Test
    fun `an address with a space is a search`() {
        val action = AddressInput.parse("http://x.org/a b") as AddressAction.Search
        assertEquals("http://x.org/a b", action.query)
    }

    @Test
    fun `special characters in a search are encoded`() {
        assertEquals(
            search("https://duckduckgo.com/?q=c%2B%2B+%26+rust", "c++ & rust"),
            AddressInput.parse("c++ & rust"),
        )
    }

    @Test
    fun `other schemes are unsupported`() {
        listOf("javascript:alert(1)", "intent://x", "file:///sdcard", "about:blank", "data:text/html,hi").forEach {
            assertEquals(it, AddressAction.Unsupported, AddressInput.parse(it))
        }
    }

    @Test
    fun `blank text is blank`() {
        assertEquals(AddressAction.Blank, AddressInput.parse(""))
        assertEquals(AddressAction.Blank, AddressInput.parse("   "))
    }

    @Test
    fun `surrounding spaces are ignored`() {
        assertEquals(AddressAction.Navigate("https://example.com"), AddressInput.parse("  example.com "))
    }

    @Test
    fun `the chosen engine builds the search url`() {
        assertEquals(
            search("https://www.google.com/search?q=cats", "cats"),
            AddressInput.parse("cats", SearchEngine.Google),
        )
        assertEquals(
            search("https://www.bing.com/search?q=cats+and+dogs", "cats and dogs"),
            AddressInput.parse("cats and dogs", SearchEngine.Bing),
        )
    }

    @Test
    fun `the engine does not change how addresses are read`() {
        assertEquals(AddressAction.Navigate("https://example.com"), AddressInput.parse("example.com", SearchEngine.Bing))
    }
}
