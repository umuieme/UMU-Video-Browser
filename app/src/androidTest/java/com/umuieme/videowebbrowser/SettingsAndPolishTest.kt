package com.umuieme.videowebbrowser

import android.view.KeyEvent
import android.webkit.CookieManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.umuieme.videowebbrowser.browser.WebDarkening
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import com.umuieme.videowebbrowser.ui.pointer.PointerReading
import com.umuieme.videowebbrowser.ui.pointer.PointerReadingKey
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Milestone 11 flows: the new Settings rows (theme, default mode, search engine, ad blocking,
 * force dark, clear data, run setup again) and the fixes from earlier reviews (double OK, double
 * Save, `<body onclick>`, non-modal dialogs, the pointer after hold OK). Plan cases 1 to 15.
 *
 * Only local fixtures and `.test` hosts. Settings rows below the fold are reached with
 * [scrollSettingsTo] because a LazyColumn doesn't compose rows that are off screen.
 */
class SettingsAndPolishTest : BrowserTestHarness() {

    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val up = KeyEvent.KEYCODE_DPAD_UP
    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    // ---- Helpers -----------------------------------------------------------------------------

    // The OnClick semantics action, not a touch: touch would put the window in touch mode.
    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** Runs the OnClick action of [tag] twice in one main-thread block: a double press nothing can slip between. */
    private fun doubleClick(tag: String) {
        val action = compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        onMain {
            action()
            action()
        }
    }

