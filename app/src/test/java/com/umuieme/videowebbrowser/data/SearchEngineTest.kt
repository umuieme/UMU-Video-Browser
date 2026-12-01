package com.umuieme.videowebbrowser.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchEngineTest {

    @Test
    fun `each engine builds its results url`() {
        assertEquals("https://www.google.com/search?q=cats+and+dogs", SearchEngine.Google.searchUrl("cats and dogs"))
        assertEquals("https://duckduckgo.com/?q=cats+and+dogs", SearchEngine.DuckDuckGo.searchUrl("cats and dogs"))
        assertEquals("https://www.bing.com/search?q=cats+and+dogs", SearchEngine.Bing.searchUrl("cats and dogs"))
        assertEquals("https://search.brave.com/search?q=cats+and+dogs", SearchEngine.Brave.searchUrl("cats and dogs"))
    }

    @Test
    fun `special characters are encoded for every engine`() {
        SearchEngine.entries.forEach { engine ->
            assertTrue(engine.name, engine.searchUrl("c++ & rust").endsWith("q=c%2B%2B+%26+rust"))
        }
    }

    @Test
    fun `every template is https and has one placeholder`() {
        SearchEngine.entries.forEach { engine ->
            assertTrue(engine.name, engine.template.startsWith("https://"))
            assertEquals(engine.name, 1, engine.template.split("%s").size - 1)
        }
    }

    @Test
    fun `the default is DuckDuckGo`() {
        assertEquals(SearchEngine.DuckDuckGo, SearchEngine.DEFAULT)
    }

    @Test
    fun `fromStored parses names and falls back to the default`() {
        SearchEngine.entries.forEach { assertEquals(it, SearchEngine.fromStored(it.name)) }
        assertEquals(SearchEngine.DEFAULT, SearchEngine.fromStored(null))
        assertEquals(SearchEngine.DEFAULT, SearchEngine.fromStored("Altavista"))
    }
}
