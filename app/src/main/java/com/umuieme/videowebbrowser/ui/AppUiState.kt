package com.umuieme.videowebbrowser.ui

import com.umuieme.videowebbrowser.browser.address.Suggestion
import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.data.ClearDataKind
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.history.HistoryEntry
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import com.umuieme.videowebbrowser.update.UpdateStatus

/** Why the address bar refused its text. */
enum class AddressError { UNSUPPORTED_SCHEME }

/**
 * A request to load [url] in the WebView that is already showing. One-shot: [token] is new for
 * every request, so the screen that performs it can tell a new request from a recomposition.
 */
data class PendingLoad(val token: Long, val url: String)

/** Everything the UI draws, in one place. AppRoot switches on it. */
sealed interface AppUiState {

    /** Settings and the sites table are still being read, and the legacy migration is running. */
    data object Loading : AppUiState

    /**
     * @param backStack the screens, last one on top (see AppNavigator). Part of the state, so
     *   the ViewModel is the single source of truth for which screen is showing.
     * @param sites the user's sites in grid order.
     * @param settings the saved browsing options (desktop site, default navigation mode, zoom, search engine, force dark, ad blocking).
     * @param themeMode the chosen colour scheme.
     * @param overlay the menu, or a screen it opens, drawn over a page. It's part of this state, not a
     *   separate route, so opening it never takes the WebView out of composition (which would
     *   destroy it and lose the page and the video position).
     * @param focusSiteId a site whose tile Home should focus once (after saving it), or null.
     * @param editorError why the site editor's last save was rejected, or null.
     * @param onboardingError why the last "Open" in onboarding was rejected, or null.
     * @param bookmarks every bookmark, newest first.
     * @param history the history list, newest first. Null while History isn't showing or its first
     *   read is still pending, so the screen can tell "loading" from "no history".
     * @param addressSuggestions the address bar's ranked suggestions. Empty unless it is showing.
     * @param addressError why the address bar refused its last text, or null.
     * @param currentUrl the page the visit on screen last reported, or null off a page.
     * @param pendingLoad an address for the showing WebView to load, or null.
     * @param visitNavigationMode the navigation mode chosen on an unsaved visit, or null for the
     *   default. Forgotten when the visit ends.
     * @param clearedData the kinds of data cleared since Settings was opened; the rows show "Cleared"
     *   for them. Forgotten when Settings closes.
     * @param updateStatus what is known about a newer version of the app, or null if this build
     *   can't update itself (Settings then hides the update rows).
     */
    data class Ready(
        val backStack: List<AppRoute>,
        val sites: List<Site>,
        val settings: BrowserSettings,
        val themeMode: ThemeMode,
        val overlay: AppOverlay = AppOverlay.None,
        val focusSiteId: Long? = null,
        val editorError: SiteInputError? = null,
        val onboardingError: SiteInputError? = null,
        val bookmarks: List<Bookmark> = emptyList(),
        val history: List<HistoryEntry>? = null,
        val addressSuggestions: List<Suggestion> = emptyList(),
        val addressError: AddressError? = null,
        val currentUrl: String? = null,
        val pendingLoad: PendingLoad? = null,
        val visitNavigationMode: NavigationMode? = null,
        val clearedData: Set<ClearDataKind> = emptySet(),
        val updateStatus: UpdateStatus? = null,
    ) : AppUiState
}
