package com.umuieme.videowebbrowser.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.browser.policy.AdBlockerHolder
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.input.LocalKeyRouter
import com.umuieme.videowebbrowser.ui.address.AddressBarScreen
import com.umuieme.videowebbrowser.ui.bookmarks.BookmarksScreen
import com.umuieme.videowebbrowser.ui.history.HistoryScreen
import com.umuieme.videowebbrowser.ui.home.HomeScreen
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import com.umuieme.videowebbrowser.ui.onboarding.OnboardingScreen
import com.umuieme.videowebbrowser.ui.settings.SettingsActions
import com.umuieme.videowebbrowser.ui.settings.SettingsScreen
import com.umuieme.videowebbrowser.ui.sites.SiteEditorScreen
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import com.umuieme.videowebbrowser.ui.update.UpdateScreen
import java.io.File

private const val TRANSITION_MS = 150

/**
 * Draws the screen on top of the ViewModel's back stack and applies the theme.
 *
 * Navigation 3 keeps no back stack of its own: the stack is a list of [AppRoute] keys in
 * [AppUiState.Ready], owned by the single ViewModel (so there is one source of truth for which
 * screen is showing), and NavDisplay draws its last entry. Entries below the top are not
 * composed; their saved state (like the Home grid's scroll position) is kept by NavDisplay's
 * default saveable-state decorator.
 *
 * @param faviconFile where a site's icon is stored, for the Home tiles.
 * @param forceDarkSupported whether the installed WebView can darken pages (the Settings row is disabled if not).
 */
