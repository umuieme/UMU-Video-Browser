package com.umuieme.videowebbrowser.browser.policy

/** Which domains count as "the site itself" when a site is opened. Pure Kotlin. */
object HomeDomains {

    /**
     * The domain of the site's start page plus the domain of the page being opened, which can
     * differ when a saved deep page sits on a domain the start page redirected to. Safe, because
     * [ResumePolicy] only saves pages whose domain was already home. Unparsable URLs add nothing.
     */
    fun initial(siteUrl: String, openUrl: String): Set<String> =
        setOfNotNull(NavigationPolicy.domainOf(siteUrl), NavigationPolicy.domainOf(openUrl))
}
