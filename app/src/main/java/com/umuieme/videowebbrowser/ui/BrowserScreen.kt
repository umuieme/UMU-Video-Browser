package com.umuieme.videowebbrowser.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.browser.FullscreenSession
import com.umuieme.videowebbrowser.browser.FullscreenVideoState
import com.umuieme.videowebbrowser.browser.PageListener
import com.umuieme.videowebbrowser.browser.DesktopUserAgent
import com.umuieme.videowebbrowser.browser.WebDarkening
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.browser.ClickShield
import com.umuieme.videowebbrowser.browser.PageZoom
import com.umuieme.videowebbrowser.browser.WebViewFactory
import com.umuieme.videowebbrowser.browser.back.PageBackCallback
import com.umuieme.videowebbrowser.browser.media.MediaController
import com.umuieme.videowebbrowser.browser.policy.AdBlockerHolder
import com.umuieme.videowebbrowser.browser.policy.NavigationGuard
import com.umuieme.videowebbrowser.browser.policy.NavigationPolicy
import com.umuieme.videowebbrowser.browser.policy.ResumePolicy
import com.umuieme.videowebbrowser.browser.policy.SitePermissions
import com.umuieme.videowebbrowser.data.BrowserSettings
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.history.HistoryPolicy
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.ui.menu.AppMenu
import com.umuieme.videowebbrowser.ui.pointer.PointerState
import com.umuieme.videowebbrowser.ui.policy.LeaveSiteDialog
import com.umuieme.videowebbrowser.ui.policy.PolicyHintOverlay
import com.umuieme.videowebbrowser.ui.policy.PolicyUiState
import com.umuieme.videowebbrowser.ui.settings.SettingsActions
import com.umuieme.videowebbrowser.ui.theme.VideoWebBrowserTheme
import com.umuieme.videowebbrowser.ui.video.OsdState
import com.umuieme.videowebbrowser.ui.video.VideoOsd

/**
 * Full-screen WebView showing one site, with a thin progress bar and a main-frame error panel.
 * Composed only while the Browser route is on top: leaving it destroys the WebView, and the next
 * visit resumes from the saved last page.
 *
 * Back while a site is shown is handled here: [PageBackCallback] (close popup, then history, then
 * back to the Home grid) is registered before the WebView host, see the comment at its
 * registration.
 *
 * @param siteUrl the site's start URL; "Site start page" loads it, and its domain is "home" for
 *   the navigation policy. For an unsaved visit it is the address the visit started on.
 * @param openUrl where this visit starts: the last page saved for the site, or [siteUrl].
 * @param keyRouter where pointer mode registers for remote keys while the page is shown.
 * @param onShowSites leaves the site for the Home grid. Offered on every error panel and in the
 *   menu, so a site that never loads can't trap the user.
 * @param showStartPage whether the menu offers "Site start page" (false on an unsaved visit).
 * @param onPageVisited the page URL may have changed (with this visit's home domains); the
 *   ViewModel decides whether to save it as the resume page and records it in history (with the
 *   title if it already arrived).
 * @param onPageTitle the page at a URL reported its title.
 * @param onFavicon the page at a URL reported its icon (with this visit's home domains).
 * @param pendingLoad an address to load in this WebView, from the address bar, History or
 *   Bookmarks; run once, then [onPendingLoadHandled] tells the ViewModel.
 * @param bookmarkedUrls the URLs that are bookmarked, for the menu's Bookmark row.
 * @param onToggleBookmark bookmarks the page (url, title) or removes its bookmark.
 * @param sitePermissions latest allowlist and allowed-once sets, from the ViewModel.
 * @param onAllowSite the user allowed a domain in the ask dialog (`always` = Always allow).
 * @param adBlockerHolder the app-wide ad list, empty until loaded.
 * @param pageScripts on-demand page scripts; scroll mode uses the scroll locator, zoom uses zoom.js.
 * @param browserSettings desktop site, zoom, force dark and ad blocking; changes apply live.
 * @param navigationMode how the remote works on this site (the site's own choice or the default).
 * @param onNavigationModeChange the user switched this site's mode (menu toggle, or hold OK).
 * @param overlay the menu, or a screen it opens, over the page. While one is open the pointer layer
 *   and the WebView's focus are suspended so arrows and OK reach the overlay. The screens
 *   (Settings, address bar, Bookmarks, History) are drawn by AppRoot above this one; this screen
 *   draws the menu.
 * @param settingsActions what the menu's zoom and toggle rows change.
 * @param onOverlayBack short Back in the menu.
 * @param onCloseOverlay closes any overlay.
 * @param onOpenOverlay menu -> Settings, address bar, Bookmarks or History.
 */
