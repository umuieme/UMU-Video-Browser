package com.umuieme.videowebbrowser.browser.policy

/**
 * Remembers the last same-site script pop-up that was swallowed after a click, so that the user
 * clicking again and getting the same pop-up opens it.
 *
 * Why: a site's own button that calls `window.open('/watch/1')` looks exactly like an ad script
 * that opens a same-site landing page on the first click (both follow a user gesture, neither is a
 * link). The first one is swallowed silently ([BlockReason.ScriptPopUp]). Ad scripts normally fire
 * once: the parked window (see [PopupCatcher]) makes them believe they succeeded. So the same URL
 * again, after another click, within [windowMs], is the user asking for it. Pure: the caller
 * passes the time, so it is unit-tested.
 */
class RepeatedPopup(private val windowMs: Long = WINDOW_MS) {

    private var lastUrl: String? = null
    private var lastAtMs = 0L

    /**
     * True when [url] repeats the swallowed pop-up within [windowMs]. A match is used up, so a
     * third pop-up starts over.
     */
    fun isRepeat(url: String, nowMs: Long): Boolean {
        val repeat = PopupLinkMatch.isLinkClick(url, lastUrl) && nowMs - lastAtMs in 0..windowMs
        if (repeat) clear()
        return repeat
    }

    /** A same-site script pop-up after a click was swallowed. */
    fun remember(url: String, nowMs: Long) {
        lastUrl = url
        lastAtMs = nowMs
    }

    /** Forget it (a new page). */
    fun clear() {
        lastUrl = null
    }

    companion object {
        const val WINDOW_MS = 10_000L
    }
}
