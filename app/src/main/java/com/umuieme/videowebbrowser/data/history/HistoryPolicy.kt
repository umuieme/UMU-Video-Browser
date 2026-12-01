package com.umuieme.videowebbrowser.data.history

import com.umuieme.videowebbrowser.browser.policy.NavigationPolicy

/** Decides what goes into the history table. Pure Kotlin. */
object HistoryPolicy {

    /**
     * True for an http(s) page with a host. That skips `about:blank`, `data:`, `intent:` and the
     * error pages. A page on another site that the user allowed once is recorded: it was visited.
     */
    fun shouldRecord(url: String): Boolean = NavigationPolicy.domainOf(url) != null

    /**
     * The trimmed [title] when it is worth storing, otherwise null. A blank title and a title equal
     * to the [url] (WebView reports the URL for a page without a `<title>`) are not.
     */
    fun usableTitle(title: String?, url: String): String? {
        val trimmed = title?.trim().orEmpty()
        return trimmed.takeIf { it.isNotEmpty() && it != url }
    }
}
