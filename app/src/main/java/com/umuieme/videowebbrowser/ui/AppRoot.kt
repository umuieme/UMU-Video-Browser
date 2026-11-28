package com.umuieme.videowebbrowser.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import com.umuieme.videowebbrowser.ui.home.HomeScreen
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import com.umuieme.videowebbrowser.ui.onboarding.OnboardingScreen
import com.umuieme.videowebbrowser.ui.settings.SettingsActions
import com.umuieme.videowebbrowser.ui.settings.SettingsScreen
import com.umuieme.videowebbrowser.ui.sites.SiteEditorScreen
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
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
 */
@Composable
fun AppRoot(
    keyRouter: KeyRouter,
    adBlockerHolder: AdBlockerHolder,
    pageScripts: PageScripts,
    faviconFile: (siteId: Long) -> File,
    viewModel: BrowserViewModel = viewModel(factory = BrowserViewModel.Factory),
) {
    // Collects only while the Activity is at least STARTED, so nothing runs in the background.
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sitePermissions by viewModel.sitePermissions.collectAsStateWithLifecycle()
    val settingsActions = remember(viewModel) {
        SettingsActions(
            onDesktopMode = viewModel::setDesktopMode,
            onDPadMode = viewModel::setDPadMode,
            onZoomIn = viewModel::zoomIn,
            onZoomOut = viewModel::zoomOut,
            onZoomReset = viewModel::resetZoom,
        )
    }

    val state = uiState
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
                                dpadMode = state.settings.dpadMode,
                                themeMode = state.themeMode,
                                error = state.onboardingError,
                                onChooseDpad = viewModel::chooseNavigationMode,
                                onChooseTheme = viewModel::chooseTheme,
                                onFinish = viewModel::finishOnboarding,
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
                                onOpenSettings = viewModel::openSettings,
                                onFocusHandled = viewModel::onFocusHandled,
                            )
                        }
                        entry<AppRoute.Browser> { route ->
                            val site = state.sites.firstOrNull { it.id == route.siteId }
                            val siteUrl = site?.url ?: route.openUrl
                            val navigationMode = NavigationMode.effective(
                                site?.navigationMode?.let(NavigationMode::fromStored),
                                state.settings.dpadMode,
                            )
                            BrowserScreen(
                                siteUrl = siteUrl,
                                openUrl = route.openUrl,
                                keyRouter = keyRouter,
                                onShowSites = viewModel::showHome,
                                onPageVisited = { url, homeDomains -> viewModel.onPageVisited(route.siteId, url, homeDomains) },
                                onFavicon = { icon -> viewModel.onFavicon(route.siteId, icon) },
                                sitePermissions = sitePermissions,
                                onAllowSite = viewModel::allowSite,
                                adBlockerHolder = adBlockerHolder,
                                pageScripts = pageScripts,
                                browserSettings = state.settings,
                                navigationMode = navigationMode,
                                onNavigationModeChange = { viewModel.setSiteNavigationMode(route.siteId, it) },
                                overlay = state.overlay,
                                settingsActions = settingsActions,
                                onOverlayBack = viewModel::onOverlayBack,
                                onCloseOverlay = viewModel::closeOverlay,
                                onOpenSettings = viewModel::openSettings,
                            )
                            // Above the browser, never instead of it: the WebView must stay in composition.
                            if (state.overlay == AppOverlay.Settings) {
                                SettingsScreen(
                                    settings = state.settings,
                                    allowedDomains = sitePermissions.allowlist,
                                    actions = settingsActions,
                                    onRemoveDomain = viewModel::removeAllowedDomain,
                                    onBack = viewModel::onOverlayBack,
                                )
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
                        entry<AppRoute.Settings> {
                            SettingsScreen(
                                settings = state.settings,
                                allowedDomains = sitePermissions.allowlist,
                                actions = settingsActions,
                                onRemoveDomain = viewModel::removeAllowedDomain,
                                onBack = viewModel::navigateBack,
                            )
                        }
                    },
                )
            }
        }
    }
}
