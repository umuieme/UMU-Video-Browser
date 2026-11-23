package com.umuieme.videowebbrowser.ui

import com.umuieme.videowebbrowser.browser.UrlError
import com.umuieme.videowebbrowser.data.BrowserSettings

/** Which screen the app shows. Exactly one of these at a time; AppRoot switches on it. */
sealed interface BrowserUiState {
    /** Settings are still being read from disk (a few milliseconds at startup). */
    data object Loading : BrowserUiState

    /**
     * Ask for the site URL: on first run, or when the user chose "Change site".
     *
     * @param error set after an invalid submission.
     * @param currentUrl the saved URL when changing site (prefills the field), null on first run.
     *   Non-null also means Back can return to the browser.
     */
    data class NeedsSetup(
        val error: UrlError? = null,
        val currentUrl: String? = null,
    ) : BrowserUiState {
        val canCancel: Boolean get() = currentUrl != null
    }

    /**
     * A home URL is saved; show it in the WebView.
     *
     * @param settings the saved browsing options (desktop site, D-pad mode, zoom).
     * @param overlay the menu or Settings drawn over the page. It's part of this state, not a
     *   separate screen, so opening it never takes the WebView out of composition (which would
     *   destroy it and lose the page and the video position).
     */
    data class Browsing(
        val url: String,
        val settings: BrowserSettings = BrowserSettings(),
        val overlay: AppOverlay = AppOverlay.None,
    ) : BrowserUiState
}
