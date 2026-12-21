package com.umuieme.videowebbrowser.browser.policy

/**
 * Pure URL comparisons for pop-ups, kept apart from the WebView classes so they are unit-tested.
 * Both normalise the same way: http(s) only, lowercase scheme and host, fragment dropped, an empty
 * path read as `/`.
 */
object PopupLinkMatch {

    /** True when a pop-up to [popupUrl] is the link whose href is [anchorHref] (the touched link). */
    fun isLinkClick(popupUrl: String, anchorHref: String?): Boolean {
        val anchor = normalize(anchorHref ?: return false) ?: return false
        return normalize(popupUrl) == anchor
    }

    /** True when [popupUrl] is the page [currentUrl] that is already showing. */
    fun isSamePage(popupUrl: String, currentUrl: String?): Boolean {
        val current = normalize(currentUrl ?: return false) ?: return false
        return normalize(popupUrl) == current
    }

    private fun normalize(url: String): String? {
        val trimmed = url.trim().substringBefore('#')
        val scheme = UrlParts.parse(trimmed)?.scheme ?: return null
        if (scheme != "http" && scheme != "https") return null
        val afterScheme = trimmed.substringAfter("//", missingDelimiterValue = "")
        val authority = afterScheme.takeWhile { it != '/' && it != '?' }
        if (authority.isEmpty()) return null
        val tail = afterScheme.substring(authority.length)
        val path = if (tail.isEmpty() || tail.startsWith("?")) "/$tail" else tail
        return "$scheme://${authority.lowercase()}$path"
    }
}