@Composable
fun AppRoot(
    keyRouter: KeyRouter,
    adBlockerHolder: AdBlockerHolder,
    pageScripts: PageScripts,
    faviconFile: (siteId: Long) -> File,
    forceDarkSupported: Boolean,
    viewModel: BrowserViewModel = viewModel(factory = BrowserViewModel.Factory),
) {
    // Collects only while the Activity is at least STARTED, so nothing runs in the background.
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sitePermissions by viewModel.sitePermissions.collectAsStateWithLifecycle()
    val settingsActions = remember(viewModel) {
        SettingsActions(
            onDesktopMode = viewModel::setDesktopMode,
            onZoomIn = viewModel::zoomIn,
            onZoomOut = viewModel::zoomOut,
            onZoomReset = viewModel::resetZoom,
            onThemeMode = viewModel::setThemeMode,
            onDefaultNavigationMode = viewModel::setDefaultNavigationMode,
            onSearchEngine = viewModel::setSearchEngine,
            onForceDark = viewModel::setForceDark,
            onAdBlocking = viewModel::setAdBlocking,
            onClearData = viewModel::clearData,
            onReplayOnboarding = viewModel::replayOnboarding,
            onCheckForUpdates = viewModel::checkForUpdates,
            onOpenUpdate = viewModel::openUpdate,
            onAutoUpdateCheck = viewModel::setAutoUpdateCheck,
        )
    }

    val state = uiState
    // Text fields deep in any screen reach the remote keys through this (see TvTextField).
    CompositionLocalProvider(LocalKeyRouter provides keyRouter) {
        VideoWebBrowserTheme((state as? AppUiState.Ready)?.themeMode ?: ThemeMode.Dark) {
            Box(Modifier.fillMaxSize()) {
                when (state) {
                    // Plain black for the few milliseconds the stores take to load.
                    AppUiState.Loading -> Box(Modifier.fillMaxSize().background(Color.Black))
                    is AppUiState.Ready -> NavDisplay(
                        backStack = state.backStack,
                        onBack = viewModel::navigateBack,
                        transitionSpec = { fadeIn(tween(TRANSITION_MS)) togetherWith fadeOut(tween(TRANSITION_MS)) },
                        popTransitionSpec = { fadeIn(tween(TRANSITION_MS)) togetherWith fadeOut(tween(TRANSITION_MS)) },
                        predictivePopTransitionSpec = { fadeIn(tween(TRANSITION_MS)) togetherWith fadeOut(tween(TRANSITION_MS)) },
                        entryProvider = entryProvider {
                            entry<AppRoute.Onboarding> {
                                OnboardingScreen(
                                    navigationMode = state.settings.defaultNavigationMode,
                                    themeMode = state.themeMode,
                                    error = state.onboardingError,
                                    replay = AppRoute.Home in state.backStack,
                                    onChooseMode = viewModel::chooseNavigationMode,
                                    onChooseTheme = viewModel::setThemeMode,
                                    onFinish = viewModel::finishOnboarding,
                                    onDone = viewModel::finishReplay,
                                    onInputChanged = viewModel::clearOnboardingError,
                                )
                            }
                            entry<AppRoute.Home> {
                                HomeScreen(
                                    sites = state.sites,
                                    focusSiteId = state.focusSiteId,
                                    faviconFile = faviconFile,
                                    keyRouter = keyRouter,
                                    onOpenSite = viewModel::openSite,
                                    onAddSite = viewModel::openAddSite,
                                    onEditSite = viewModel::openEditSite,
                                    onDeleteSite = viewModel::deleteSite,
                                    onReorder = viewModel::reorderSites,
                                    onOpenAddressBar = { viewModel.openOverlayOrRoute(AppOverlay.AddressBar) },
                                    onOpenBookmarks = { viewModel.openOverlayOrRoute(AppOverlay.Bookmarks) },
                                    onOpenHistory = { viewModel.openOverlayOrRoute(AppOverlay.History) },
                                    onOpenSettings = { viewModel.openOverlayOrRoute(AppOverlay.Settings) },
                                    onFocusHandled = viewModel::onFocusHandled,
                                )
                            }
                            entry<AppRoute.Browser> { route ->
                                val site = route.siteId?.let { id -> state.sites.firstOrNull { it.id == id } }
                                val siteUrl = site?.url ?: route.openUrl
                                // An unsaved visit has no row: its mode lasts for the visit only.
                                val chosenMode = if (route.siteId == null) {
                                    state.visitNavigationMode
                                } else {
                                    site?.navigationMode?.let(NavigationMode::fromStored)
                                }
                                val bookmarkedUrls = remember(state.bookmarks) { state.bookmarks.mapTo(HashSet()) { it.url } }
                                BrowserScreen(
                                    siteUrl = siteUrl,
                                    openUrl = route.openUrl,
                                    showStartPage = route.siteId != null,
                                    keyRouter = keyRouter,
                                    onShowSites = viewModel::showHome,
                                    onPageVisited = { url, homeDomains, title -> viewModel.onPageVisited(route, url, homeDomains, title) },
                                    onPageTitle = viewModel::onPageTitle,
                                    onFavicon = { url, homeDomains, icon -> viewModel.onFavicon(route.siteId, url, homeDomains, icon) },
                                    pendingLoad = state.pendingLoad,
                                    onPendingLoadHandled = viewModel::onPendingLoadHandled,
                                    bookmarkedUrls = bookmarkedUrls,
                                    onToggleBookmark = viewModel::toggleBookmark,
                                    sitePermissions = sitePermissions,
                                    onAllowSite = viewModel::allowSite,
                                    adBlockerHolder = adBlockerHolder,
                                    pageScripts = pageScripts,
                                    browserSettings = state.settings,
                                    navigationMode = NavigationMode.effective(chosenMode, state.settings.defaultNavigationMode),
                                    onNavigationModeChange = { viewModel.setSiteNavigationMode(route.siteId, it) },
                                    overlay = state.overlay,
                                    settingsActions = settingsActions,
                                    onOverlayBack = viewModel::onOverlayBack,
                                    onCloseOverlay = viewModel::closeOverlay,
                                    onOpenOverlay = viewModel::openOverlayOrRoute,
                                )
                                // Above the browser, never instead of it: the WebView must stay in composition.
                                when (state.overlay) {
                                    AppOverlay.Settings -> SettingsScreen(
                                        settings = state.settings,
                                        themeMode = state.themeMode,
                                        forceDarkSupported = forceDarkSupported,
                                        clearedData = state.clearedData,
                                        updateStatus = state.updateStatus,
                                        allowedDomains = sitePermissions.allowlist,
                                        actions = settingsActions,
                                        onRemoveDomain = viewModel::removeAllowedDomain,
                                        onBack = viewModel::onOverlayBack,
                                    )
                                    AppOverlay.AddressBar -> AddressBarScreen(
                                        initialText = state.currentUrl.orEmpty(),
                                        searchEngine = state.settings.searchEngine,
                                        suggestions = state.addressSuggestions,
                                        error = state.addressError,
                                        onQueryChanged = viewModel::onAddressQueryChanged,
                                        onSubmit = viewModel::submitAddress,
                                        onOpen = viewModel::navigateTo,
                                        onBack = viewModel::onOverlayBack,
                                    )
                                    AppOverlay.Bookmarks -> BookmarksScreen(
                                        bookmarks = state.bookmarks,
                                        keyRouter = keyRouter,
                                        onOpen = viewModel::navigateTo,
                                        onDelete = viewModel::removeBookmark,
                                        onBack = viewModel::onOverlayBack,
                                    )
                                    AppOverlay.History -> HistoryScreen(
                                        entries = state.history,
                                        keyRouter = keyRouter,
                                        onOpen = viewModel::navigateTo,
                                        onRemove = viewModel::removeHistoryEntry,
                                        onClear = viewModel::clearHistory,
                                        onBack = viewModel::onOverlayBack,
                                    )
                                    AppOverlay.Update -> UpdateScreen(
                                        status = state.updateStatus,
                                        onInstall = viewModel::installUpdate,
                                        onClose = viewModel::onOverlayBack,
                                    )
                                    AppOverlay.None, AppOverlay.Menu -> Unit
                                }
                            }
                            entry<AppRoute.SiteEditor> { route ->
                                SiteEditorScreen(
                                    site = state.sites.firstOrNull { it.id == route.siteId },
                                    error = state.editorError,
                                    onSave = { name, url -> viewModel.saveSite(route.siteId, name, url) },
                                    onInputChanged = viewModel::clearEditorError,
                                    onCancel = viewModel::navigateBack,
                                )
                            }
                            entry<AppRoute.AddressBar> {
                                AddressBarScreen(
                                    initialText = "",
                                    searchEngine = state.settings.searchEngine,
                                    suggestions = state.addressSuggestions,
                                    error = state.addressError,
                                    onQueryChanged = viewModel::onAddressQueryChanged,
                                    onSubmit = viewModel::submitAddress,
                                    onOpen = viewModel::navigateTo,
                                    onBack = viewModel::navigateBack,
                                )
                            }
                            entry<AppRoute.Bookmarks> {
                                BookmarksScreen(
                                    bookmarks = state.bookmarks,
                                    keyRouter = keyRouter,
                                    onOpen = viewModel::navigateTo,
                                    onDelete = viewModel::removeBookmark,
                                    onBack = viewModel::navigateBack,
                                )
                            }
                            entry<AppRoute.History> {
                                HistoryScreen(
                                    entries = state.history,
                                    keyRouter = keyRouter,
                                    onOpen = viewModel::navigateTo,
                                    onRemove = viewModel::removeHistoryEntry,
                                    onClear = viewModel::clearHistory,
                                    onBack = viewModel::navigateBack,
                                )
                            }
                            entry<AppRoute.Settings> {
                                SettingsScreen(
                                    settings = state.settings,
                                    themeMode = state.themeMode,
                                    forceDarkSupported = forceDarkSupported,
                                    clearedData = state.clearedData,
                                    updateStatus = state.updateStatus,
                                    allowedDomains = sitePermissions.allowlist,
                                    actions = settingsActions,
                                    onRemoveDomain = viewModel::removeAllowedDomain,
                                    onBack = viewModel::navigateBack,
                                )
                            }
                            entry<AppRoute.Update> {
                                UpdateScreen(
                                    status = state.updateStatus,
                                    onInstall = viewModel::installUpdate,
                                    onClose = viewModel::navigateBack,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}