@Composable
fun BrowserScreen(
    siteUrl: String,
    openUrl: String,
    showStartPage: Boolean,
    keyRouter: KeyRouter,
    onShowSites: () -> Unit,
    onPageVisited: (url: String, homeDomains: Set<String>, title: String?) -> Unit,
    onPageTitle: (url: String, title: String) -> Unit,
    onFavicon: (url: String?, homeDomains: Set<String>, icon: Bitmap) -> Unit,
    pendingLoad: PendingLoad?,
    onPendingLoadHandled: (token: Long) -> Unit,
    bookmarkedUrls: Set<String>,
    onToggleBookmark: (url: String, title: String?) -> Unit,
    sitePermissions: SitePermissions,
    onAllowSite: (domain: String, always: Boolean) -> Unit,
    adBlockerHolder: AdBlockerHolder,
    pageScripts: PageScripts,
    browserSettings: BrowserSettings,
    navigationMode: NavigationMode,
    onNavigationModeChange: (NavigationMode) -> Unit,
    overlay: AppOverlay,
    settingsActions: SettingsActions,
    onOverlayBack: () -> Unit,
    onCloseOverlay: () -> Unit,
    onOpenOverlay: (AppOverlay) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val pageState = remember { PageState() }
    // Bumped by "Retry" (WebView unavailable, or its renderer died) to create a new WebView.
    var creationAttempt by rememberSaveable { mutableIntStateOf(0) }
    // Outlives each WebView of this visit, so a rebuilt one reopens where the user was.
    val visitPosition = remember(siteUrl, openUrl) { VisitPosition() }

    // Per WebView: full-screen video state and the media agent's controller. Both hold
    // references tied to one WebView instance (its custom view, its frames' reply proxies).
    val fullscreen = remember(creationAttempt) { FullscreenVideoState() }
    val mediaController = remember(creationAttempt) { MediaController() }
    // Navigation policy for this WebView, and the UI state (hint, ask dialog) it drives.
    val policyUi = remember(creationAttempt) { PolicyUiState() }
    val guard = remember(creationAttempt) { NavigationGuard(adBlockerHolder, policyUi) }
    // SideEffect runs after every successful composition, so the guard always sees the
    // latest allowlist (e.g. after "Always allow" or a change made in settings later).
    SideEffect {
        guard.updatePermissions(sitePermissions)
        guard.adBlockingEnabled = browserSettings.adBlocking
    }

    // Created once per attempt and kept across recompositions. Never create a WebView inside
    // AndroidView's update block or the composable body: that would rebuild it and reload the page.
    val pageZoom = remember(creationAttempt) { PageZoom(pageScripts) }
    val clickShield = remember(creationAttempt) { ClickShield(pageScripts) }
    // Page events for this WebView: the shared page state, plus the zoom fallback after a load.
    val currentOnPageVisited by rememberUpdatedState(onPageVisited)
    val currentOnPageTitle by rememberUpdatedState(onPageTitle)
    val currentOnFavicon by rememberUpdatedState(onFavicon)
    val pageListener = remember(pageState, pageZoom, guard, visitPosition) {
        object : PageListener by pageState {
            override fun onPageFinished(url: String) {
                pageState.onPageFinished(url)
                pageZoom.onPageFinished()
            }

            // A page that failed to load is not somewhere to resume from, nor a page visited.
            override fun onUrlChanged(url: String) {
                pageState.onUrlChanged(url)
                if (pageState.mainFrameError == null) {
                    visitPosition.onPageVisited(url, guard.homeDomains)
                    currentOnPageVisited(url, guard.homeDomains, pageState.titleFor(url))
                }
            }

            override fun onTitle(url: String?, title: String) {
                pageState.onTitle(url, title)
                if (url != null && pageState.mainFrameError == null) currentOnPageTitle(url, title)
            }

            override fun onIcon(url: String?, icon: Bitmap) = currentOnFavicon(url, guard.homeDomains, icon)
        }
    }
    val webViewResult = remember(creationAttempt) {
        // The settings at creation pick the user agent; later changes go through WebViewHost.
        WebViewFactory.create(
            context, pageListener, fullscreen, mediaController, guard, browserSettings, policyUi::onDownloadBlocked,
        ).also { result ->
            // Before the first load, so the very first document already has the shield.
            result.getOrNull()?.let { clickShield.setEnabled(it, browserSettings.adBlocking) }
        }
    }

    // The Back chain of a site: close popup, then history, then Home. Registered here, before the
    // WebView host below, on purpose. OnBackPressedDispatcher asks the newest enabled callback
    // first, and effects run in composition order, so this callback is newer than Navigation 3's
    // own Back handler (which would pop the route straight away) but older than everything the
    // page adds later (scroll mode, full screen, dialogs, menu, Settings).
    val currentOnShowSites by rememberUpdatedState(onShowSites)
    val backCallback = remember { PageBackCallback(pageScripts, onNoHistory = { currentOnShowSites() }) }
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(dispatcher, lifecycleOwner) {
        dispatcher?.addCallback(lifecycleOwner, backCallback)
        onDispose { backCallback.remove() }
    }

    // The screen the menu was last left for: Back from it reopens the menu focused on its row.
    var returnFocus by remember { mutableStateOf<AppOverlay?>(null) }
    LaunchedEffect(overlay) {
        when (overlay) {
            AppOverlay.Settings, AppOverlay.AddressBar, AppOverlay.Bookmarks, AppOverlay.History -> returnFocus = overlay
            AppOverlay.None -> returnFocus = null
            // Update is reached through Settings, so the menu still returns to the Settings row.
            AppOverlay.Menu, AppOverlay.Update -> Unit
        }
    }
    // A pending "wants to open" dialog must be answered first; two focus traps would fight.
    val askOpen = policyUi.pendingAsk != null
    LaunchedEffect(overlay, askOpen) {
        if (overlay == AppOverlay.Menu && askOpen) onCloseOverlay()
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        val webView = webViewResult.getOrNull()
        if (webView == null) {
            MessagePanel(
                title = stringResource(R.string.webview_unavailable_title),
                message = stringResource(R.string.webview_unavailable_message),
                onRetry = { creationAttempt++ },
                onShowSites = onShowSites,
            )
        } else if (pageState.rendererGone) {
            // Leaving WebViewHost out of composition runs its onDispose, which removes and
            // destroys the dead WebView. Retry builds a new one. No automatic reload: a page that
            // crashes the renderer every time would otherwise loop forever.
            MessagePanel(
                title = stringResource(R.string.renderer_gone_title),
                message = stringResource(R.string.renderer_gone_message),
                onRetry = {
                    pageState.rendererGone = false
                    creationAttempt++
                },
                onShowSites = onShowSites,
            )
        } else {
            key(webView) {
                WebViewHost(
                    webView, siteUrl, openUrl, visitPosition, pageState, fullscreen, mediaController, guard, policyUi, keyRouter,
                    pageScripts, pageZoom, clickShield, browserSettings, navigationMode, onNavigationModeChange,
                    overlay != AppOverlay.None, backCallback, onShowSites, onAllowSite,
                    pendingLoad, onPendingLoadHandled,
                )
            }
        }

        // A pending load needs a WebView; with none (unavailable, or its renderer died) make one.
        // The host runs the load itself once it is composed.
        val needsWebView = webView == null || pageState.rendererGone
        LaunchedEffect(pendingLoad?.token, needsWebView) {
            if (pendingLoad != null && needsWebView) {
                pageState.rendererGone = false
                creationAttempt++
            }
        }

        // Never composed while an ask is pending: its focus request would steal focus from the
        // dialog for a frame before the effect above closes it.
        if (overlay == AppOverlay.Menu && !askOpen) {
            // Read when the menu opens; enough, because every row that changes them closes the menu.
            val canGoBack = remember(overlay) { webView?.canGoBack() == true }
            val canGoForward = remember(overlay) { webView?.canGoForward() == true }
            val pageUrl = pageState.url ?: webView?.url
            AppMenu(
                settings = browserSettings,
                actions = settingsActions,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                isBookmarked = pageUrl in bookmarkedUrls,
                canBookmark = pageUrl != null && HistoryPolicy.shouldRecord(pageUrl),
                dpadMode = navigationMode == NavigationMode.DPad,
                showStartPage = showStartPage,
                returnFocus = returnFocus,
                onBack = {
                    webView?.goBack()
                    onCloseOverlay()
                },
                onForward = {
                    webView?.goForward()
                    onCloseOverlay()
                },
                onRefresh = {
                    reloadPage(webView, pageState, guard, siteUrl, onRecreate = { creationAttempt++ })
                    onCloseOverlay()
                },
                onHome = onShowSites,
                onToggleBookmark = { pageUrl?.let { onToggleBookmark(it, pageState.title) } },
                onSwitchMode = {
                    onNavigationModeChange(if (navigationMode == NavigationMode.DPad) NavigationMode.Pointer else NavigationMode.DPad)
                    onCloseOverlay()
                },
                onStartPage = {
                    if (webView == null || pageState.rendererGone) {
                        pageState.rendererGone = false
                        creationAttempt++
                    } else {
                        guard.reloadSite(webView, siteUrl, siteUrl)
                    }
                    onCloseOverlay()
                },
                onOpenOverlay = onOpenOverlay,
                onDismiss = onOverlayBack,
            )
        }
    }
}

