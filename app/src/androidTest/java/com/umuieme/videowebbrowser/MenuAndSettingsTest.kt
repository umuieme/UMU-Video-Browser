package com.umuieme.videowebbrowser

import android.view.KeyEvent
import android.webkit.WebSettings
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.umuieme.videowebbrowser.R
import com.umuieme.videowebbrowser.ui.UiTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Milestone 7 remote-user flows: hold-Back menu, Settings, zoom, desktop site, D-pad mode. */
class MenuAndSettingsTest : BrowserTestHarness() {

    private fun focusedTag(tag: String) = runCatching { compose.onNodeWithTag(tag).assertIsFocused() }.isSuccess

    // The OnClick semantics action, not a touch: touch events would put the window in touch
    // mode, which is not how a remote user presses a row.
    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun settings() = runBlocking { repository.browserSettings.first() }

    private fun launchOnPage() {
        launchOnSite()
    }

    // 1
    @Test
    fun holdBackOpensMenuAndBackAndHoldBackCloseIt() {
        launchOnPage()
        openMenu()
        waitUntil("Refresh is focused") { focusedTag(UiTags.MENU_REFRESH) }

        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitUntil("Home is focused") { focusedTag(UiTags.MENU_HOME) }

        closeMenuWithBack()

        openMenu()
        holdBack { !nodeExists(UiTags.MENU) }
        assertFalse(nodeExists(UiTags.MENU))
    }

    // 2
    @Test
    fun holdBackOnOnboardingDoesNothing() {
        launchOnboarding()
        awaitNode(UiTags.ONBOARDING)
        holdBackExpectingNothing()
        assertFalse(nodeExists(UiTags.MENU))
        assertTrue(scenario!!.state != Lifecycle.State.DESTROYED)
    }

    // 3
    @Test
    fun menuOpensSettingsAndBackWalksBack() {
        launchOnPage()
        openMenu()
        click(UiTags.MENU_SETTINGS)
        awaitNode(UiTags.SETTINGS)

        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.SETTINGS)
        awaitNode(UiTags.MENU)
        waitUntil("Settings is focused in the menu") { focusedTag(UiTags.MENU_SETTINGS) }

        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.MENU)
        assertFalse(nodeExists(UiTags.SETTINGS))
    }

    // 4
    @Test
    fun zoomFromMenuAppliesToPageSurvivesNextPageAndResets() {
        launchOnPage()
        loadFixture("zoom-a")
        openMenu()

        click(UiTags.MENU_ZOOM_IN)
        waitUntil("zoom 110 saved") { settings().zoomPercent == 110 }
        waitUntil("zoom 1.1 on page A") { zoomOfPage() == "\"1.1\"" }
        assertEquals(110, settings().zoomPercent)

        loadFixture("zoom-b")
        waitUntil("zoom 1.1 on page B") { zoomOfPage() == "\"1.1\"" }

        click(UiTags.MENU_ZOOM_VALUE)
        waitUntil("zoom back to 1") { zoomOfPage() == "\"1\"" }
        assertEquals(100, settings().zoomPercent)
    }

    private fun zoomOfPage() = evalJs("getComputedStyle(document.documentElement).zoom")

    // 5
    @Test
    fun desktopSiteTogglesUserAgent() {
        launchOnPage()
        val webView = awaitWebView()
        val defaultUa = WebSettings.getDefaultUserAgent(targetContext)
        assertFalse(defaultUa.contains("X11; Linux x86_64"))

        openMenu()
        click(UiTags.MENU_DESKTOP)
        waitUntil("desktop mode saved") { settings().desktopMode }
        waitUntil("desktop UA applied") { uaOf(webView).contains("X11; Linux x86_64") }
        assertFalse(uaOf(webView).contains("Android"))
        loadFixture("ua")
        waitUntil("page sees desktop UA") { evalJs("navigator.userAgent")?.contains("X11; Linux x86_64") == true }

        click(UiTags.MENU_DESKTOP)
        waitUntil("default UA back") { uaOf(webView) == defaultUa }
    }

    private fun uaOf(webView: android.webkit.WebView): String {
        var ua = ""
        onMain { ua = webView.settings.userAgentString }
        return ua
    }

    // 6
    @Test
    fun dpadModeMovesTheHighlightInsteadOfSendingKeysAndOffStopsIt() {
        val siteId = launchOnSite()
        fun siteMode() = runBlocking { sitesRepository.site(siteId)?.navigationMode }
        openMenu()
        click(UiTags.MENU_SWITCH_MODE)
        waitUntil("D-pad mode saved for the site") { siteMode() == "DPad" }
        // Switching closes the menu by itself.
        waitUntil("menu closed") { !nodeExists(UiTags.MENU) }
        loadFixture("spatial-grid")
        val webView = awaitWebView()
        waitUntil("WebView focused again") { var f = false; onMain { f = webView.hasFocus() }; f }

        // The first arrow press highlights the item nearest the top-left; the page never sees the key.
        pressRemote(KeyEvent.KEYCODE_DPAD_DOWN)
        waitUntil("a grid button is highlighted") { activeId() == "b1" }
        assertEquals("[]", evalJs("JSON.stringify(window.__keys)")?.trim('"'))

        openMenu()
        click(UiTags.MENU_SWITCH_MODE)
        waitUntil("pointer mode saved for the site") { siteMode() == "Pointer" }
        waitUntil("menu closed") { !nodeExists(UiTags.MENU) }
        waitUntil("WebView focused again") { var f = false; onMain { f = webView.hasFocus() }; f }
        val before = activeId()

        pressRemote(KeyEvent.KEYCODE_DPAD_DOWN)
        // The page is asked after the key was dispatched; give input a moment to travel first.
        awaitMainLooper(300)
        assertEquals(before, activeId())
    }

    // 7
    @Test
    fun settingsRemovesAllowedDomainAfterConfirm() {
        runBlocking { repository.addAllowedDomain("example.org") }
        launchOnPage()
        openMenu()
        click(UiTags.MENU_SETTINGS)
        awaitNode(UiTags.SETTINGS)

        click(UiTags.settingsDomain("example.org"))
        awaitNode(UiTags.SETTINGS_REMOVE)
        click(UiTags.SETTINGS_REMOVE)

        awaitNode(UiTags.SETTINGS_NO_SITES)
        assertTrue(runBlocking { repository.allowedDomains.first() }.isEmpty())
    }

    // 8
    @Test
    fun settingsSurviveRelaunch() {
        val siteId = launchOnSite()
        openMenu()
        click(UiTags.MENU_DESKTOP)
        click(UiTags.MENU_SWITCH_MODE)
        waitUntil("both saved") {
            settings().desktopMode && runBlocking { sitesRepository.site(siteId)?.navigationMode } == "DPad"
        }

        relaunch()
        openSiteFromHome(siteId)
        openMenu()
        compose.onNodeWithTag(UiTags.MENU_DESKTOP).assertIsOn()
        // The site remembers D-pad, so the row offers the way back.
        compose.onNodeWithTag(UiTags.MENU_SWITCH_MODE).assertTextContains(
            InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.menu_switch_to_pointer),
            substring = true,
        )
    }
}
