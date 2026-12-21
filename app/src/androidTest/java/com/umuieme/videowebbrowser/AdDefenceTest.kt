package com.umuieme.videowebbrowser

import android.view.KeyEvent
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertTextContains
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.ui.UiTags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Ad defence: silent blocks for listed ad domains, pop-ups that never ask or replace the page,
 * the parked pop-up window, iframes that can't be sent to an ad, and the click shield. Runs in
 * D-pad mode, so OK is a real native tap (a gesture and a hit-test result). Fixtures only; the
 * `ads.test` domain is the test ad list.
 */
class AdDefenceTest : BrowserTestHarness() {

    private fun launch(fixture: String, vararg adDomains: String = arrayOf("ads.test")) {
        launchOnSite(navigationMode = NavigationMode.DPad)
        useTestAdList(*adDomains)
        loadFixture(fixture)
        val webView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }
    }

    /** Moves the highlight down the page to [id] and presses OK on it. */
    private fun okOn(id: String) {
        var steps = 0
        while (activeId() != id) {
            check(steps++ < 8) { "Never reached #$id (on ${activeId()})" }
            pressRemote(KeyEvent.KEYCODE_DPAD_DOWN)
            awaitMainLooper(250)
        }
        pressRemote(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun title() = evalJs("document.title")?.trim('"')

    // 1
    @Test
    fun adNavigationIsBlockedWithoutAsking() {
        launch("ad-nav")
        okOn("adNav")
        awaitMainLooper(1_000)
        assertFalse(nodeExists(UiTags.LEAVE_SITE_DIALOG))
        assertFalse(nodeExists(UiTags.POLICY_HINT))
        assertEquals("ad-nav", title())
    }

    // 1b: a link the user pressed OK on, to a listed host (a false positive of the list): no
    // question, but the hint says why nothing happened.
    @Test
    fun clickedLinkToAnAdHostShowsTheHint() {
        launch("ad-nav")
        okOn("adLink")
        awaitNode(UiTags.POLICY_HINT)
        compose.onNodeWithTag(UiTags.POLICY_HINT).assertTextContains("ads.test", substring = true)
        assertFalse(nodeExists(UiTags.LEAVE_SITE_DIALOG))
        assertEquals("ad-nav", title())
    }

    // 2
    @Test
    fun crossSiteLinkStillAsks() {
        launch("ad-nav")
        okOn("otherLink")
        awaitNode(UiTags.LEAVE_SITE_DIALOG)
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.LEAVE_SITE_DIALOG)
        assertEquals("ad-nav", title())
    }

    // 3
    @Test
    fun crossSiteTargetBlankIsBlockedWithHint() {
        launch("ad-popup")
        okOn("blankLink")
        awaitNode(UiTags.POLICY_HINT)
        compose.onNodeWithTag(UiTags.POLICY_HINT).assertTextContains("other.test", substring = true)
        assertFalse(nodeExists(UiTags.LEAVE_SITE_DIALOG))
    }

    // 4
    @Test
    fun scriptPopupIsBlockedWithHint() {
        launch("ad-popup")
        okOn("openBtn")
        awaitNode(UiTags.POLICY_HINT)
        compose.onNodeWithTag(UiTags.POLICY_HINT).assertTextContains("popup.test", substring = true)
        assertFalse(nodeExists(UiTags.LEAVE_SITE_DIALOG))
    }

    // 5
    @Test
    fun adTargetBlankIsSilent() {
        launch("ad-popup")
        okOn("adBlank")
        awaitMainLooper(1_000)
        assertFalse(nodeExists(UiTags.LEAVE_SITE_DIALOG))
        assertFalse(nodeExists(UiTags.POLICY_HINT))
    }

    // 6
    @Test
    fun swallowedPopupStaysOpen() {
        launch("ad-popup")
        okOn("keepBtn")
        waitUntil("the pop-up still looks open (title is ${title()})") { title() == "closed:false" }
    }

    // 7
    @Test
    fun iframeOfAListedHostGetsAnEmptyDocument() {
        // The iframe's host is on the test ad list, so the request filter answers with an empty
        // document that keeps the iframe's URL (fixture.test). The parent can read it because the
        // parent fixture is served from that same origin. Without blocking, the host (which never
        // resolves) would give an error page the parent can't read. WebView doesn't report iframe
        // navigations to shouldOverrideUrlLoading, so the filter is what protects iframes.
        launch("ad-iframe-listed", "fixture.test")
        waitUntil("the iframe got the filter's empty document") {
            evalJs("document.getElementById('player').contentDocument !== null") == "true"
        }
        assertEquals("\"\"", evalJs("document.getElementById('player').contentDocument.body.innerText"))
    }

    // 8
    @Test
    fun clickShieldHidesInvisibleCatchersOnly() {
        launch("click-shield")
        waitUntil("both catchers are shielded") { shielded("catcher") && shielded("lateCatcher") }
        assertEquals("\"none\"", evalJs("getComputedStyle(document.getElementById('catcher')).pointerEvents"))
        assertEquals("\"none\"", evalJs("getComputedStyle(document.getElementById('lateCatcher')).pointerEvents"))
        assertFalse(shielded("banner"))
        assertEquals("false", evalJs("document.querySelector('.controls').hasAttribute('data-vwb-shielded')"))
        assertEquals("false", evalJs("document.getElementById('video').hasAttribute('data-vwb-shielded')"))
        assertEquals("\"auto\"", evalJs("getComputedStyle(document.getElementById('banner')).pointerEvents"))
    }

    // 8b
    @Test
    fun clickShieldReleasesAnIframeThatFadesIn() {
        launch("click-shield-fade")
        waitUntil("the transparent iframe is click-through") { shielded("fader") }
        evalJs("fade()")
        waitUntil("the iframe is released once visible") { !shielded("fader") }
        assertEquals("\"auto\"", evalJs("getComputedStyle(document.getElementById('fader')).pointerEvents"))
        assertEquals("\"block\"", evalJs("getComputedStyle(document.getElementById('fader')).display"))
    }

    // 8c
    @Test
    fun aLateFadingIframeIsReleasedAfterAnotherIframeUsedUpItsWindow() {
        launch("click-shield-late-frame")
        waitUntil("the first iframe is click-through") { shielded("stuck") }
        awaitMainLooper(5_000) // Longer than the page's shortened release window (4 s).
        evalJs("insertLate()")
        waitUntil("the late iframe is shielded") { shielded("late") }
        evalJs("fadeLate()")
        waitUntil("the late iframe is released once visible") { !shielded("late") }
        assertEquals("\"auto\"", evalJs("getComputedStyle(document.getElementById('late')).pointerEvents"))
        // The permanently transparent one is still click-through after its window ended.
        assertEquals(true, shielded("stuck"))
    }

    // 8d
    @Test
    fun anIframeThatFadesInAfterItsWindowIsStillReleased() {
        launch("click-shield-late-frame")
        waitUntil("the iframe is click-through") { shielded("stuck") }
        awaitMainLooper(5_000) // Longer than the page's shortened release window (4 s).
        assertEquals(true, shielded("stuck"))
        evalJs("fadeStuck()")
        waitUntil("the iframe is released once visible, after its window") { !shielded("stuck") }
        assertEquals("\"auto\"", evalJs("getComputedStyle(document.getElementById('stuck')).pointerEvents"))
    }

    // 9
    @Test
    fun clickShieldOffWhenAdsAllowed() {
        runBlocking { repository.setAdBlocking(false) }
        launch("click-shield")
        awaitMainLooper(1_000)
        assertFalse(shielded("catcher"))
    }

    private fun shielded(id: String) =
        evalJs("document.getElementById('$id').hasAttribute('data-vwb-shielded')") == "true"
}