/**
 * Menu "Refresh": the same as whatever Retry does on the panel currently showing, or a normal
 * reload of the page that is shown.
 */
private fun reloadPage(
    webView: WebView?,
    pageState: PageState,
    guard: NavigationGuard,
    siteUrl: String,
    onRecreate: () -> Unit,
) {
    val error = pageState.mainFrameError
    when {
        webView == null -> onRecreate()
        pageState.rendererGone -> {
            pageState.rendererGone = false
            onRecreate()
        }
        error != null -> {
            pageState.mainFrameError = null
            retryPage(webView, guard, error.failedUrl, siteUrl)
        }
        else -> webView.reload()
    }
}

/**
 * Loads a page that failed again. A page on the site goes through [NavigationGuard.reloadSite], so
 * the visit's home domains stay; any other page (allowed once) is just a trusted load.
 */
private fun retryPage(webView: WebView, guard: NavigationGuard, failedUrl: String, siteUrl: String) {
    if (NavigationPolicy.domainOf(failedUrl) in guard.homeDomains) {
        guard.reloadSite(webView, failedUrl, siteUrl)
    } else {
        guard.loadTrusted(webView, failedUrl)
    }
}

@Composable
private fun BoxScope.WebViewHost(
    webView: WebView,
    siteUrl: String,
    openUrl: String,
    visitPosition: VisitPosition,
    pageState: PageState,
    fullscreen: FullscreenVideoState,
    mediaController: MediaController,
    guard: NavigationGuard,
    policyUi: PolicyUiState,
    keyRouter: KeyRouter,
    pageScripts: PageScripts,
    pageZoom: PageZoom,
    clickShield: ClickShield,
    browserSettings: BrowserSettings,
    navigationMode: NavigationMode,
    onNavigationModeChange: (NavigationMode) -> Unit,
    overlayOpen: Boolean,
    backCallback: PageBackCallback,
    onShowSites: () -> Unit,
    onAllowSite: (domain: String, always: Boolean) -> Unit,
    pendingLoad: PendingLoad?,
    onPendingLoadHandled: (token: Long) -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val hostView = LocalView.current
    val osd = remember(webView) { OsdState() }
    val activeVideo by mediaController.activeVideo.collectAsStateWithLifecycle()
    val fullscreenSession = fullscreen.current
    // Remembered here (per WebView), not inside RemoteInputLayer: the pointer keeps its position
    // across page loads and across an error panel coming and going.
    val pointerState = remember(webView) { PointerState() }
    val remoteInputMemory = remember(webView) { RemoteInputMemory() }
    val error = pageState.mainFrameError
    val askOpen = policyUi.pendingAsk != null
    // The ask dialog and the menu/Settings each take D-pad focus; while either is up the page
    // gets neither keys nor focus.
    val inputBlocked = askOpen || overlayOpen

    // Ties the WebView to the Activity lifecycle and destroys it when this screen leaves.
    DisposableEffect(webView, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                // Resume/pause JS timers, animations and media with the Activity, so a video
                // doesn't keep playing (and the CPU working) behind the TV's home screen.
                // pauseTimers/resumeTimers are process-wide; fine with a single WebView.
                Lifecycle.Event.ON_RESUME -> {
                    webView.onResume()
                    webView.resumeTimers()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    webView.onPause()
                    webView.pauseTimers()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // Back's popup and history steps act on this WebView while it is shown.
        backCallback.webView = webView

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            backCallback.webView = null
            // Never destroy a WebView that is still in full screen: end it first (detaches the
            // custom view and tells WebView).
            fullscreen.exitByUser()
            pageZoom.release()
            clickShield.release()
            // Destroys a pop-up catcher that may still be waiting for its URL.
            guard.release()
            // Detach first: destroy() on a WebView still attached to a window logs errors
            // and can leak. Then release its renderer and memory.
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.stopLoading()
            webView.destroy()
        }
    }

    // Later changes of Block ads; a LaunchedEffect (not a SideEffect) so it never touches a WebView
    // that onDispose has already destroyed.
    LaunchedEffect(webView, browserSettings.adBlocking) { clickShield.setEnabled(webView, browserSettings.adBlocking) }

    // Zoom before the load below (effects run in declaration order), so the very first document
    // is already zoomed; later changes re-run it.
    LaunchedEffect(webView, browserSettings.zoomPercent) { pageZoom.apply(webView, browserSettings.zoomPercent) }

    // Desktop site: the WebView was created with the right user agent, so only a change after
    // that sets it again and reloads (a user agent only applies to the next request).
    val context = LocalContext.current
    var appliedDesktopMode by remember(webView) { mutableStateOf(browserSettings.desktopMode) }
    LaunchedEffect(webView, browserSettings.desktopMode) {
        if (browserSettings.desktopMode == appliedDesktopMode) return@LaunchedEffect
        appliedDesktopMode = browserSettings.desktopMode
        webView.settings.userAgentString =
            DesktopUserAgent.forSettings(browserSettings.desktopMode, WebSettings.getDefaultUserAgent(context))
        webView.reload()
    }

    // Force dark websites: applied at creation; a later change reloads so the page is drawn again.
    var appliedForceDark by remember(webView) { mutableStateOf(browserSettings.forceDark) }
    LaunchedEffect(webView, browserSettings.forceDark) {
        if (browserSettings.forceDark == appliedForceDark) return@LaunchedEffect
        appliedForceDark = browserSettings.forceDark
        WebDarkening.apply(webView.settings, browserSettings.forceDark)
        webView.reload()
    }

    // Load only when the WebView or the URL changes, not on every recomposition. Through the
    // guard, so the site's domain becomes home and this load's server redirects are trusted.
    // A WebView rebuilt during the visit (Retry after a renderer crash, Refresh) reopens the last
    // page of the site the user was on, with the domains the visit had reached, not [openUrl].
    LaunchedEffect(webView, openUrl) {
        val resumeUrl = visitPosition.url
        if (resumeUrl == null) {
            guard.loadSite(webView, openUrl, siteUrl)
        } else {
            guard.reloadSite(webView, resumeUrl, siteUrl, reached = visitPosition.homeDomains)
        }
    }

    // An address the user opened that belongs to this visit: loaded here, after the load above so
    // it wins when the WebView was just created. An error panel for the old page makes way for it.
    LaunchedEffect(webView, pendingLoad?.token) {
        val load = pendingLoad ?: return@LaunchedEffect
        pageState.mainFrameError = null
        guard.loadInSite(webView, load.url)
        onPendingLoadHandled(load.token)
    }

    AndroidView(
        // Return the already-created WebView rather than building one here, so its lifetime
        // is owned by the remember/DisposableEffect above and not by AndroidView.
        factory = {
            webView.apply {
                // Give it D-pad focus once it is attached to the window.
                post { requestFocus() }
            }
        },
        // Runs again whenever `error`, `inputBlocked` or full screen changes. Hiding the WebView
        // takes it out of D-pad focus order so the Retry button can't lose focus to it. While the
        // ask dialog, menu or Settings is open the WebView is made unfocusable (which also clears
        // its focus), so D-pad focus search can only land on the overlay's buttons; afterwards
        // focus comes back here (or to the full-screen view, which FullscreenVideoHost handles).
        update = { view ->
            view.visibility = if (error == null) View.VISIBLE else View.INVISIBLE
            view.isFocusable = !inputBlocked
            view.isFocusableInTouchMode = !inputBlocked
            if (error == null && !inputBlocked && fullscreenSession == null && !view.hasFocus()) view.requestFocus()
        },
        modifier = Modifier.fillMaxSize(),
    )

    LoadingBar(
        progress = pageState.progress,
        visible = pageState.isLoading && error == null,
        modifier = Modifier.align(Alignment.TopStart),
    )

    // Full-screen video: above the WebView, below the OSD and pointer.
    if (fullscreenSession != null) {
        key(fullscreenSession) { FullscreenVideoHost(fullscreenSession, inputBlocked) }
    }
    FullscreenWindowEffects(hostView, webView, isFullscreen = fullscreenSession != null)

    // Keep the screen on only while the active video plays. Without a known video (agent
    // unsupported, or a frame it can't see) keep it on while full screen is showing instead.
    val keepScreenOn = activeVideo?.playing == true || (fullscreenSession != null && activeVideo == null)
    DisposableEffect(hostView, keepScreenOn) {
        hostView.keepScreenOn = keepScreenOn
        onDispose { hostView.keepScreenOn = false }
    }

    VideoOsd(state = osd, video = activeVideo, modifier = Modifier.fillMaxSize())

    // Remote input only while the page itself is visible. With the error panel, the ask dialog
    // or the menu/Settings up, the layer leaves composition, its key handler unregisters (KeyRouter then has
    // nothing to offer keys to), and the buttons get normal Compose D-pad focus.
    if (error == null && !inputBlocked) {
        RemoteInputLayer(
            webView = webView,
            fullscreen = fullscreen,
            mediaController = mediaController,
            osd = osd,
            state = pointerState,
            keyRouter = keyRouter,
            pageScripts = pageScripts,
            memory = remoteInputMemory,
            dpadMode = navigationMode == NavigationMode.DPad,
            onNavigationModeChange = onNavigationModeChange,
            modifier = Modifier.fillMaxSize(),
        )
    } else if (error != null) {
        MessagePanel(
            title = stringResource(R.string.browser_load_error_title),
            message = error.description,
            onRetry = {
                pageState.mainFrameError = null
                retryPage(webView, guard, error.failedUrl, siteUrl)
            },
            onShowSites = onShowSites,
        )
    }

    // Policy UI on top of everything: the hint never takes focus; the dialog takes it while open.
    PolicyHintOverlay(state = policyUi, modifier = Modifier.fillMaxSize())
    policyUi.pendingAsk?.takeIf { !overlayOpen }?.let { ask ->
        fun allow(always: Boolean) {
            policyUi.resolveAsk() ?: return
            onAllowSite(ask.domain, always)
            guard.allowOnceNow(ask.domain)
            guard.loadTrusted(webView, ask.url)
        }
        LeaveSiteDialog(
            domain = ask.domain,
            onAllowOnce = { allow(always = false) },
            onAlwaysAllow = { allow(always = true) },
            onBlock = { policyUi.resolveAsk() },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/**
 * Shows the view WebView handed us in onShowCustomView, filling the screen. Keyed by session in
 * the caller, so a new session gets a fresh AndroidView. The view's lifetime belongs to
 * FullscreenVideoState (it detaches the view when full screen ends), not to AndroidView.
 */
@Composable
private fun FullscreenVideoHost(session: FullscreenSession, inputBlocked: Boolean) {
    AndroidView(
        factory = {
            session.view.apply {
                // A View can have only one parent; be defensive in case WebView left it attached.
                (parent as? ViewGroup)?.removeView(this)
                setBackgroundColor(android.graphics.Color.BLACK)
                isFocusable = true
                // Focus moves here so fallback key events and typing go to the video.
                post { requestFocus() }
            }
        },
        // Unfocusable while an overlay or dialog is up, like the WebView; focus returns here after.
        update = { view ->
            view.isFocusable = !inputBlocked
            if (!inputBlocked && !view.hasFocus()) view.requestFocus()
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Window-level side effects of full screen: system bars and giving focus back afterwards. */
@Composable
private fun FullscreenWindowEffects(hostView: View, webView: WebView, isFullscreen: Boolean) {
    LaunchedEffect(isFullscreen) {
        if (isFullscreen) {
            // Bars are already hidden app-wide (MainActivity); re-assert in case a dialog or
            // the IME brought them back, so the video gets every pixel.
            hostView.context.findWindow()?.let { window ->
                WindowCompat.getInsetsController(window, hostView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
        } else if (!webView.hasFocus()) {
            // The full-screen view had focus and is gone; give it back to the page.
            webView.requestFocus()
        }
    }
}

/** Compose hands us the Activity's context, possibly wrapped (e.g. for theming). */
private tailrec fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}

/** Thin bar across the top while a page loads. */
@Composable
private fun LoadingBar(progress: Int, visible: Boolean, modifier: Modifier = Modifier) {
    val fraction by animateFloatAsState(targetValue = progress / 100f, label = "loadProgress")
    if (!visible) return
    Box(
        modifier = modifier
            .fillMaxWidth(fraction)
            .height(3.dp)
            .background(MaterialTheme.colorScheme.primary),
    )
}

/**
 * Centered title, message, a focused Retry button and an All sites button next to it.
 * Used for load errors, renderer crashes and a missing WebView.
 */
@Composable
private fun MessagePanel(title: String, message: String, onRetry: () -> Unit, onShowSites: () -> Unit) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { retryFocus.requestFocus() }

    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(58.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 720.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            // A Row, so Left/Right moves between the buttons with the D-pad.
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Button(onClick = onRetry, modifier = Modifier.focusRequester(retryFocus)) {
                    Text(stringResource(R.string.browser_retry))
                }
                Button(onClick = onShowSites) {
                    Text(stringResource(R.string.browser_all_sites))
                }
            }
        }
    }
}

@Composable
private fun MessagePanelPreview(theme: ThemeMode) {
    VideoWebBrowserTheme(theme) {
        MessagePanel(
            title = stringResource(R.string.browser_load_error_title),
            message = stringResource(R.string.ssl_error_untrusted),
            onRetry = {},
            onShowSites = {},
        )
    }
}

@Preview(device = Devices.TV_1080p)
@Composable
private fun MessagePanelDarkPreview() = MessagePanelPreview(ThemeMode.Dark)

@Preview(device = Devices.TV_1080p)
@Composable
private fun MessagePanelLightPreview() = MessagePanelPreview(ThemeMode.Light)

private data class MainFrameError(val failedUrl: String, val description: String)

/**
 * Compose-observable page state, written by the WebView clients through [PageListener].
 * WebView callbacks arrive on the main thread, so writing snapshot state here is safe.
 */
@Stable
/**
 * The last page of the site this visit showed, and the visit's home domains at that moment.
 * Only on-site pages count (the [ResumePolicy] rule), so a rebuilt WebView never makes a page the
 * user only allowed once into "home". Plain fields: nothing draws from them.
 */
private class VisitPosition {
    var url: String? = null
        private set
    var homeDomains: Set<String> = emptySet()
        private set

    fun onPageVisited(url: String, homeDomains: Set<String>) {
        if (!ResumePolicy.shouldRemember(url, homeDomains)) return
        this.url = url
        this.homeDomains = homeDomains
    }
}

private class PageState : PageListener {
    var progress by mutableIntStateOf(0)
    var isLoading by mutableStateOf(false)
    var mainFrameError by mutableStateOf<MainFrameError?>(null)
    var rendererGone by mutableStateOf(false)

    /** The page the WebView last reported, for the menu's Bookmark row. */
    var url by mutableStateOf<String?>(null)
        private set

    /** The title of [url], or null while the page hasn't reported one. */
    var title by mutableStateOf<String?>(null)
        private set

    // The page [title] belongs to; a title that arrives for another page is dropped on the next URL.
    private var titleUrl: String? = null

    /** The title if it arrived for [url], else null. */
    fun titleFor(url: String): String? = title.takeIf { titleUrl == url }

    override fun onUrlChanged(url: String) {
        this.url = url
        if (titleUrl != url) title = null
    }

    override fun onTitle(url: String?, title: String) {
        this.title = title
        titleUrl = url
    }

    override fun onPageStarted(url: String) {
        isLoading = true
        mainFrameError = null
    }

    override fun onPageFinished(url: String) {
        isLoading = false
    }

    override fun onProgressChanged(progress: Int) {
        this.progress = progress
        if (progress < 100) isLoading = true
    }

    override fun onMainFrameError(failedUrl: String, description: String) {
        mainFrameError = MainFrameError(failedUrl, description)
    }

    override fun onRenderProcessGone() {
        isLoading = false
        mainFrameError = null
        rendererGone = true
    }
}
