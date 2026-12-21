package com.umuieme.videowebbrowser.data

/**
 * The user's browsing options, stored in DataStore and applied live.
 *
 * @param desktopMode send a desktop Chrome user agent instead of the WebView default.
 * @param defaultNavigationMode how the remote works on sites that have no mode of their own saved.
 * @param zoomPercent page zoom, always one of [ZoomLevels.LEVELS].
 * @param searchEngine the engine the address bar uses for text that isn't a web address.
 * @param forceDark let WebView darken pages that have no dark theme of their own.
 * @param adBlocking block requests to known ad and tracking hosts. Pop-up, redirect and `intent:`
 *   blocking do not depend on it.
 * @param autoUpdateCheck look for a new version of the app at start, at most once a day.
 */
data class BrowserSettings(
    val desktopMode: Boolean = false,
    val defaultNavigationMode: NavigationMode = NavigationMode.Pointer,
    val zoomPercent: Int = ZoomLevels.DEFAULT,
    val searchEngine: SearchEngine = SearchEngine.DEFAULT,
    val forceDark: Boolean = false,
    val adBlocking: Boolean = true,
    val autoUpdateCheck: Boolean = true,
)
