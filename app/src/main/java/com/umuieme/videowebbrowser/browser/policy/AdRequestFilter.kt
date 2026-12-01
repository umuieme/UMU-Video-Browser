package com.umuieme.videowebbrowser.browser.policy

/**
 * The decision "answer this sub-resource request with nothing?", without any WebView classes so
 * it is unit-tested on the JVM. Only the ad-domain list is involved: pop-up, redirect and
 * `intent:` blocking belong to [NavigationPolicy] and never depend on the ad-blocking setting.
 */
object AdRequestFilter {

    /**
     * True when the request to [host] should be blocked: ad blocking is [enabled], the list is
     * loaded ([blocker] non-null), the request isn't for a main-frame document (those belong to
     * the navigation policy) and the host is listed and not in [exemptDomains].
     */
    fun shouldBlock(
        blocker: AdBlocker?,
        enabled: Boolean,
        host: String?,
        isMainFrame: Boolean,
        exemptDomains: Set<String>,
    ): Boolean {
        if (!enabled || isMainFrame || blocker == null) return false
        return blocker.isBlocked(host, exemptDomains)
    }
}
