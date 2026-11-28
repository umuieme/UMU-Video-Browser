package com.umuieme.videowebbrowser.data

/**
 * The kinds of browsing data Settings can clear, each with its own row and confirmation.
 *
 * None of them ever touches bookmarks, saved sites, favicons, settings or the "Always allow" list.
 */
enum class ClearDataKind {
    /** Every row of the History table. */
    History,

    /** All cookies plus localStorage, IndexedDB and other site storage. Signs you out of sites. */
    CookiesAndSiteData,

    /** WebView's HTTP cache. */
    Cache,
}
