package com.umuieme.videowebbrowser.data

/**
 * The user's browsing options, stored in DataStore and applied live.
 *
 * @param desktopMode send a desktop Chrome user agent instead of the WebView default.
 * @param dpadMode the default navigation mode for sites without their own saved one (true = D-pad, false = pointer).
 * @param zoomPercent page zoom, always one of [ZoomLevels.LEVELS].
 */
data class BrowserSettings(
    val desktopMode: Boolean = false,
    val dpadMode: Boolean = false,
    val zoomPercent: Int = ZoomLevels.DEFAULT,
)