    private fun nodeText(tag: String): String =
        runCatching {
            compose.onNodeWithTag(tag).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.Text)
                ?.joinToString { it.text }
                .orEmpty()
        }.getOrDefault("")

    private fun sitesInDb(): List<Site> = runBlocking { sitesRepository.sites.first() }

    private fun siteMode(siteId: Long) = runBlocking { sitesRepository.site(siteId)?.navigationMode }

    private fun awaitHome() = awaitNode(UiTags.HOME)

    private fun awaitStep(position: Int) =
        waitUntil("onboarding shows step $position (was '${nodeText(UiTags.ONBOARDING_STEP)}')") {
            nodeText(UiTags.ONBOARDING_STEP).contains("Step $position of 3")
        }

    private fun js(script: String) = evalJs(script)?.trim('"')

    private fun pressAndExpect(code: Int, id: String) {
        pressRemote(code)
        waitUntil("highlight is on $id (was ${activeId()})") { activeId() == id }
    }

    private fun awaitWebViewFocus() {
        val webView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }
    }

    private fun isDestroyed() = scenario?.state == Lifecycle.State.DESTROYED

    /** Home -> Settings through the header button. */
    private fun openSettingsFromHome() {
        awaitNode(UiTags.HOME_SETTINGS)
        click(UiTags.HOME_SETTINGS)
        awaitNode(UiTags.SETTINGS)
        awaitNode(UiTags.SETTINGS_THEME)
    }

    /** Page -> hold Back -> menu -> Settings. */
    private fun openSettingsOverPage() {
        openMenu()
        click(UiTags.MENU_SETTINGS)
        awaitNode(UiTags.SETTINGS)
        awaitNode(UiTags.SETTINGS_THEME)
    }

    /** Opens the choice row [rowTag], picks [optionTag] and waits for the options to close. */
    private fun choose(rowTag: String, optionTag: String) {
        click(rowTag)
        awaitNode(optionTag)
        click(optionTag)
        awaitNodeGone(optionTag)
    }

    private fun cookieOnMain(url: String): String? {
        var cookie: String? = null
        onMain { cookie = CookieManager.getInstance().getCookie(url) }
        return cookie
    }

    /** Scrolls to the clear row, answers its question with Clear and waits for "Cleared". */
    private fun clearAndConfirm(rowTag: String) {
        scrollSettingsTo(rowTag)
        click(rowTag)
        awaitNode(UiTags.SETTINGS_CLEAR_CONFIRM)
        click(UiTags.SETTINGS_CLEAR_CONFIRM)
        awaitNode(rowTag)
        waitUntil("row $rowTag says Cleared (was '${nodeText(rowTag)}')") { nodeText(rowTag).contains("Cleared") }
    }

    private fun pointerReading(): PointerReading? =
        runCatching {
            compose.onNodeWithTag(UiTags.POINTER).fetchSemanticsNode().config.getOrNull(PointerReadingKey)
        }.getOrNull()

    private fun launchDPad(fixture: String): Long {
        val id = launchOnSite(navigationMode = NavigationMode.DPad)
        loadFixture(fixture)
        awaitWebViewFocus()
        return id
    }

    // ---- 1: layout and first focus -----------------------------------------------------------

    @Test
    fun settingsOpensOnThemeAndTheLowerRowsAreReachable() {
        launchHome(SeedSite("Site", "about:blank"))
        openSettingsFromHome()
        waitUntil("Theme is focused") { isFocused(UiTags.SETTINGS_THEME) }

        scrollSettingsTo(UiTags.SETTINGS_CLEAR_CACHE)
        assertTrue(nodeExists(UiTags.SETTINGS_CLEAR_CACHE))
        scrollSettingsTo(UiTags.SETTINGS_REPLAY_ONBOARDING)
        assertTrue(nodeExists(UiTags.SETTINGS_REPLAY_ONBOARDING))
    }

    // ---- 2: theme ----------------------------------------------------------------------------

    @Test
    fun themeRowSavesTheChoiceAndBackCancels() {
        launchHome(SeedSite("Site", "about:blank"))
        openSettingsFromHome()

        choose(UiTags.SETTINGS_THEME, UiTags.settingsTheme(ThemeMode.Light))
        waitUntil("Light saved") { runBlocking { repository.themeMode.first() } == ThemeMode.Light }
        waitUntil("Theme row has focus again") { isFocused(UiTags.SETTINGS_THEME) }

        // Back while expanded closes the options and changes nothing (and stays in Settings).
        click(UiTags.SETTINGS_THEME)
        awaitNode(UiTags.settingsTheme(ThemeMode.Dark))
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.settingsTheme(ThemeMode.Dark))
        assertEquals(ThemeMode.Light, runBlocking { repository.themeMode.first() })
        assertTrue(nodeExists(UiTags.SETTINGS))
        waitUntil("Theme row has focus after Back") { isFocused(UiTags.SETTINGS_THEME) }
    }

    // ---- 3: default navigation mode ----------------------------------------------------------

    @Test
    fun defaultNavigationModeAppliesOnlyToSitesWithoutTheirOwn() {
        val (a, b) = launchHome(
            SeedSite("A", "about:blank", navigationMode = NavigationMode.Pointer),
            SeedSite("B", "about:blank#b"),
        )
        awaitNode(UiTags.homeTile(a))
        openSettingsFromHome()
        choose(UiTags.SETTINGS_DEFAULT_MODE, UiTags.settingsMode(NavigationMode.DPad))
        waitUntil("default saved") { settings().defaultNavigationMode == NavigationMode.DPad }
        assertEquals("Pointer", siteMode(a))
        assertNull(siteMode(b))
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.SETTINGS)
        awaitHome()

        // B has no choice of its own: the default (D-pad) applies.
        waitUntil("a tile is focused") { isFocused(UiTags.homeTile(a)) || isFocused(UiTags.homeTile(b)) }
        if (isFocused(UiTags.homeTile(a))) pressRemote(right)
        openSiteFromHome(b)
        loadFixture("spatial-grid")
        awaitWebViewFocus()
        pressAndExpect(down, "b1")

        // A keeps the pointer: the arrow doesn't highlight anything.
        openMenu()
        click(UiTags.MENU_HOME)
        awaitHome()
        waitUntil("tile B is focused") { isFocused(UiTags.homeTile(b)) }
        pressRemote(left)
        openSiteFromHome(a)
        loadFixture("spatial-grid")
        awaitWebViewFocus()
        pressRemote(down)
        awaitMainLooper(400)
        assertEquals("", activeId())
    }

    // ---- 4: search engine --------------------------------------------------------------------

    @Test
    fun searchEngineRowSavesAndTheAddressBarNamesIt() {
        launchHome(SeedSite("Site", "about:blank"))
        openSettingsFromHome()
        choose(UiTags.SETTINGS_SEARCH_ENGINE, UiTags.settingsEngine(SearchEngine.Bing))
        waitUntil("Bing saved") { settings().searchEngine == SearchEngine.Bing }
        choose(UiTags.SETTINGS_SEARCH_ENGINE, UiTags.settingsEngine(SearchEngine.DuckDuckGo))
        waitUntil("DuckDuckGo saved") { settings().searchEngine == SearchEngine.DuckDuckGo }

        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.SETTINGS)
        awaitHome()
        click(UiTags.HOME_ADDRESS_BAR)
        awaitNode(UiTags.ADDRESS_FIELD)
        // Typed, never submitted: a search would load the real search engine.
        compose.onNodeWithTag(UiTags.ADDRESS_FIELD).performTextReplacement("cats")
        compose.waitForIdle()
        waitUntil("action row names DuckDuckGo (was '${nodeText(UiTags.ADDRESS_ACTION)}')") {
            nodeText(UiTags.ADDRESS_ACTION).contains("Search DuckDuckGo for “cats”")
        }
    }

    // ---- 5: ad blocking ----------------------------------------------------------------------

    @Test
    fun blockAdsToggleSavesBothWays() {
        launchHome(SeedSite("Site", "about:blank"))
        openSettingsFromHome()
        scrollSettingsTo(UiTags.SETTINGS_AD_BLOCKING)
        compose.onNodeWithTag(UiTags.SETTINGS_AD_BLOCKING).assertIsOn()

        click(UiTags.SETTINGS_AD_BLOCKING)
        waitUntil("ad blocking off saved") { !settings().adBlocking }
        compose.onNodeWithTag(UiTags.SETTINGS_AD_BLOCKING).assertIsOff()

        click(UiTags.SETTINGS_AD_BLOCKING)
        waitUntil("ad blocking on saved") { settings().adBlocking }
        compose.onNodeWithTag(UiTags.SETTINGS_AD_BLOCKING).assertIsOn()
    }

    // ---- 6: force dark -----------------------------------------------------------------------

    @Test
    fun forceDarkAppliesLiveWithAReloadOrTheRowIsDisabled() {
        launchOnSite()
        if (!WebDarkening.isSupported()) {
            // An old WebView: the row is shown but can't be switched.
            openSettingsOverPage()
            compose.onNodeWithTag(UiTags.SETTINGS_FORCE_DARK).assertIsNotEnabled()
            assertFalse(settings().forceDark)
            return
        }
        loadFixture("color-scheme")
        val webView = awaitWebView()
        // The app theme is marked dark, so pages are told dark is preferred.
        assertEquals("true", js("window.__dark"))
        assertFalse(darkeningAllowed(webView))

        evalJs("window.__marker = 2")
        assertEquals("2", js("window.__marker"))
        openSettingsOverPage()
        click(UiTags.SETTINGS_FORCE_DARK)
        waitUntil("force dark saved") { settings().forceDark }
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.SETTINGS)
        awaitNode(UiTags.MENU)
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.MENU)

        // Reloaded = the document was replaced, so the marker set to 2 is gone. It is usually back
        // to 1; WebView can restore a loadDataWithBaseURL entry as an empty page under load
        // (marker null), which is just as much a reload for this check.
        waitUntil("the page was reloaded (marker still ${evalJs("window.__marker")})") {
            evalJs("window.__marker")?.let { it != "2" } == true
        }
        waitUntil("darkening allowed on the WebView") { darkeningAllowed(awaitWebView()) }
    }

    private fun darkeningAllowed(webView: android.webkit.WebView): Boolean {
        check(WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING))
        var allowed = false
        onMain { allowed = WebSettingsCompat.isAlgorithmicDarkeningAllowed(webView.settings) }
        return allowed
    }

    // ---- 7 to 9: clearing data ---------------------------------------------------------------

    @Test
    fun clearHistoryKeepsOnKeepAndEmptiesOnlyHistoryOnClear() {
        launchHome(SeedSite("Site", "about:blank"))
        seedHistory("https://fixture.test/one", "One", visitedAt = 1_000)
        seedHistory("https://fixture.test/two", "Two", visitedAt = 2_000)
        seedBookmark("https://fixture.test/bm", "Bookmark")
        openSettingsFromHome()

        scrollSettingsTo(UiTags.SETTINGS_CLEAR_HISTORY)
        click(UiTags.SETTINGS_CLEAR_HISTORY)
        awaitNode(UiTags.SETTINGS_CLEAR_KEEP)
        waitUntil("Keep is focused first") { isFocused(UiTags.SETTINGS_CLEAR_KEEP) }
        click(UiTags.SETTINGS_CLEAR_KEEP)
        awaitNodeGone(UiTags.SETTINGS_CLEAR_KEEP)
        waitUntil("the row has focus again") { isFocused(UiTags.SETTINGS_CLEAR_HISTORY) }
        assertEquals(2, runBlocking { historyRepository.latest(100) }.size)
        assertFalse(nodeText(UiTags.SETTINGS_CLEAR_HISTORY).contains("Cleared"))

        clearAndConfirm(UiTags.SETTINGS_CLEAR_HISTORY)
        waitUntil("history empty") { runBlocking { historyRepository.latest(100) }.isEmpty() }
        assertEquals(1, runBlocking { bookmarksRepository.latest(100) }.size)
        assertEquals(1, sitesInDb().size)
    }

    @Test
    fun clearCookiesRemovesThemAndKeepsSitesAndSettings() {
        launchHome(SeedSite("Site", "about:blank"))
        onMain {
            CookieManager.getInstance().setCookie("https://fixture.test", "vwb=1")
            CookieManager.getInstance().flush()
        }
        assertNotNull("the cookie was set", cookieOnMain("https://fixture.test"))
        runBlocking { repository.setAdBlocking(false) }
        openSettingsFromHome()

        clearAndConfirm(UiTags.SETTINGS_CLEAR_COOKIES)

        waitUntil("the cookie is gone") { cookieOnMain("https://fixture.test") == null }
        assertEquals(1, sitesInDb().size)
        assertFalse(settings().adBlocking)
    }

    @Test
    fun clearCacheFromHomeWorksWithoutAWebView() {
        launchHome(SeedSite("Site", "about:blank"))
        openSettingsFromHome()
        assertNull(findWebView())

        clearAndConfirm(UiTags.SETTINGS_CLEAR_CACHE)

        assertTrue(nodeExists(UiTags.SETTINGS))
        assertFalse(isDestroyed())
    }

    @Test
    fun clearCacheOverAPageWorks() {
        launchOnSite()
        openSettingsOverPage()

        clearAndConfirm(UiTags.SETTINGS_CLEAR_CACHE)

        assertTrue(nodeExists(UiTags.SETTINGS))
        assertNotNull(findWebView())
        assertFalse(isDestroyed())
    }

    // ---- 10: run setup again -----------------------------------------------------------------

    @Test
    fun runSetupAgainKeepsHomeUnderneathAndStep3IsOptional() {
        runBlocking { repository.setDefaultNavigationMode(NavigationMode.DPad) }
        val (siteId) = launchHome(SeedSite("Site", "about:blank"))
        awaitHome()

        // Round 1: step 1 shows the saved mode; Back returns Home and the app keeps running.
        openSettingsFromHome()
        scrollSettingsTo(UiTags.SETTINGS_REPLAY_ONBOARDING)
        click(UiTags.SETTINGS_REPLAY_ONBOARDING)
        awaitNode(UiTags.ONBOARDING)
        awaitStep(1)
        waitUntil("the saved mode (D-pad) is focused") { isFocused(UiTags.ONBOARDING_DPAD) }
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.ONBOARDING)
        awaitHome()
        assertFalse(isDestroyed())

        // Round 2: steps 1 and 2, then Done on step 3 goes Home with the sites unchanged.
        openSettingsFromHome()
        scrollSettingsTo(UiTags.SETTINGS_REPLAY_ONBOARDING)
        click(UiTags.SETTINGS_REPLAY_ONBOARDING)
        awaitStep(1)
        awaitNode(UiTags.ONBOARDING_POINTER)
        click(UiTags.ONBOARDING_POINTER)
        awaitStep(2)
        awaitNode(UiTags.ONBOARDING_CONTINUE)
        click(UiTags.ONBOARDING_CONTINUE)
        awaitStep(3)
        awaitNode(UiTags.ONBOARDING_DONE)
        click(UiTags.ONBOARDING_DONE)
        awaitNodeGone(UiTags.ONBOARDING)
        awaitHome()
        assertEquals(listOf(siteId), sitesInDb().map { it.id })
        assertTrue(runBlocking { repository.onboardingDone.first() })
        assertEquals(NavigationMode.Pointer, settings().defaultNavigationMode)

        // Round 3: Open with a new address adds the site and opens it.
        openSettingsFromHome()
        scrollSettingsTo(UiTags.SETTINGS_REPLAY_ONBOARDING)
        click(UiTags.SETTINGS_REPLAY_ONBOARDING)
        awaitStep(1)
        awaitNode(UiTags.ONBOARDING_POINTER)
        click(UiTags.ONBOARDING_POINTER)
        awaitStep(2)
        awaitNode(UiTags.ONBOARDING_CONTINUE)
        click(UiTags.ONBOARDING_CONTINUE)
        awaitStep(3)
        awaitNode(UiTags.ONBOARDING_URL)
        compose.onNodeWithTag(UiTags.ONBOARDING_URL).performTextReplacement("fixture.test/new")
        compose.waitForIdle()
        click(UiTags.ONBOARDING_OPEN)

        awaitWebView()
        waitUntil("two sites") { sitesInDb().size == 2 }
        val added = sitesInDb().last()
        assertEquals("https://fixture.test/new", added.url)
        waitUntil("the Browser route is on the new site (stack ${backStack()})") {
            (backStack().lastOrNull() as? AppRoute.Browser)?.siteId == added.id
        }
        assertEquals(AppRoute.Home, backStack().first())
    }

    // ---- 11 and 12: spatial navigation fixes -------------------------------------------------

    @Test
    fun bodyWithAClickHandlerIsNeverTheFirstStop() {
        launchDPad("spatial-body-onclick")
        pressAndExpect(down, "b1")
        assertEquals("0", js("window.__clicks.length"))
        // Moving on works as usual, and still nothing clicked the body.
        pressAndExpect(down, "b2")
        assertEquals("0", js("window.__clicks.length"))
    }

    @Test
    fun aSmallNonModalDialogDoesNotTrapTheRing() {
        launchDPad("spatial-nonmodal")
        pressAndExpect(down, "p1")
        pressAndExpect(right, "p2")
        pressAndExpect(down, "p4")
        // Into the chat widget ...
        pressAndExpect(down, "c1")
        // ... and out of it again.
        pressRemote(up)
        waitUntil("the ring left the chat (on ${activeId()})") { activeId()?.startsWith("p") == true }
    }

    // ---- 13: pointer after hold OK -----------------------------------------------------------

    @Test
    fun pointerAppearsAtTheHighlightedItemAfterHoldOk() {
        val siteId = launchDPad("spatial-grid")
        pressAndExpect(down, "b1")
        pressAndExpect(down, "b4")
        pressAndExpect(right, "b5")
        val script = "var r=document.getElementById('b5').getBoundingClientRect();(r.left+r.width/2)+','+(r.top+r.height/2)"
        val (cx, cy) = js(script)!!.split(',').map { it.toFloat() }
        val tolerance = 8f
        fun near(r: PointerReading) = abs(r.xDp - cx) <= tolerance && abs(r.yDp - cy) <= tolerance

        // A visible pointer anywhere but on the item is the old jump from its previous spot.
        var wrongSpot: PointerReading? = null
        holdRemote(ok) {
            pointerReading()?.takeIf { it.visible && !near(it) }?.let { wrongSpot = it }
            siteMode(siteId) == "Pointer"
        }
        assertNull("the pointer was shown away from the item: $wrongSpot (item at $cx,$cy)", wrongSpot)

        waitUntil("the pointer is visible at b5's centre (now ${pointerReading()}, item at $cx,$cy)") {
            pointerReading()?.let { it.visible && near(it) } == true
        }
        assertEquals("0", js("window.__clicks.length"))
    }

    // ---- 14 and 15: double OK and double Save ------------------------------------------------

    @Test
    fun doubleOkOnATileAndOnAddOpensOnlyOnce() {
        val (id) = launchHome(SeedSite("Site", "about:blank"))
        awaitNode(UiTags.homeTile(id))
        waitUntil("the tile is focused") { isFocused(UiTags.homeTile(id)) }
        pressRemote(ok)
        pressRemote(ok)
        awaitWebView()
        waitUntil("the Browser route is on top") { backStack().lastOrNull() is AppRoute.Browser }
        awaitMainLooper(600)
        assertEquals(2, backStack().size)
        assertFalse(isDestroyed())

        // about:blank has no earlier page, so one Back returns Home.
        press(KeyEvent.KEYCODE_BACK)
        awaitHome()
        assertEquals(listOf<AppRoute>(AppRoute.Home), backStack())

        compose.onNodeWithTag(UiTags.HOME_ADD).performSemanticsAction(SemanticsActions.RequestFocus)
        waitUntil("Add is focused") { isFocused(UiTags.HOME_ADD) }
        pressRemote(ok)
        pressRemote(ok)
        awaitNode(UiTags.EDITOR)
        awaitMainLooper(600)
        assertEquals(listOf(AppRoute.Home, AppRoute.SiteEditor(null)), backStack())
    }

    @Test
    fun doubleSaveInTheEditorAddsOneTile() {
        launchHome(SeedSite("Site", "about:blank"))
        awaitNode(UiTags.HOME_ADD)
        click(UiTags.HOME_ADD)
        awaitNode(UiTags.EDITOR)
        compose.onNodeWithTag(UiTags.EDITOR_URL).performTextReplacement("fixture.test/x")
        compose.waitForIdle()

        doubleClick(UiTags.EDITOR_SAVE)

        awaitHome()
        waitUntil("two sites") { sitesInDb().size == 2 }
        awaitMainLooper(600)
        assertEquals(2, sitesInDb().size)
        assertEquals(listOf<AppRoute>(AppRoute.Home), backStack())
        assertFalse(isDestroyed())
        assertFalse(nodeExists(UiTags.EDITOR_ERROR))
    }
}
