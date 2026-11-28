package com.umuieme.videowebbrowser.browser.address

import com.umuieme.videowebbrowser.browser.UrlError
import com.umuieme.videowebbrowser.browser.UrlNormalizer
import com.umuieme.videowebbrowser.browser.UrlResult
import com.umuieme.videowebbrowser.data.SearchEngine

/** What pressing Go in the address bar does with the typed text. */
sealed interface AddressAction {

    /** Nothing was typed. */
    data object Blank : AddressAction

    /** Open the web address [url] (http or https). */
    data class Navigate(val url: String) : AddressAction

    /** Search for [query]; [url] is the results page. */
    data class Search(val url: String, val query: String) : AddressAction

    /** An explicit scheme other than http(s), e.g. `javascript:`. Never loaded. */
    data object Unsupported : AddressAction
}

/**
 * Decides whether address bar text is a web address or a search. Pure Kotlin: it wraps
 * [UrlNormalizer] and adds the search fallback.
 */
object AddressInput {

    /**
     * - blank: [AddressAction.Blank];
     * - contains whitespace: a search (no address has spaces);
     * - a valid address (`example.com`, `localhost:8080`, `https://...`): navigate;
     * - another scheme (`javascript:`, `intent:`, `file:`, `about:`): unsupported, so the address
     *   bar can never run a `javascript:` URL;
     * - anything else (`youtube`, `cats`): a search with [engine].
     */
    fun parse(text: String, engine: SearchEngine = SearchEngine.DEFAULT): AddressAction {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return AddressAction.Blank
        if (trimmed.any { it.isWhitespace() }) return search(trimmed, engine)
        return when (val result = UrlNormalizer.normalize(trimmed)) {
            is UrlResult.Valid -> AddressAction.Navigate(result.url)
            is UrlResult.Invalid ->
                if (result.error == UrlError.UNSUPPORTED_SCHEME) AddressAction.Unsupported else search(trimmed, engine)
        }
    }

    private fun search(query: String, engine: SearchEngine) = AddressAction.Search(engine.searchUrl(query), query)
}
