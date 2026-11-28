package com.umuieme.videowebbrowser.browser.policy

/** Decides which pages are saved as a site's "resume here" page. Pure Kotlin. */
object ResumePolicy {

    /**
     * True for an http(s) page whose registrable domain is one of [homeDomains]. That skips
     * `about:blank`, `data:` and error pages, and pages on another site that the user allowed once.
     */
    fun shouldRemember(url: String, homeDomains: Set<String>): Boolean {
        val domain = NavigationPolicy.domainOf(url) ?: return false
        return domain in homeDomains
    }
}
