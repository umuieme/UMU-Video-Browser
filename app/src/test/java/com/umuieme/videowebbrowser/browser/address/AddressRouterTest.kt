package com.umuieme.videowebbrowser.browser.address

import com.umuieme.videowebbrowser.data.sites.Site
import org.junit.Assert.assertEquals
import org.junit.Test

class AddressRouterTest {

    private fun site(id: Long, url: String, position: Int = id.toInt()) =
        Site(id = id, name = "n$id", url = url, position = position, createdAt = 0)

    private val visit = CurrentVisit(siteId = 1, homeDomains = setOf("a.com", "a-cdn.net"))

    @Test
    fun `a current home domain opens in place`() {
        assertEquals(
            Destination.InPlace("https://www.a.com/x"),
            AddressRouter.route("https://www.a.com/x", visit, listOf(site(1, "https://a.com"))),
        )
        assertEquals(
            Destination.InPlace("https://a-cdn.net/y"),
            AddressRouter.route("https://a-cdn.net/y", visit, listOf(site(1, "https://a.com"))),
        )
    }

    @Test
    fun `an unsaved visit opens its own domain in place`() {
        assertEquals(
            Destination.InPlace("https://c.test/more"),
            AddressRouter.route("https://c.test/more", CurrentVisit(null, setOf("c.test")), emptyList()),
        )
    }

    @Test
    fun `a subdomain of a saved site opens that site`() {
        assertEquals(
            Destination.SavedSite(2, "https://video.b.com/x"),
            AddressRouter.route("https://video.b.com/x", visit, listOf(site(1, "https://a.com"), site(2, "https://b.com"))),
        )
    }

    @Test
    fun `two saved sites on one domain choose the longest start url prefix`() {
        val sites = listOf(site(1, "https://b.com", position = 0), site(2, "https://b.com/tv", position = 1))
        assertEquals(Destination.SavedSite(2, "https://b.com/tv/show"), AddressRouter.route("https://b.com/tv/show", null, sites))
        assertEquals(Destination.SavedSite(1, "https://b.com/other"), AddressRouter.route("https://b.com/other", null, sites))
    }

    @Test
    fun `with no prefix match the lowest position wins`() {
        val sites = listOf(site(1, "https://b.com/one", position = 5), site(2, "https://b.com/two", position = 2))
        assertEquals(Destination.SavedSite(2, "https://b.com/x"), AddressRouter.route("https://b.com/x", null, sites))
    }

    @Test
    fun `an unknown domain is an unsaved visit`() {
        assertEquals(
            Destination.Unsaved("https://c.test/x"),
            AddressRouter.route("https://c.test/x", visit, listOf(site(1, "https://a.com"))),
        )
    }

    @Test
    fun `from Home a saved domain opens the saved site, never in place`() {
        assertEquals(
            Destination.SavedSite(1, "https://a.com/x"),
            AddressRouter.route("https://a.com/x", null, listOf(site(1, "https://a.com"))),
        )
    }

    @Test
    fun `an address with no host is unsaved`() {
        assertEquals(Destination.Unsaved("about:blank"), AddressRouter.route("about:blank", visit, emptyList()))
    }
}
