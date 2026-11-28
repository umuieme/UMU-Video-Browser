package com.umuieme.videowebbrowser.ui.nav

import com.umuieme.videowebbrowser.data.sites.Site
import org.junit.Assert.assertEquals
import org.junit.Test

class AppNavigatorTest {

    private fun site(id: Long = 1, lastUrl: String? = null) =
        Site(id = id, name = "n", url = "https://example.com", lastUrl = lastUrl, position = 0, createdAt = 0)

    @Test
    fun `start stack depends on onboarding`() {
        assertEquals(listOf(AppRoute.Onboarding), AppNavigator.startStack(onboardingDone = false))
        assertEquals(listOf(AppRoute.Home), AppNavigator.startStack(onboardingDone = true))
    }

    @Test
    fun `push adds on top`() {
        assertEquals(listOf(AppRoute.Home, AppRoute.Settings), AppNavigator.push(listOf(AppRoute.Home), AppRoute.Settings))
    }

    @Test
    fun `pop removes the top`() {
        assertEquals(listOf(AppRoute.Home), AppNavigator.pop(listOf(AppRoute.Home, AppRoute.Settings)))
    }

    @Test
    fun `pop never empties the stack`() {
        assertEquals(listOf(AppRoute.Home), AppNavigator.pop(listOf(AppRoute.Home)))
        assertEquals(listOf(AppRoute.Onboarding), AppNavigator.pop(listOf(AppRoute.Onboarding)))
    }

    @Test
    fun `openSite uses the start url when there is no last page`() {
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Browser(1, "https://example.com")),
            AppNavigator.openSite(listOf(AppRoute.Home), site()),
        )
    }

    @Test
    fun `openSite resumes the last page`() {
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Browser(7, "https://example.com/deep")),
            AppNavigator.openSite(listOf(AppRoute.Home), site(id = 7, lastUrl = "https://example.com/deep")),
        )
    }

    @Test
    fun `finishOnboarding gives Home under the Browser`() {
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Browser(3, "https://example.com")),
            AppNavigator.finishOnboarding(site(id = 3)),
        )
    }

    @Test
    fun `openVisit replaces the current visit and keeps Home underneath`() {
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Browser(2, "https://b.com/x")),
            AppNavigator.openVisit(listOf(AppRoute.Home, AppRoute.Browser(1, "https://a.com")), 2, "https://b.com/x"),
        )
    }

    @Test
    fun `openVisit from Home pushes an unsaved visit`() {
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Browser(null, "https://c.test")),
            AppNavigator.openVisit(listOf(AppRoute.Home), null, "https://c.test"),
        )
    }

    @Test
    fun `toHome from browser pops to Home`() {
        assertEquals(
            listOf(AppRoute.Home),
            AppNavigator.toHome(listOf(AppRoute.Home, AppRoute.Browser(1, "x"))),
        )
    }

    @Test
    fun `toHome from Settings pops to Home`() {
        assertEquals(listOf(AppRoute.Home), AppNavigator.toHome(listOf(AppRoute.Home, AppRoute.Settings)))
    }

    @Test
    fun `toHome from Home is unchanged`() {
        assertEquals(listOf(AppRoute.Home), AppNavigator.toHome(listOf(AppRoute.Home)))
    }

    @Test
    fun `toHome without Home becomes just Home`() {
        assertEquals(listOf(AppRoute.Home), AppNavigator.toHome(listOf(AppRoute.Onboarding)))
    }

    @Test
    fun `replayOnboarding keeps Home underneath`() {
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Onboarding),
            AppNavigator.replayOnboarding(listOf(AppRoute.Home, AppRoute.Settings)),
        )
        assertEquals(
            listOf(AppRoute.Home, AppRoute.Onboarding),
            AppNavigator.replayOnboarding(listOf(AppRoute.Home, AppRoute.Browser(1, "x"))),
        )
    }
}
