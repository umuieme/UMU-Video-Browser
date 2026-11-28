package com.umuieme.videowebbrowser

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.umuieme.videowebbrowser.ui.UiTags
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.browser.spatial.SpatialSnapshot
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.input.Direction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Milestone 9 flows: the highlight ring, OK taps, hold OK, per-site mode, popups and scrolling. */
class SpatialNavigationTest : BrowserTestHarness() {

    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val up = KeyEvent.KEYCODE_DPAD_UP
    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    private fun launchDPad(fixture: String): Long {
        val id = launchOnSite(navigationMode = NavigationMode.DPad)
        loadFixture(fixture)
        val webView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }
        return id
    }

    private fun awaitWebViewFocus() {
        val webView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }
    }

    private fun js(script: String) = evalJs(script)?.trim('"')

    private fun pressAndExpect(code: Int, id: String) {
        pressRemote(code)
        waitUntil("highlight is on $id (was ${activeId()})") { activeId() == id }
    }

    private fun siteMode(siteId: Long) = runBlocking { sitesRepository.site(siteId)?.navigationMode }

    // 1
    @Test
    fun firstPressShowsTheRingThenArrowsMove() {
        launchDPad("spatial-grid")
        pressAndExpect(down, "b1")
        assertEquals("true", js("!!document.querySelector('[data-vwb-ring]')"))
        assertEquals("0", js("window.__clicks.length"))
        pressAndExpect(right, "b2")
        pressAndExpect(down, "b5")
        pressAndExpect(left, "b4")
        pressAndExpect(up, "b1")
    }

    // 2
    @Test
    fun detectionFindsClickableItemsOnly() {
        launchDPad("spatial-grid")
        val json = evalJs(PageScripts(targetContext.assets).spatialQuery(Direction.Down))
        val snapshot = SpatialSnapshot.parse(json)
        assertNotNull(snapshot)
        assertEquals(11, snapshot!!.candidates.size)
    }

    // 3
    @Test
    fun okIsATrustedTap() {
        launchDPad("spatial-grid")
        pressAndExpect(down, "b1")
        pressAndExpect(down, "b4")
        pressAndExpect(right, "b5")
        pressRemote(ok)
        waitUntil("b5 was tapped") { js("JSON.stringify(window.__clicks)")?.contains("b5") == true }
        assertEquals("[{\\\"id\\\":\\\"b5\\\",\\\"trusted\\\":true}]", js("JSON.stringify(window.__clicks)"))
    }

    // 4
    @Test
    fun holdOkSwitchesToThePointer() {
        val siteId = launchDPad("spatial-grid")
        pressAndExpect(down, "b1")
        holdRemote(ok) { siteMode(siteId) == "Pointer" }
        waitUntil("ring is gone") { js("!document.querySelector('[data-vwb-ring]')") == "true" }
        assertEquals("0", js("window.__clicks.length"))
        val before = activeId()
        pressRemote(down)
        awaitMainLooper(300)
        assertEquals(before, activeId())
    }

    // 5
    @Test
    fun modeIsRememberedPerSite() {
        val (a, b) = launchHome(SeedSite("A", "about:blank"), SeedSite("B", "about:blank#b"))
        openSiteFromHome(a)
        openMenu()
        compose.onNodeWithTag(UiTags.MENU_SWITCH_MODE).performSemanticsAction(SemanticsActions.OnClick)
        waitUntil("A's row says DPad") { siteMode(a) == "DPad" }
        // Switching closes the menu by itself; open it again for Home.
        waitUntil("menu closed") { !nodeExists(UiTags.MENU) }
        openMenu()
        assertNull(siteMode(b))
        assertEquals(NavigationMode.Pointer, runBlocking { repository.browserSettings.first() }.defaultNavigationMode)

        // Back to Home through the menu, then open B (never switched): the pointer, so the arrows don't highlight.
        compose.onNodeWithTag(UiTags.MENU_HOME).performSemanticsAction(SemanticsActions.OnClick)
        awaitNode(UiTags.HOME)
        waitUntil("tile A is focused") { isFocused(UiTags.homeTile(a)) }
        pressRemote(right)
        openSiteFromHome(b)
        loadFixture("spatial-grid")
        awaitWebViewFocus()
        pressRemote(down)
        awaitMainLooper(400)
        assertEquals("", activeId())

        // A: D-pad.
        openMenu()
        compose.onNodeWithTag(UiTags.MENU_HOME).performSemanticsAction(SemanticsActions.OnClick)
        awaitNode(UiTags.HOME)
        waitUntil("tile B is focused") { isFocused(UiTags.homeTile(b)) }
        pressRemote(left)
        openSiteFromHome(a)
        loadFixture("spatial-grid")
        awaitWebViewFocus()
        pressAndExpect(down, "b1")
    }

    // 6
    @Test
    fun sitesWithoutAModeFollowTheGlobalDefault() {
        runBlocking { repository.setDefaultNavigationMode(NavigationMode.DPad) }
        val id = launchOnSite()
        assertNull(siteMode(id))
        loadFixture("spatial-grid")
        awaitWebViewFocus()
        pressAndExpect(down, "b1")
        assertNull("following the default must not write a row", siteMode(id))
    }

    // 7
    @Test
    fun theRingStaysInsideAnOpenPopup() {
        launchDPad("spatial-modal")
        pressAndExpect(down, "m1")
        repeat(3) {
            for (code in listOf(right, down, left, up)) {
                pressRemote(code)
                awaitMainLooper(250)
                assertTrue(activeId() in setOf("m1", "m2"))
            }
        }
        assertEquals("true", js("!!document.querySelector('[data-vwb-ring]').closest('dialog')"))
    }

    // 8
    @Test
    fun scrollsWhenThereIsNoItemInThatDirection() {
        launchDPad("spatial-scroll")
        pressAndExpect(down, "t1")
        pressRemote(down)
        waitUntil("page scrolled") { (js("Math.round(window.scrollY)")?.toIntOrNull() ?: 0) > 0 }
        assertEquals("t1", activeId())
        var presses = 0
        while (activeId() != "t2" && presses++ < 15) {
            pressRemote(down)
            awaitMainLooper(500)
        }
        assertEquals("t2", activeId())
    }

    // 9
    @Test
    fun keysNoLongerReachThePage() {
        launchDPad("spatial-grid")
        pressAndExpect(down, "b1")
        pressRemote(right)
        pressRemote(down)
        awaitMainLooper(300)
        assertEquals("[]", js("JSON.stringify(window.__keys)"))
    }

    // 10
    @Test
    fun findsItemsOnAPageWithThousandsOfElementsAboveThem() {
        launchDPad("spatial-long")
        waitUntil("scrolled to the bottom") { (js("Math.round(window.scrollY)")?.toIntOrNull() ?: 0) > 0 }
        pressAndExpect(down, "far")
    }
}
