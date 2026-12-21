package com.umuieme.videowebbrowser.browser.policy

/**
 * One navigation WebView asks us about.
 *
 * @param isMainFrame true for the top-level page, false for an iframe.
 * @param hasGesture true when the navigation follows a real user action (our injected clicks
 *   count; page timers and script-only redirects don't).
 * @param isRedirect true for a server (HTTP 3xx) redirect of a navigation already in progress.
 * @param fromNewWindow true when the page asked for a new window (window.open, target=_blank).
 * @param trustedRedirect true while a load the *app* started (home page, Retry, an approved
 *   "Allow once") is still redirecting. Only server redirects benefit from it; see [NavigationPolicy].
 * @param adHost true when the target host is on the ad list (computed by the guard; always false
 *   while "Block ads" is off).
 * @param homeLoad true while a load of the user's own site (not an approved Ask target) is redirecting.
 * @param fromLinkClick true when a new window is the link the user clicked, not a script's window.open.
 */
data class NavigationRequest(
    val url: String,
    val isMainFrame: Boolean,
    val hasGesture: Boolean,
    val isRedirect: Boolean,
    val fromNewWindow: Boolean = false,
    val trustedRedirect: Boolean = false,
    val adHost: Boolean = false,
    val homeLoad: Boolean = false,
    val fromLinkClick: Boolean = false,
)

/**
 * What the policy knows about the user's choices. All sets hold registrable domains
 * (see [DomainUtils.registrableDomain]).
 *
 * @param homeDomains the chosen site, plus the domain it redirected to at launch, if any.
 * @param allowlist "Always allow", persisted in DataStore.
 * @param allowedOnce "Allow once", in memory for this app session.
 */
data class PolicyContext(
    val homeDomains: Set<String>,
    val allowlist: Set<String> = emptySet(),
    val allowedOnce: Set<String> = emptySet(),
)

enum class BlockReason {
    /** intent:, market:, tel:, javascript: and anything else that isn't http(s). */
    UnsupportedScheme,

    /** http(s) URL without a usable host. */
    InvalidUrl,

    /** A new window to another site. Pop-ups are never worth a question. */
    PopUp,

    /**
     * A target on the ad list. No question, and no hint, except when the user is waiting for the
     * page: a load they approved (Allow once, a same-site pop-up) redirected there, or they pressed
     * OK on a link to it. Then the guard shows the "Blocked" hint.
     */
    AdDomain,

    /**
     * A same-site window a script opened (window.open), not a link the user clicked. Silent; the
     * guard opens it when another click opens the same URL again soon after ([RepeatedPopup]).
     */
    ScriptPopUp,

    /** A navigation to another site that no user action caused (script timer, ad script). */
    NoGesture,

    /** A redirect hop to another site that the app didn't start. */
    Redirect,
}

sealed interface NavigationDecision {
    data object Allow : NavigationDecision

    /** @param domain registrable domain of the target, null when it has none (other schemes). */
    data class Block(val reason: BlockReason, val domain: String?) : NavigationDecision

    /** The user clicked a link to another site: ask before leaving. */
    data class Ask(val domain: String) : NavigationDecision
}

/**
 * Decides whether a navigation keeps the user on their chosen site. Pure Kotlin: no WebView,
 * no Android types, so every rule is covered by unit tests. Rules, first match wins:
 *
 * 1. Not http(s) → Block. A WebView can't show intent:/market: anyway; it would only display an
 *    error page, or an ad would try to launch the Play Store.
 * 2. Listed ad host → Block, in any frame and in new windows. Exceptions: a server
 *    redirect of the user's own site load (the start URL may redirect to a listed CDN), and an
 *    iframe server redirect (the hop may be the player's own CDN; only script navigations of an
 *    iframe are judged). In practice WebView rarely calls shouldOverrideUrlLoading for iframe
 *    navigations, so the iframe part is a safety net; the request filter stops listed hosts there.
 * 3. Iframe (not main frame, not a new window) → Allow. Embedded players are cross-origin
 *    iframes; their requests are governed by ad-domain request blocking.
 * 4. Same site as home, allowlisted, or allowed once → Allow. A new window to such a site only
 *    when the user clicked its link; a script's window.open is blocked silently.
 * 5. New window to another site → Block (no question for pop-ups).
 * 6. Server redirect of a load the app started → Allow (e.g. start URL `site.com` → `site.tv`,
 *    or an approved short link redirecting to its target).
 * 7. Another site, user gesture, not a redirect → Ask.
 * 8. Anything else (no gesture, or a redirect chain) → Block.
 */
object NavigationPolicy {

    fun decide(request: NavigationRequest, context: PolicyContext): NavigationDecision {
        val parts = UrlParts.parse(request.url)
        if (parts?.scheme != "http" && parts?.scheme != "https") {
            return NavigationDecision.Block(BlockReason.UnsupportedScheme, domain = null)
        }
        val isIframe = !request.isMainFrame && !request.fromNewWindow
        if (request.adHost && !(request.isRedirect && (request.homeLoad || isIframe))) {
            return NavigationDecision.Block(BlockReason.AdDomain, DomainUtils.registrableDomain(parts.host))
        }
        if (isIframe) return NavigationDecision.Allow

        val domain = DomainUtils.registrableDomain(parts.host)
            ?: return NavigationDecision.Block(BlockReason.InvalidUrl, domain = null)
        if (domain in context.homeDomains || domain in context.allowlist || domain in context.allowedOnce) {
            return if (request.fromNewWindow && !request.fromLinkClick) {
                NavigationDecision.Block(BlockReason.ScriptPopUp, domain)
            } else {
                NavigationDecision.Allow
            }
        }
        return when {
            request.fromNewWindow -> NavigationDecision.Block(BlockReason.PopUp, domain)
            request.isRedirect && request.trustedRedirect -> NavigationDecision.Allow
            request.hasGesture && !request.isRedirect -> NavigationDecision.Ask(domain)
            request.isRedirect -> NavigationDecision.Block(BlockReason.Redirect, domain)
            else -> NavigationDecision.Block(BlockReason.NoGesture, domain)
        }
    }

    /** Registrable domain of [url]'s host, or null for non-http(s) or host-less URLs. */
    fun domainOf(url: String): String? {
        val parts = UrlParts.parse(url) ?: return null
        if (parts.scheme != "http" && parts.scheme != "https") return null
        return DomainUtils.registrableDomain(parts.host)
    }
}

/**
 * Scheme and host of a URL. Hand-parsed rather than java.net.URI, which throws on characters
 * that real pages put in URLs (`|`, unescaped spaces); and android.net.Uri isn't usable in JVM
 * unit tests.
 */
internal data class UrlParts(val scheme: String, val host: String?) {
    companion object {
        fun parse(url: String): UrlParts? {
            val trimmed = url.trim()
            val colon = trimmed.indexOf(':')
            if (colon <= 0) return null
            val scheme = trimmed.substring(0, colon).lowercase()
            if (!scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }) return null
            val rest = trimmed.substring(colon + 1)
            if (!rest.startsWith("//")) return UrlParts(scheme, host = null)

            // //user:pass@host:port/path?query#fragment → host:port
            val authority = rest.substring(2).takeWhile { it != '/' && it != '?' && it != '#' && it != '\\' }
            val hostAndPort = authority.substringAfterLast('@')
            val host = if (hostAndPort.startsWith("[")) {
                hostAndPort.substringBefore(']') + "]" // IPv6 literal; DomainUtils strips brackets.
            } else {
                hostAndPort.substringBefore(':')
            }
            return UrlParts(scheme, DomainUtils.normalizeHost(host))
        }
    }
}
