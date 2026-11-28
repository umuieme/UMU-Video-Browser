package com.umuieme.videowebbrowser.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umuieme.videowebbrowser.VideoWebBrowserApp
import com.umuieme.videowebbrowser.browser.policy.ResumePolicy
import com.umuieme.videowebbrowser.browser.policy.SitePermissions
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.ZoomLevels
import com.umuieme.videowebbrowser.data.sites.LegacyHomeUrlMigration
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.data.sites.SiteInputResult
import com.umuieme.videowebbrowser.data.sites.SiteInputValidator
import com.umuieme.videowebbrowser.data.sites.SitesRepository
import com.umuieme.videowebbrowser.ui.nav.AppNavigator
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The app's single ViewModel. Combines the saved settings and the sites table with the screen
 * state it owns (back stack, overlay, form errors) into one [AppUiState], and handles every
 * user action. It survives configuration changes; the Activity and Compose UI don't.
 */
class BrowserViewModel(
    private val settings: SettingsRepository,
    private val sites: SitesRepository,
    private val legacyMigration: LegacyHomeUrlMigration,
) : ViewModel() {

    /** The part of the UI state that lives only here (not in a database). Null stack = still starting. */
    private data class Local(
        val backStack: List<AppRoute>? = null,
        val overlay: AppOverlay = AppOverlay.None,
        val focusSiteId: Long? = null,
        val editorError: SiteInputError? = null,
        val onboardingError: SiteInputError? = null,
    )

    private val local = MutableStateFlow(Local())

    val uiState: StateFlow<AppUiState> =
        combine(local, sites.sites, settings.browserSettings, settings.themeMode) { state, siteList, browserSettings, theme ->
            val stack = state.backStack
            if (stack == null) {
                AppUiState.Loading
            } else {
                AppUiState.Ready(
                    backStack = stack,
                    sites = siteList,
                    settings = browserSettings,
                    themeMode = theme,
                    overlay = state.overlay,
                    focusSiteId = state.focusSiteId,
                    editorError = state.editorError,
                    onboardingError = state.onboardingError,
                )
            }
        }.stateIn(
            scope = viewModelScope,
            // Stop reading the stores 5 s after the UI stops collecting (app in background);
            // the last value is kept, so returning to the app never flashes Loading again.
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = AppUiState.Loading,
        )

    // The last page saved per visit, so the same URL reported twice (page finished and history
    // update) is written once.
    private var lastRemembered: Pair<Long, String>? = null

    init {
        viewModelScope.launch {
            // The migration first: a user who still has the old single site must start on Home.
            legacyMigration.run()
            val done = settings.onboardingDone.first()
            local.update { it.copy(backStack = AppNavigator.startStack(done)) }
        }
    }

    // "Allow once" domains. In memory only: kept across configuration changes (the ViewModel
    // survives those), forgotten when the process ends. That is the "session".
    private val allowedOnce = MutableStateFlow<Set<String>>(emptySet())

    /**
     * The user's per-site choices for the navigation policy. Started eagerly (not
     * WhileSubscribed) so the allowlist is already read from disk by the time the user clicks
     * the first link; it's a tiny set, so keeping it hot costs nothing.
     */
    val sitePermissions: StateFlow<SitePermissions> =
        combine(settings.allowedDomains, allowedOnce) { allowlist, once -> SitePermissions(allowlist, once) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, SitePermissions())

    /**
     * The user answered "Allow once" ([always] = false) or "Always allow" for [domain]. The
     * domain is added to the session set in both cases, so it applies immediately even before
     * DataStore finishes writing.
     */
    fun allowSite(domain: String, always: Boolean) {
        allowedOnce.update { it + domain }
        if (always) viewModelScope.launch { settings.addAllowedDomain(domain) }
    }

    // ---- Navigation ------------------------------------------------------------------------

    private val currentStack: List<AppRoute>? get() = local.value.backStack
    private val topRoute: AppRoute? get() = currentStack?.last()

    /**
     * Replaces the back stack. Form errors belong to the screen that showed them, and the menu
     * and Settings overlays only exist over a page, so both reset when the screen changes.
     */
    private fun setStack(stack: List<AppRoute>, focusSiteId: Long? = null) {
        local.update { state ->
            state.copy(
                backStack = stack,
                overlay = if (stack.last() is AppRoute.Browser) state.overlay else AppOverlay.None,
                focusSiteId = focusSiteId,
                editorError = null,
                onboardingError = null,
            )
        }
    }

    /** Back from a route that has no handling of its own (the editor, Settings from Home). */
    fun navigateBack() {
        currentStack?.let { setStack(AppNavigator.pop(it)) }
    }

    /** Opens [siteId] on its last page (or its start page) and marks it as the last opened. */
    fun openSite(siteId: Long) {
        viewModelScope.launch {
            val site = sites.site(siteId) ?: return@launch
            val stack = currentStack ?: return@launch
            sites.markOpened(siteId)
            lastRemembered = null
            setStack(AppNavigator.openSite(stack, site))
        }
    }

    /** Back to the Home grid from wherever the user is. */
    fun showHome() {
        currentStack?.let { setStack(AppNavigator.toHome(it)) }
    }

    fun openAddSite() = push(AppRoute.SiteEditor(siteId = null))

    fun openEditSite(siteId: Long) = push(AppRoute.SiteEditor(siteId))

    private fun push(route: AppRoute) {
        currentStack?.let { setStack(AppNavigator.push(it, route)) }
    }

    /** Home asks for its focus request to be forgotten once it has been applied. */
    fun onFocusHandled() {
        local.update { it.copy(focusSiteId = null) }
    }

    /**
     * Hold Back detected. On a page it toggles the menu; on Home it opens Settings (the page menu
     * has nothing to act on there); on any other screen it does nothing.
     */
    fun onMenuRequested() {
        when (topRoute) {
            is AppRoute.Browser -> local.update { it.copy(overlay = OverlayNavigator.onHoldBack(it.overlay)) }
            AppRoute.Home -> push(AppRoute.Settings)
            else -> Unit
        }
    }

    /** Short Back while the menu or Settings is open over a page: close one level. */
    fun onOverlayBack() = local.update { it.copy(overlay = OverlayNavigator.onBack(it.overlay)) }

    /** Settings: an overlay over a page (menu row), or the Settings route from Home. */
    fun openSettings() {
        when (topRoute) {
            is AppRoute.Browser -> local.update { it.copy(overlay = OverlayNavigator.openSettings()) }
            AppRoute.Home -> push(AppRoute.Settings)
            else -> Unit
        }
    }

    fun closeOverlay() = local.update { it.copy(overlay = AppOverlay.None) }

    // ---- Sites -----------------------------------------------------------------------------

    /**
     * Validates and stores a site from the editor: adds one when [siteId] is null, otherwise edits
     * it. On success returns to Home with the saved tile focused; otherwise the error is shown.
     */
    fun saveSite(siteId: Long?, name: String, url: String) {
        viewModelScope.launch {
            val existing = sites.sites.first()
            when (val result = SiteInputValidator.validate(name, url, existing, editingId = siteId)) {
                is SiteInputResult.Invalid -> local.update { it.copy(editorError = result.error) }
                is SiteInputResult.Valid -> {
                    val savedId = if (siteId == null) {
                        sites.add(result.name, result.url).id
                    } else {
                        sites.update(siteId, result.name, result.url)
                        siteId
                    }
                    lastRemembered = null
                    val stack = currentStack ?: return@launch
                    setStack(AppNavigator.pop(stack), focusSiteId = savedId)
                }
            }
        }
    }

    /** The user edited the editor's fields, so a stale error shouldn't stay on screen. */
    fun clearEditorError() = local.update { it.copy(editorError = null) }

    fun deleteSite(siteId: Long) {
        viewModelScope.launch { sites.delete(siteId) }
    }

    /** Stores the new grid order after "Move". */
    fun reorderSites(ids: List<Long>) {
        viewModelScope.launch { sites.reorder(ids) }
    }

    /**
     * A page of [siteId] finished loading or changed its URL. Saved as the resume page when it
     * is on one of the site's [homeDomains] and different from the last one saved.
     */
    fun onPageVisited(siteId: Long, url: String, homeDomains: Set<String>) {
        if (!ResumePolicy.shouldRemember(url, homeDomains)) return
        if (lastRemembered == siteId to url) return
        lastRemembered = siteId to url
        viewModelScope.launch { sites.rememberPage(siteId, url) }
    }

    /** The WebView reported an icon for [siteId]; the repository keeps the larger one. */
    fun onFavicon(siteId: Long, icon: Bitmap) {
        viewModelScope.launch { sites.saveFavicon(siteId, icon) }
    }

    // ---- Onboarding ------------------------------------------------------------------------

    /** Step 1: saved at once as the D-pad mode setting, so a killed app keeps the choice. */
    fun chooseNavigationMode(dpad: Boolean) = setDPadMode(dpad)

    /** Step 2: saved at once; the whole app recolours because the theme comes from the state. */
    fun chooseTheme(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    /**
     * Step 3: validates the first site, stores it, marks onboarding done and opens the site with
     * Home underneath. An invalid address keeps the user on the step with an error.
     */
    fun finishOnboarding(name: String, url: String) {
        viewModelScope.launch {
            val existing = sites.sites.first()
            when (val result = SiteInputValidator.validate(name, url, existing)) {
                is SiteInputResult.Invalid -> local.update { it.copy(onboardingError = result.error) }
                is SiteInputResult.Valid -> {
                    val site = sites.add(result.name, result.url)
                    sites.markOpened(site.id)
                    settings.setOnboardingDone(true)
                    lastRemembered = null
                    setStack(AppNavigator.finishOnboarding(site))
                }
            }
        }
    }

    fun clearOnboardingError() = local.update { it.copy(onboardingError = null) }

    // ---- Settings --------------------------------------------------------------------------

    fun setDesktopMode(enabled: Boolean) {
        viewModelScope.launch { settings.setDesktopMode(enabled) }
    }

    fun setDPadMode(enabled: Boolean) {
        viewModelScope.launch { settings.setDPadMode(enabled) }
    }

    /** Remembers how the remote works on [siteId] (menu toggle, or hold OK in D-pad mode). */
    fun setSiteNavigationMode(siteId: Long, mode: NavigationMode) {
        viewModelScope.launch { sites.setNavigationMode(siteId, mode) }
    }

    fun zoomIn() = setZoom(ZoomLevels::next)

    fun zoomOut() = setZoom(ZoomLevels::previous)

    fun resetZoom() {
        viewModelScope.launch { settings.setZoomPercent(ZoomLevels.DEFAULT) }
    }

    /** Removes [domain] from the "Always allow" list; the guard sees it on the next navigation. */
    fun removeAllowedDomain(domain: String) {
        viewModelScope.launch { settings.removeAllowedDomain(domain) }
    }

    private fun setZoom(step: (Int) -> Int) {
        val current = (uiState.value as? AppUiState.Ready)?.settings?.zoomPercent ?: ZoomLevels.DEFAULT
        viewModelScope.launch { settings.setZoomPercent(step(current)) }
    }

    companion object {
        /**
         * Tells ViewModelProvider how to build this ViewModel. The framework creates ViewModels
         * itself (so it can keep them across recreation), so constructor arguments must come
         * through a factory. Here the factory pulls them from the AppContainer.
         */
        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as VideoWebBrowserApp).container
                BrowserViewModel(
                    container.settingsRepository,
                    container.sitesRepository,
                    container.legacyHomeUrlMigration,
                )
            }
        }
    }
}
