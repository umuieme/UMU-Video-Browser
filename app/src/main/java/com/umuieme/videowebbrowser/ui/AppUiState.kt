package com.umuieme.videowebbrowser.ui

import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.ui.nav.AppRoute

/** Everything the UI draws, in one place. AppRoot switches on it. */
sealed interface AppUiState {

    /** Settings and the sites table are still being read, and the legacy migration is running. */
    data object Loading : AppUiState

    /**
     * @param backStack the screens, last one on top (see AppNavigator). Part of the state, so
     *   the ViewModel is the single source of truth for which screen is showing.
     * @param sites the user's sites in grid order.
     * @param settings the saved browsing options (desktop site, D-pad mode, zoom).
     * @param themeMode the chosen colour scheme.
     * @param overlay the menu or Settings drawn over a page. It's part of this state, not a
     *   separate route, so opening it never takes the WebView out of composition (which would
     *   destroy it and lose the page and the video position).
     * @param focusSiteId a site whose tile Home should focus once (after saving it), or null.
     * @param editorError why the site editor's last save was rejected, or null.
     * @param onboardingError why the last "Open" in onboarding was rejected, or null.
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
    ) : AppUiState
}
