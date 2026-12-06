package com.umuieme.videowebbrowser.browser.policy

import android.os.Message
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import com.umuieme.videowebbrowser.BuildConfig
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The user's per-site choices, owned by the ViewModel. Both sets hold registrable domains. */
data class SitePermissions(
    val allowlist: Set<String> = emptySet(),
    val allowedOnce: Set<String> = emptySet(),
)

/** What the navigation guard tells the UI. Called on the main thread. */
interface PolicyListener {
    /** A navigation or pop-up to [domain] was blocked: show a brief hint. */
    fun onBlocked(domain: String)

    /**
     * The user clicked a link to another site. Return true if the ask dialog is now showing;
     * false (another question is already open) makes the guard block it instead.
     */
    fun onAsk(url: String, domain: String): Boolean

    /** A download was ignored. */
    fun onDownloadBlocked()
}

/**
 * Android-side glue between one WebView's callbacks and the pure [NavigationPolicy] and
 * [AdBlocker]. Owns the live context the policy needs (home domains, the latest permissions,
 * the app-started load currently in progress) and the pop-up catcher. One per WebView.
 *
 * Threads: everything runs on the main thread except [shouldBlockRequest], which WebView calls
 * on its background network threads. That method only reads [exemptDomains] (a `@Volatile`
 * reference to an immutable set, replaced as a whole on the main thread), [adBlockingEnabled]
 * (a `@Volatile` Boolean) and the [AdBlockerHolder], so it needs no locks.
 */
