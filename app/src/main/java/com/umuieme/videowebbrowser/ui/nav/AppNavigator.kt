package com.umuieme.videowebbrowser.ui.nav

import com.umuieme.videowebbrowser.data.sites.Site

/**
 * Back stack transitions as pure functions, so the navigation rules are unit-tested without
 * Android. The stack's last element is the screen being shown.
 */
object AppNavigator {

    /** Where the app starts: onboarding on first run, otherwise always the Home grid. */
    fun startStack(onboardingDone: Boolean): List<AppRoute> =
        listOf(if (onboardingDone) AppRoute.Home else AppRoute.Onboarding)

    fun push(stack: List<AppRoute>, route: AppRoute): List<AppRoute> = stack + route

    /** Removes the top screen. The last screen is never removed, so the stack is never empty. */
    fun pop(stack: List<AppRoute>): List<AppRoute> = if (stack.size > 1) stack.dropLast(1) else stack

    /** Shows [site], resuming its last page when it has one. */
    fun openSite(stack: List<AppRoute>, site: Site): List<AppRoute> = push(stack, browserRoute(site))

    /** After onboarding: Home underneath and the new site on top, so Back from it lands on Home. */
    fun finishOnboarding(site: Site): List<AppRoute> = listOf(AppRoute.Home, browserRoute(site))

    /**
     * Opens [url] as a visit with Home underneath, replacing whatever visit or screen was above
     * Home, so Back from it lands on Home. [siteId] null makes an unsaved visit.
     */
    fun openVisit(stack: List<AppRoute>, siteId: Long?, url: String): List<AppRoute> =
        push(toHome(stack), AppRoute.Browser(siteId, url))

    /** Pops down to the Home screen. A stack without Home (onboarding) becomes just Home. */
    fun toHome(stack: List<AppRoute>): List<AppRoute> {
        val home = stack.indexOf(AppRoute.Home)
        return if (home < 0) listOf(AppRoute.Home) else stack.take(home + 1)
    }

    /** Run setup again: Home stays underneath, so Back from the first step returns to it. */
    fun replayOnboarding(stack: List<AppRoute>): List<AppRoute> = push(toHome(stack), AppRoute.Onboarding)

    private fun browserRoute(site: Site) = AppRoute.Browser(site.id, site.lastUrl ?: site.url)
}
