package com.umuieme.videowebbrowser.data

/**
 * The user's browsing options, stored in DataStore and applied live.
 *
 * @param desktopMode send a desktop Chrome user agent instead of the WebView default.
 * @param dpadMode pass arrows and OK to the page instead of driving the pointer.
 * @param zoomPercent page zoom, always one of [ZoomLevels.LEVELS].
 */
data class BrowserSettings(
    val desktopMode: Boolean = false,
    val dpadMode: Boolean = false,
    val zoomPercent: Int = ZoomLevels.DEFAULT,
)