class NavigationGuard(
    private val adBlockerHolder: AdBlockerHolder,
    private val listener: PolicyListener,
) {
    /**
     * Registrable domains that count as "the site itself" for this WebView: the current site's
     * domain, plus domains its loads redirected to. Read by the resume check; other saved sites
     * are deliberately not in it.
     */
    var homeDomains: Set<String> = emptySet()
        private set
    private var permissions = SitePermissions()

    /**
     * Set by [loadSite], [loadInSite] and [loadTrusted] until the page finishes. While set, server redirects are
     * allowed (see NavigationPolicy rule 5). For [loadSite] the landing domain is also added to
     * [homeDomains].
     */
    private var trustedLoad: TrustedLoad? = null

    @Volatile
    private var exemptDomains: Set<String> = emptySet()

    /**
     * The "Block ads" setting. Only the ad-domain list depends on it; the navigation policy always
     * runs. Changes apply from the next request, so ads already loaded stay until a reload.
     */
    @Volatile
    var adBlockingEnabled = true

    private val blockedOnPage = AtomicInteger()

    /** Debug only: ad hosts already logged on this page, so each shows once. Written from request threads. */
    private val blockedHostsOnPage = ConcurrentHashMap.newKeySet<String>()

    /** The link the user touched last, read when a pop-up opens; see [onCreateWindow]. */
    private var pendingAnchorHref: String? = null
    private var pendingImageLink = false

    private val popupCatcher = PopupCatcher(::onNewWindowUrl)

    /** The WebView this guard serves; set by the load methods, used to open same-site pop-ups. */
    private var webView: WebView? = null

    /** Latest allowlist and allowed-once sets. Takes effect for the next navigation and request. */
    fun updatePermissions(newPermissions: SitePermissions) {
        permissions = newPermissions
        refreshExemptions()
    }

    /**
     * Records a domain as allowed once right away. The ViewModel's copy arrives a frame later
     * through [updatePermissions]; without this, the load started right after "Allow once"
     * could race it and be asked about again.
     */
    fun allowOnceNow(domain: String) {
        permissions = permissions.copy(allowedOnce = permissions.allowedOnce + domain)
        refreshExemptions()
    }

    /**
     * Loads a page of the current site, e.g. the saved last page or its start page. The site's
     * domain (and [url]'s, see [HomeDomains.initial]) becomes home, and the load's server
     * redirects are trusted and add their landing domain to home.
     */
    fun loadSite(webView: WebView, url: String, siteUrl: String) {
        this.webView = webView
        homeDomains = HomeDomains.initial(siteUrl, url)
        refreshExemptions()
        trustedLoad = TrustedLoad(isHome = true)
        webView.loadUrl(url)
    }

    /**
     * Like [loadSite], but for a page of the visit already under way ("Site start page", Retry,
     * a rebuilt WebView): home becomes [reached] (by default this guard's [homeDomains], which
     * hold the domains earlier redirects added) plus the site's and [url]'s. Resetting them would
     * turn pages the visit already reached into "another site".
     */
    fun reloadSite(webView: WebView, url: String, siteUrl: String, reached: Set<String> = homeDomains) {
        this.webView = webView
        homeDomains = reached + HomeDomains.initial(siteUrl, url)
        refreshExemptions()
        trustedLoad = TrustedLoad(isHome = true)
        webView.loadUrl(url)
    }

    /**
     * Loads [url], an address the user opened that is on the current visit's domains, as a trusted
     * load. Unlike [loadSite] it keeps [homeDomains] as they are (they already hold what the visit
     * has reached), and a redirect landing is added to them like for [loadSite].
     */
    fun loadInSite(webView: WebView, url: String) {
        this.webView = webView
        trustedLoad = TrustedLoad(isHome = true)
        webView.loadUrl(url)
    }

    /**
     * Loads [url] as an app-started load: its server redirects are trusted. Use for approved Ask
     * targets, same-site pop-ups and a Retry of a page that isn't on the site (a Retry on the
     * site goes through [loadSite]). Note that loadUrl() itself never goes through
     * shouldOverrideUrlLoading; only its redirects do.
     */
    fun loadTrusted(webView: WebView, url: String) {
        this.webView = webView
        trustedLoad = TrustedLoad(isHome = false)
        webView.loadUrl(url)
    }

    /** shouldOverrideUrlLoading: true means "cancel this navigation". */
    fun shouldOverride(request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        val frame = if (request.isForMainFrame) "main" else "iframe"
        val decision = NavigationPolicy.decide(
            NavigationRequest(
                url = url,
                isMainFrame = request.isForMainFrame,
                hasGesture = request.hasGesture(),
                isRedirect = request.isRedirect,
                trustedRedirect = trustedLoad != null,
                adHost = isAdHost(url),
                homeLoad = trustedLoad?.isHome == true,
            ),
            context(),
        )
        return when (decision) {
            NavigationDecision.Allow -> {
                debugLog { "$frame allow${if (request.isRedirect) " (redirect)" else ""} $url" }
                false
            }
            is NavigationDecision.Block -> {
                onBlockedDecision(decision, url, frame)
                true
            }
            is NavigationDecision.Ask -> {
                debugLog { "ask ($frame) $url" }
                if (!listener.onAsk(url, decision.domain)) listener.onBlocked(decision.domain)
                true
            }
        }
    }

    /**
     * WebChromeClient.onCreateWindow: catch the pop-up's URL with a throwaway WebView. First reads
     * what the user touched last (the WebView's hit test, set by the real touch our pointer and
     * D-pad OK inject), so [onNewWindowUrl] can tell a clicked link from a script's window.open.
     */
    fun onCreateWindow(opener: WebView, resultMsg: Message): Boolean {
        webView = opener
        val hit = opener.hitTestResult
        pendingAnchorHref = hit.extra.takeIf { hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE }
        pendingImageLink = hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
        return popupCatcher.catchWindow(opener, resultMsg)
    }

    private fun onNewWindowUrl(url: String) {
        val fromLinkClick = pendingImageLink || PopupLinkMatch.isLinkClick(url, pendingAnchorHref)
        pendingAnchorHref = null
        pendingImageLink = false
        val request = NavigationRequest(
            url = url,
            isMainFrame = true,
            // onCreateWindow only happens after a gesture (JS can't open windows on its own).
            hasGesture = true,
            isRedirect = false,
            fromNewWindow = true,
            adHost = isAdHost(url),
            fromLinkClick = fromLinkClick,
        )
        when (val decision = NavigationPolicy.decide(request, context())) {
            NavigationDecision.Allow -> openSameSitePopup(url, fromLinkClick)
            is NavigationDecision.Block -> {
                debugLog { "popup $url link=$fromLinkClick -> ${decision.outcome()}" }
                onBlockedDecision(decision, url, frame = null)
            }
            // The policy never asks for new windows; treat it as blocked if that ever changes.
            is NavigationDecision.Ask -> listener.onBlocked(decision.domain)
        }
    }

    /** A clicked same-site link: open it here, replacing the current page, unless it is the page already showing. */
    private fun openSameSitePopup(url: String, fromLinkClick: Boolean) {
        val view = webView ?: return
        if (PopupLinkMatch.isSamePage(url, view.url)) {
            debugLog { "popup $url link=$fromLinkClick -> ignored same page" }
            return
        }
        debugLog { "popup $url link=$fromLinkClick -> opened in place" }
        loadTrusted(view, url)
    }

    private fun NavigationDecision.Block.outcome() = when (reason) {
        BlockReason.ScriptPopUp -> "swallowed ScriptPopUp"
        else -> "blocked $reason"
    }

    private fun isAdHost(url: String): Boolean {
        if (!adBlockingEnabled) return false
        val host = UrlParts.parse(url)?.host
        return adBlockerHolder.adBlocker?.isBlocked(host, exemptDomains) == true
    }

    /**
     * shouldInterceptRequest, on a WebView background thread: true means "answer with an empty
     * response". Main-frame documents belong to the navigation policy, not the ad list.
     */
    fun shouldBlockRequest(host: String?, isMainFrame: Boolean): Boolean {
        val blocked = AdRequestFilter.shouldBlock(
            adBlockerHolder.adBlocker, adBlockingEnabled, host, isMainFrame, exemptDomains,
        )
        if (blocked && BuildConfig.DEBUG) {
            blockedOnPage.incrementAndGet()
            if (host != null && blockedHostsOnPage.add(host)) Log.d(TAG, "ad-blocked $host")
        }
        return blocked
    }

    /** Main-frame onPageStarted: [url] is where the load actually landed after redirects. */
    fun onPageStarted(url: String) {
        blockedOnPage.set(0)
        blockedHostsOnPage.clear()
        popupCatcher.releaseParked()
        if (trustedLoad?.isHome == true) {
            NavigationPolicy.domainOf(url)?.let { landed ->
                if (landed !in homeDomains) {
                    homeDomains = homeDomains + landed
                    refreshExemptions()
                    debugLog { "home redirected to $landed; treating it as home too" }
                }
            }
        }
    }

    fun onPageFinished(url: String) {
        trustedLoad = null
        debugLog { "blocked ${blockedOnPage.get()} ad requests on $url" }
    }

    /** Call when the WebView is destroyed. */
    fun release() {
        popupCatcher.release()
        webView = null
    }

    private fun context() = PolicyContext(homeDomains, permissions.allowlist, permissions.allowedOnce)

    private fun refreshExemptions() {
        exemptDomains = homeDomains + permissions.allowlist + permissions.allowedOnce
    }

    private fun onBlockedDecision(decision: NavigationDecision.Block, url: String, frame: String?) {
        if (frame != null) debugLog { "blocked ${decision.reason} ($frame) $url" }
        // Ad-list hits and script pop-ups are silent, and so are intent:, market: and other
        // schemes, which have no domain to show.
        if (decision.reason == BlockReason.AdDomain || decision.reason == BlockReason.ScriptPopUp) return
        decision.domain?.let(listener::onBlocked)
    }

    private inline fun debugLog(message: () -> String) {
        if (BuildConfig.DEBUG) Log.d(TAG, message())
    }

    private class TrustedLoad(val isHome: Boolean)

    private companion object {
        const val TAG = "VWB-Policy"
    }
}
