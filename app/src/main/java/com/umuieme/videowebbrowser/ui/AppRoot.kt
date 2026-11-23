package com.umuieme.videowebbrowser.ui

import android.webkit.WebView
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
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.browser.policy.AdBlockerHolder
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.ui.settings.SettingsActions
import com.umuieme.videowebbrowser.ui.settings.SettingsScreen

/**
 * Picks the screen from the ViewModel's state. With three screens and no back stack between
 * them, a `when` is all the "navigation" we need; a navigation library would add a dependency
 * and a second source of truth for which screen is showing.
 */
@Composable
fun AppRoot(
    keyRouter: KeyRouter,
    onWebViewChanged: (WebView?) -> Unit,
    adBlockerHolder: AdBlockerHolder,
    pageScripts: PageScripts,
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

    Box(Modifier.fillMaxSize()) {
        when (val state = uiState) {
            // Plain black for the few milliseconds settings take to load; avoids flashing setup.
            BrowserUiState.Loading -> Box(Modifier.fillMaxSize().background(Color.Black))
            is BrowserUiState.NeedsSetup -> SetupScreen(
                error = state.error,
                onSubmit = viewModel::submitUrl,
                onInputChanged = viewModel::clearSetupError,
                initialUrl = state.currentUrl,
                onCancel = if (state.canCancel) viewModel::cancelChangeSite else null,
            )
            is BrowserUiState.Browsing -> {
                BrowserScreen(
                    url = state.url,
                    keyRouter = keyRouter,
                    onWebViewChanged = onWebViewChanged,
                    onChangeSite = viewModel::changeSite,
                    sitePermissions = sitePermissions,
                    onAllowSite = viewModel::allowSite,
                    adBlockerHolder = adBlockerHolder,
                    pageScripts = pageScripts,
                    browserSettings = state.settings,
                    overlay = state.overlay,
                    settingsActions = settingsActions,
                    onOverlayBack = viewModel::onOverlayBack,
                    onCloseOverlay = viewModel::closeOverlay,
                    onOpenSettings = viewModel::openSettings,
                )
                // Above the browser, never instead of it: the WebView must stay in composition.
                if (state.overlay == AppOverlay.Settings) {
                    SettingsScreen(
                        homeUrl = state.url,
                        settings = state.settings,
                        allowedDomains = sitePermissions.allowlist,
                        actions = settingsActions,
                        onChangeSite = viewModel::changeSite,
                        onRemoveDomain = viewModel::removeAllowedDomain,
                        onBack = viewModel::onOverlayBack,
                    )
                }
            }
        }
    }
}
