package com.umuieme.videowebbrowser.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.umuieme.videowebbrowser.VideoWebBrowserApp
import com.umuieme.videowebbrowser.browser.address.AddressAction
import com.umuieme.videowebbrowser.browser.address.AddressInput
import com.umuieme.videowebbrowser.browser.BrowsingDataCleaner
import com.umuieme.videowebbrowser.browser.address.AddressRouter
import com.umuieme.videowebbrowser.browser.address.CurrentVisit
import com.umuieme.videowebbrowser.browser.address.Destination
import com.umuieme.videowebbrowser.browser.address.SUGGESTION_LIMIT
import com.umuieme.videowebbrowser.browser.address.Suggestion
import com.umuieme.videowebbrowser.browser.address.SuggestionRanker
import com.umuieme.videowebbrowser.browser.policy.HomeDomains
import com.umuieme.videowebbrowser.browser.policy.NavigationPolicy
import com.umuieme.videowebbrowser.browser.policy.ResumePolicy
import com.umuieme.videowebbrowser.browser.policy.SitePermissions
import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.data.ClearDataKind
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.ZoomLevels
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.bookmarks.BookmarksRepository
import com.umuieme.videowebbrowser.data.history.HistoryEntry
import com.umuieme.videowebbrowser.data.history.HistoryRepository
import com.umuieme.videowebbrowser.data.sites.DevSitesSeeder
import com.umuieme.videowebbrowser.data.sites.LegacyHomeUrlMigration
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.data.sites.SiteInputResult
import com.umuieme.videowebbrowser.data.sites.SiteInputValidator
import com.umuieme.videowebbrowser.data.sites.SitesRepository
import com.umuieme.videowebbrowser.ui.nav.AppNavigator
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import com.umuieme.videowebbrowser.update.AppUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The app's single ViewModel. Combines the saved settings, the sites table, bookmarks and the
 * screen state it owns (back stack, overlay, form errors) into one [AppUiState], and handles every
 * user action. It survives configuration changes; the Activity and Compose UI don't.
 */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class BrowserViewModel(
    private val settings: SettingsRepository,
    private val sites: SitesRepository,
    private val legacyMigration: LegacyHomeUrlMigration,
    private val history: HistoryRepository,
    private val bookmarks: BookmarksRepository,
    private val dataCleaner: BrowsingDataCleaner,
    /** Debug builds only (see [DevSitesSeeder]); null in release builds and tests. */
    private val devSites: DevSitesSeeder? = null,
    /** Null in builds that can't update themselves (debug, Google Play). */
    private val updater: AppUpdater? = null,
) : ViewModel() {

    /** The part of the UI state that lives only here (not in a database). Null stack = still starting. */
    private data class Local(
        val backStack: List<AppRoute>? = null,
        val overlay: AppOverlay = AppOverlay.None,
        val focusSiteId: Long? = null,
        val editorError: SiteInputError? = null,
        val onboardingError: SiteInputError? = null,
        val addressError: AddressError? = null,
        val currentUrl: String? = null,
        val pendingLoad: PendingLoad? = null,
        val visitNavigationMode: NavigationMode? = null,
        val clearedData: Set<ClearDataKind> = emptySet(),
    ) {
        /** True while [kind] is on screen, as an overlay over a page or as a route. */
        fun shows(kind: AppOverlay, route: AppRoute): Boolean {
            val top = backStack?.last()
            return top == route || (top is AppRoute.Browser && overlay == kind)
        }

        /** Shows [newOverlay]; the "Cleared" marks belong to one Settings visit, so leaving Settings drops them. */
        fun withOverlay(newOverlay: AppOverlay) =
            copy(overlay = newOverlay, clearedData = if (newOverlay == AppOverlay.Settings) clearedData else emptySet())
    }

    /** What the databases and DataStore hold, as one value for the final combine. */
    private class Stored(
        val sites: List<Site>,
        val settings: BrowserSettings,
        val themeMode: ThemeMode,
        val bookmarks: List<Bookmark>,
    )

    private val local = MutableStateFlow(Local())

    private val addressQuery = MutableStateFlow("")

    private val stored: Flow<Stored> =
        combine(sites.sites, settings.browserSettings, settings.themeMode, bookmarks.bookmarks, ::Stored)

    // Both lists are computed only while their screen shows, so browsing never queries for them.
    private val addressSuggestions: Flow<List<Suggestion>> =
        local.map { it.shows(AppOverlay.AddressBar, AppRoute.AddressBar) }
            .distinctUntilChanged()
            .flatMapLatest { showing ->
                if (!showing) {
                    flowOf(emptyList())
                } else {
                    // Blank text (nothing typed yet) answers at once; typing waits for a pause.
                    addressQuery
                        .debounce { if (it.isBlank()) 0L else SUGGESTION_DEBOUNCE_MS }
                        .distinctUntilChanged()
                        .map { suggestionsFor(it) }
                }
            }

    private val historyList: Flow<List<HistoryEntry>?> =
        local.map { it.shows(AppOverlay.History, AppRoute.History) }
            .distinctUntilChanged()
            .flatMapLatest { showing -> if (showing) history.recent else flowOf(null) }

    val uiState: StateFlow<AppUiState> =
        combine(
            local, stored, addressSuggestions, historyList, updater?.status ?: flowOf(null),
        ) { state, data, suggestions, historyEntries, updateStatus ->
            val stack = state.backStack
            if (stack == null) {
                AppUiState.Loading
            } else {
                AppUiState.Ready(
                    backStack = stack,
                    sites = data.sites,
                    settings = data.settings,
                    themeMode = data.themeMode,
                    overlay = state.overlay,
                    focusSiteId = state.focusSiteId,
                    editorError = state.editorError,
                    onboardingError = state.onboardingError,
                    bookmarks = data.bookmarks,
                    history = historyEntries,
                    addressSuggestions = suggestions,
                    addressError = state.addressError,
                    currentUrl = state.currentUrl,
                    pendingLoad = state.pendingLoad,
                    visitNavigationMode = state.visitNavigationMode,
                    clearedData = state.clearedData,
                    updateStatus = updateStatus,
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

    // The last page recorded in history, for the same reason.
    private var lastRecorded: String? = null

    // The visit on screen, for deciding where a typed address opens. Null off a page.
    private var currentVisit: CurrentVisit? = null

    private var nextLoadToken = 0L

    // True while a site is being written (editor Save, onboarding Open), so a second quick OK
    // can't validate against the same list and insert a duplicate. Main thread only.
    private var siteWriteInFlight = false

    // Whether an icon was already written during this visit, so the same icon isn't rewritten on every page.
    private var faviconSavedThisVisit = false

    // The running update download, so leaving the Update screen can stop it.
    private var installJob: Job? = null

    // Whether the Update screen was already shown, so it doesn't open by itself after that.
    private var updateShown = false

    // Icon writes run one after another, so the flag above is read after the previous write finished.
    private val faviconWrites = Mutex()

    // History writes run one after another, so a title can never overtake the visit it belongs to.
    private val historyWrites = Mutex()

    init {
        viewModelScope.launch {
            // The migration first: a user who still has the old single site must start on Home.
            legacyMigration.run()
            devSites?.run()
            val done = settings.onboardingDone.first()
            local.update { it.copy(backStack = AppNavigator.startStack(done)) }
        }
        updater?.let(::startUpdateHandling)
    }

    private fun startUpdateHandling(updater: AppUpdater) {
        viewModelScope.launch {
            if (!updater.checkAutomatically()) return@launch
            // Never over setup or a page: wait until Home is on top, now or later.
            local.first { it.backStack?.last() == AppRoute.Home }
            if (!updateShown) openUpdate()
        }
        viewModelScope.launch {
            // However the Update screen was left, a download must not open the installer afterwards.
            local.map { it.shows(AppOverlay.Update, AppRoute.Update) }
                .distinctUntilChanged()
                .collect { showing -> if (!showing) installJob?.cancel() }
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
     * Replaces the back stack. Form errors belong to the screen that showed them, and an overlay
     * only exists over the page it was opened on, so both reset when the top screen changes.
     */
    private fun setStack(stack: List<AppRoute>, focusSiteId: Long? = null, newVisitUrl: String? = null) {
        val top = stack.last()
        val onPage = top is AppRoute.Browser
        if (!onPage) currentVisit = null
        local.update { state ->
            val sameVisit = onPage && top == state.backStack?.last()
            state.copy(
                backStack = stack,
                clearedData = emptySet(),
                overlay = if (sameVisit) state.overlay else AppOverlay.None,
                focusSiteId = focusSiteId,
                editorError = null,
                onboardingError = null,
                addressError = null,
                // Page state belongs to the visit: it starts with [newVisitUrl] and ends when the page is left.
                currentUrl = if (onPage) newVisitUrl ?: state.currentUrl else null,
                pendingLoad = if (onPage && newVisitUrl == null) state.pendingLoad else null,
                visitNavigationMode = if (onPage && newVisitUrl == null) state.visitNavigationMode else null,
            )
        }
    }

    /**
     * Starts a visit by showing [newStack], whose top is the visit's Browser route, and seeds what
     * belongs to one visit (the home domains, the last saved and recorded page, the unsaved
     * visit's mode). [siteUrl] is the site's start URL; for an unsaved visit ([siteId] null) it is
     * the address itself.
     */
    private fun enterVisit(newStack: List<AppRoute>, siteId: Long?, siteUrl: String, openUrl: String) {
        lastRemembered = null
        lastRecorded = null
        faviconSavedThisVisit = false
        currentVisit = CurrentVisit(siteId, HomeDomains.initial(siteUrl, openUrl))
        setStack(newStack, newVisitUrl = openUrl)
    }

    /** Back from a route that has no handling of its own (the editor, Settings from Home). */
    fun navigateBack() {
        currentStack?.let { setStack(AppNavigator.pop(it)) }
    }

    /** Opens [siteId] on its last page (or its start page) and marks it as the last opened. */
    fun openSite(siteId: Long) {
        viewModelScope.launch {
            val site = sites.site(siteId) ?: return@launch
            sites.markOpened(siteId)
            val stack = currentStack ?: return@launch
            // After the last suspension: a second OK on the tile got here too, and only the first may push.
            if (topRoute != AppRoute.Home) return@launch
            enterVisit(AppNavigator.openSite(stack, site), site.id, site.url, site.lastUrl ?: site.url)
        }
    }

    /** Back to the Home grid from wherever the user is. */
    fun showHome() {
        currentStack?.let { setStack(AppNavigator.toHome(it)) }
    }

    fun openAddSite() = pushFromHome(AppRoute.SiteEditor(siteId = null))

    fun openEditSite(siteId: Long) = pushFromHome(AppRoute.SiteEditor(siteId))

    private fun pushFromHome(route: AppRoute) {
        if (topRoute == AppRoute.Home) push(route)
    }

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
            is AppRoute.Browser -> local.update { it.withOverlay(OverlayNavigator.onHoldBack(it.overlay)) }
            AppRoute.Home -> push(AppRoute.Settings)
            else -> Unit
        }
    }

    /** Short Back while the menu or a screen opened from it is showing over a page: close one level. */
    fun onOverlayBack() = local.update { it.withOverlay(OverlayNavigator.onBack(it.overlay)) }

    /**
     * Settings, the address bar, Bookmarks or History: an overlay over a page (menu row), or the
     * matching route from Home. Anything else is ignored, and so are [AppOverlay.None],
     * [AppOverlay.Menu] and [AppOverlay.Update].
     */
    fun openOverlayOrRoute(kind: AppOverlay) {
        val route = when (kind) {
            AppOverlay.Settings -> AppRoute.Settings
            AppOverlay.AddressBar -> AppRoute.AddressBar
            AppOverlay.Bookmarks -> AppRoute.Bookmarks
            AppOverlay.History -> AppRoute.History
            // Update opens from Settings as well, see openUpdate.
            AppOverlay.None, AppOverlay.Menu, AppOverlay.Update -> return
        }
        when (topRoute) {
            is AppRoute.Browser -> local.update { it.withOverlay(OverlayNavigator.open(kind)).copy(addressError = null) }
            AppRoute.Home -> push(route)
            else -> Unit
        }
    }

    fun closeOverlay() = local.update { it.withOverlay(AppOverlay.None) }

    // ---- Sites -----------------------------------------------------------------------------

    /**
     * Validates and stores a site from the editor: adds one when [siteId] is null, otherwise edits
     * it. On success returns to Home with the saved tile focused; otherwise the error is shown.
     */
    fun saveSite(siteId: Long?, name: String, url: String) {
        if (siteWriteInFlight) return
        siteWriteInFlight = true
        viewModelScope.launch {
            try {
                val existing = sites.sites.first()
                // After the suspension: a second Save may have finished the first one's screen already.
                if (topRoute != AppRoute.SiteEditor(siteId)) return@launch
                when (val result = SiteInputValidator.validate(name, url, existing, editingId = siteId)) {
                    is SiteInputResult.Invalid -> local.update { it.copy(editorError = result.error) }
                    is SiteInputResult.Valid -> {
                        val savedId = if (siteId == null) {
                            sites.add(result.name, result.url)?.id
                        } else {
                            sites.update(siteId, result.name, result.url)
                            siteId
                        }
                        if (savedId == null) {
                            local.update { it.copy(editorError = SiteInputError.DUPLICATE) }
                            return@launch
                        }
                        lastRemembered = null
                        val stack = currentStack ?: return@launch
                        setStack(AppNavigator.pop(stack), focusSiteId = savedId)
                    }
                }
            } finally {
                siteWriteInFlight = false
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
     * A page of the visit shown by [route] finished loading or changed its URL ([AppRoute.Browser.siteId]
     * is null for an unsaved visit). Ignored unless [route] is the visit on screen: an old WebView can
     * still report while the screen fades to a new one. The page is recorded in history when it is an
     * http(s) page, and for a saved site also saved as the resume page when it is on one of the
     * site's [homeDomains] and different from the last one saved.
     *
     * @param title the page's title if it already arrived for this URL, else null.
     */
    fun onPageVisited(route: AppRoute.Browser, url: String, homeDomains: Set<String>, title: String?) {
        if (route != topRoute) return
        val siteId = route.siteId
        currentVisit = CurrentVisit(siteId, homeDomains)
        local.update { it.copy(currentUrl = url) }
        if (siteId != null && ResumePolicy.shouldRemember(url, homeDomains) && lastRemembered != siteId to url) {
            lastRemembered = siteId to url
            viewModelScope.launch { sites.rememberPage(siteId, url) }
        }
        if (lastRecorded != url) {
            lastRecorded = url
            writeHistory { history.recordVisit(url, title) }
        }
    }

    /** The page at [url] reported its [title]; stored on its history row if it has one. */
    fun onPageTitle(url: String, title: String) {
        writeHistory { history.updateTitle(url, title) }
    }

    private fun writeHistory(write: suspend () -> Unit) {
        viewModelScope.launch { historyWrites.withLock { write() } }
    }

    /**
     * The WebView reported an icon while showing [url]. Saved for [siteId] only when that page is
     * on one of the visit's [homeDomains] (same rule as the resume page), so an allowed-once other
     * site can't put its icon on this site's tile. The repository keeps the larger one. Unsaved
     * visits keep none.
     */
    fun onFavicon(siteId: Long?, url: String?, homeDomains: Set<String>, icon: Bitmap) {
        if (siteId == null || url == null || !ResumePolicy.shouldRemember(url, homeDomains)) return
        viewModelScope.launch {
            faviconWrites.withLock {
                if (sites.saveFavicon(siteId, icon, faviconSavedThisVisit)) faviconSavedThisVisit = true
            }
        }
    }

    // ---- Address bar, history, bookmarks ---------------------------------------------------

    /** The user pressed Go in the address bar with [text]: open it, search for it, or refuse it. */
    fun submitAddress(text: String) {
        when (val action = AddressInput.parse(text)) {
            AddressAction.Blank -> Unit
            AddressAction.Unsupported -> local.update { it.copy(addressError = AddressError.UNSUPPORTED_SCHEME) }
            is AddressAction.Navigate -> navigateTo(action.url)
            // The saved engine is read now, so the search always uses the stored choice.
            is AddressAction.Search -> viewModelScope.launch {
                navigateTo(settings.browserSettings.first().searchEngine.searchUrl(action.query))
            }
        }
    }

    /**
     * Opens [url], an address the user chose (typed, suggested, from History or Bookmarks), so it
     * is never asked about by the navigation policy. See [AddressRouter] for where it opens: in
     * the page on screen, in a saved site, or in an unsaved visit.
     */
    fun navigateTo(url: String) {
        if (NavigationPolicy.domainOf(url) == null) return
        viewModelScope.launch {
            val stack = currentStack ?: return@launch
            val savedSites = sites.sites.first()
            val current = currentVisit.takeIf { topRoute is AppRoute.Browser }
            when (val destination = AddressRouter.route(url, current, savedSites)) {
                is Destination.InPlace -> local.update {
                    it.withOverlay(AppOverlay.None).copy(pendingLoad = PendingLoad(nextLoadToken++, destination.url))
                }
                is Destination.SavedSite -> {
                    val site = savedSites.first { it.id == destination.siteId }
                    sites.markOpened(site.id)
                    enterVisit(AppNavigator.openVisit(stack, site.id, destination.url), site.id, site.url, destination.url)
                }
                is Destination.Unsaved ->
                    enterVisit(AppNavigator.openVisit(stack, null, destination.url), null, destination.url, destination.url)
            }
        }
    }

    /** The WebView has taken the load asked for with [token]; forget it so it never runs twice. */
    fun onPendingLoadHandled(token: Long) {
        local.update { if (it.pendingLoad?.token == token) it.copy(pendingLoad = null) else it }
    }

    /** The address bar's text changed ([query] is blank while it still shows the prefilled page address). */
    fun onAddressQueryChanged(query: String) {
        addressQuery.value = query
        local.update { it.copy(addressError = null) }
    }

    private suspend fun suggestionsFor(query: String): List<Suggestion> {
        val text = query.trim()
        return if (text.isEmpty()) {
            SuggestionRanker.rank(text, history.latest(SUGGESTION_LIMIT), bookmarks.latest(SUGGESTION_LIMIT))
        } else {
            SuggestionRanker.rank(text, history.search(text, SUGGESTION_SOURCE_LIMIT), bookmarks.search(text, SUGGESTION_SOURCE_LIMIT))
        }
    }

    /** Bookmarks [url] or, if it already is, removes the bookmark. */
    fun toggleBookmark(url: String, title: String?) {
        viewModelScope.launch { bookmarks.toggle(url, title) }
    }

    fun removeBookmark(id: Long) {
        viewModelScope.launch { bookmarks.remove(id) }
    }

    // Both forget lastRecorded, so the page on screen is recorded again when it next reports its URL.
    fun removeHistoryEntry(id: Long) {
        lastRecorded = null
        viewModelScope.launch { history.remove(id) }
    }

    fun clearHistory() {
        lastRecorded = null
        viewModelScope.launch { history.clear() }
    }

    // ---- Onboarding ------------------------------------------------------------------------

    /** Step 1: saved at once as the default navigation mode, so a killed app keeps the choice. */
    fun chooseNavigationMode(mode: NavigationMode) = setDefaultNavigationMode(mode)

    /** Run setup again: onboarding on top of Home, so Back from step 1 returns Home. Nothing is deleted. */
    fun replayOnboarding() {
        if (topRoute == AppRoute.Onboarding) return
        currentStack?.let { setStack(AppNavigator.replayOnboarding(it)) }
    }

    /** "Done" on the replayed last step: back to Home without adding a site. */
    fun finishReplay() {
        if (topRoute != AppRoute.Onboarding) return
        currentStack?.let { setStack(AppNavigator.toHome(it)) }
    }

    /**
     * Step 3: validates the first site, stores it, marks onboarding done and opens the site with
     * Home underneath. An invalid address keeps the user on the step with an error.
     */
    fun finishOnboarding(name: String, url: String) {
        if (siteWriteInFlight) return
        siteWriteInFlight = true
        viewModelScope.launch {
            try {
                val existing = sites.sites.first()
                if (topRoute != AppRoute.Onboarding) return@launch
                when (val result = SiteInputValidator.validate(name, url, existing)) {
                    is SiteInputResult.Invalid -> local.update { it.copy(onboardingError = result.error) }
                    is SiteInputResult.Valid -> {
                        val site = sites.add(result.name, result.url)
                        if (site == null) {
                            local.update { it.copy(onboardingError = SiteInputError.DUPLICATE) }
                            return@launch
                        }
                        sites.markOpened(site.id)
                        settings.setOnboardingDone(true)
                        enterVisit(AppNavigator.finishOnboarding(site), site.id, site.url, site.url)
                    }
                }
            } finally {
                siteWriteInFlight = false
            }
        }
    }

    fun clearOnboardingError() = local.update { it.copy(onboardingError = null) }

    // ---- Settings --------------------------------------------------------------------------

    fun setDesktopMode(enabled: Boolean) {
        viewModelScope.launch { settings.setDesktopMode(enabled) }
    }

    /** Step 2 of onboarding and the Theme row; the whole app recolours because the theme comes from the state. */
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    /** How the remote works on sites that have no mode of their own; never touches a site's saved choice. */
    fun setDefaultNavigationMode(mode: NavigationMode) {
        viewModelScope.launch { settings.setDefaultNavigationMode(mode) }
    }

    fun setSearchEngine(engine: SearchEngine) {
        viewModelScope.launch { settings.setSearchEngine(engine) }
    }

    fun setForceDark(enabled: Boolean) {
        viewModelScope.launch { settings.setForceDark(enabled) }
    }

    fun setAdBlocking(enabled: Boolean) {
        viewModelScope.launch { settings.setAdBlocking(enabled) }
    }

    fun setAutoUpdateCheck(enabled: Boolean) {
        viewModelScope.launch { settings.setAutoUpdateCheck(enabled) }
    }

    /**
     * Clears one kind of data after the user confirmed it, then marks it cleared for the Settings
     * row. If the WebView provider is missing the call throws; nothing is marked and nothing crashes.
     */
    fun clearData(kind: ClearDataKind) {
        viewModelScope.launch {
            try {
                when (kind) {
                    ClearDataKind.History -> {
                        lastRecorded = null
                        history.clear()
                    }
                    ClearDataKind.CookiesAndSiteData -> dataCleaner.clearCookiesAndSiteData()
                    ClearDataKind.Cache -> dataCleaner.clearCache()
                }
                local.update { it.copy(clearedData = it.clearedData + kind) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The row simply doesn't say "Cleared", so the user can try again.
            }
        }
    }

    /**
     * Remembers how the remote works on [siteId] (menu row, or hold OK in D-pad mode). An unsaved
     * visit ([siteId] null) has no row: its choice lasts until the visit ends.
     */
    fun setSiteNavigationMode(siteId: Long?, mode: NavigationMode) {
        if (siteId == null) {
            local.update { it.copy(visitNavigationMode = mode) }
        } else {
            viewModelScope.launch { sites.setNavigationMode(siteId, mode) }
        }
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
        viewModelScope.launch { settings.updateZoomPercent(step) }
    }

    // ---- App updates -----------------------------------------------------------------------

    /** The "Check for updates" row; the answer shows on the row. */
    fun checkForUpdates() {
        viewModelScope.launch { updater?.check() }
    }

    /** The Update screen: an overlay over a page (so the page stays alive), a route from Home and its Settings. */
    fun openUpdate() {
        when (topRoute) {
            is AppRoute.Browser -> local.update { it.withOverlay(OverlayNavigator.open(AppOverlay.Update)) }
            AppRoute.Home, AppRoute.Settings -> push(AppRoute.Update)
            else -> return
        }
        updateShown = true
    }

    /** "Update now": download, then Android's installer. Stops when the Update screen is left. */
    fun installUpdate() {
        if (installJob?.isActive == true) return
        installJob = viewModelScope.launch { updater?.downloadAndInstall() }
    }

    companion object {
        /** Wait for a pause in typing before querying the databases for suggestions. */
        private const val SUGGESTION_DEBOUNCE_MS = 150L

        /** Rows fetched per table before ranking keeps the best [SUGGESTION_LIMIT]. */
        private const val SUGGESTION_SOURCE_LIMIT = 50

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
                    container.historyRepository,
                    container.bookmarksRepository,
                    container.browsingDataCleaner,
                    container.devSitesSeeder,
                    container.appUpdater,
                )
            }
        }
    }
}
