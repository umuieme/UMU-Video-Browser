package com.umuieme.videowebbrowser.ui.nav

/**
 * The screens of the app. A route is a plain key; the back stack is a list of them, owned by
 * the ViewModel (see [AppNavigator]) and drawn by Navigation 3's NavDisplay.
 */
sealed interface AppRoute {

    /** First-run setup: navigation mode, theme and the first site. */
    data object Onboarding : AppRoute

    /** The grid of the user's sites. */
    data object Home : AppRoute

    /**
     * A site in the WebView.
     *
     * @param siteId the saved site, or null for an unsaved visit: a page the user typed or picked
     *   that belongs to no saved site. An unsaved visit trusts only its own domain and saves no
     *   resume page, icon or navigation mode; Back at its start lands on Home like a site.
     * @param openUrl where this visit starts: the site's last page, or its start URL (for an
     *   unsaved visit, the address). Fixed when the route is pushed, so saving a new "last page"
     *   while browsing never reloads the WebView.
     */
    data class Browser(val siteId: Long?, val openUrl: String) : AppRoute

    /** Add a site ([siteId] null) or edit one. */
    data class SiteEditor(val siteId: Long?) : AppRoute

    /** Settings opened from Home. Over a page, Settings is an overlay instead (see AppOverlay). */
    data object Settings : AppRoute

    /** The address bar opened from Home. Over a page, it is an overlay instead (see AppOverlay). */
    data object AddressBar : AppRoute

    /** Bookmarks opened from Home. Over a page, it is an overlay instead. */
    data object Bookmarks : AppRoute

    /** History opened from Home. Over a page, it is an overlay instead. */
    data object History : AppRoute

    /** The Update screen, opened by itself on Home or from Settings. Over a page, it is an overlay instead. */
    data object Update : AppRoute
}
