package com.umuieme.videowebbrowser.browser.address

import com.umuieme.videowebbrowser.browser.policy.NavigationPolicy
import com.umuieme.videowebbrowser.data.sites.Site

/**
 * The visit currently on screen.
 *
 * @param siteId the saved site being visited, or null for an unsaved visit.
 * @param homeDomains the registrable domains that count as the visit's own (the site plus the
 *   domains its loads redirected to).
 */
data class CurrentVisit(val siteId: Long?, val homeDomains: Set<String>)

/** Where an address the user chose should open. */
sealed interface Destination {

    /** In the WebView that is already showing, keeping its page history. */
    data class InPlace(val url: String) : Destination

    /** In the saved site [siteId], replacing the current visit. */
    data class SavedSite(val siteId: Long, val url: String) : Destination

    /** In a new visit that belongs to no saved site. */
    data class Unsaved(val url: String) : Destination
}

/** Decides which visit an address opens in. Pure Kotlin. */
object AddressRouter {

    /**
     * 1. On a visit whose home domains include the address's domain: [Destination.InPlace].
     * 2. On the domain of a saved site: that site. With several, the one whose start URL is the
     *    longest prefix of [url] wins, then the lowest grid position.
     * 3. Otherwise an unsaved visit.
     *
     * @param current the visit on screen, or null when none is (the address came from Home).
     */
    fun route(url: String, current: CurrentVisit?, sites: List<Site>): Destination {
        val domain = NavigationPolicy.domainOf(url) ?: return Destination.Unsaved(url)
        if (current != null && domain in current.homeDomains) return Destination.InPlace(url)

        val site = sites
            .filter { NavigationPolicy.domainOf(it.url) == domain }
            .sortedWith(compareByDescending<Site> { prefixLength(it.url, url) }.thenBy { it.position }.thenBy { it.id })
            .firstOrNull()
        return if (site != null) Destination.SavedSite(site.id, url) else Destination.Unsaved(url)
    }

    /** Length of [start] (without a trailing slash) when [url] begins with it, otherwise 0. */
    private fun prefixLength(start: String, url: String): Int {
        val trimmed = start.trimEnd('/')
        return if (url.startsWith(trimmed)) trimmed.length else 0
    }
}
