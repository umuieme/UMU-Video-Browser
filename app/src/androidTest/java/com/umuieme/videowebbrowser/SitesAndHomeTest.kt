package com.umuieme.videowebbrowser

import android.view.KeyEvent
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.lifecycle.Lifecycle
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.settingsDataStore
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.ui.UiTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Milestone 8 flows a remote user sees: onboarding, the Home grid, Back across screens, resume,
 * adding, editing, moving and deleting sites. Plan cases 1 to 16; case 17 is [MenuAndSettingsTest].
 *
 * Remote keys use real key events (press). Hold OK has no stable synthetic form, so it is the tile's
 * long-click action followed by an OK release, which is what the app's own OkReleaseGuard expects.
 * Move mode goes through KeyRouter, so it uses pressRemote (see BrowserTestHarness).
 */
class SitesAndHomeTest : BrowserTestHarness() {

    // ---- Helpers -----------------------------------------------------------------------------

    // The OnClick semantics action, not a touch: touch would put the window in touch mode.
    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun replaceText(tag: String, text: String) {
        compose.onNodeWithTag(tag).performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun sitesInDb(): List<Site> = runBlocking { sitesRepository.sites.first() }

    private fun textShown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(text: String) = waitUntil("text '$text' is shown\n${dumpTree()}") { textShown(text) }

    private fun nodeText(tag: String): String =
        runCatching {
            compose.onNodeWithTag(tag).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.Text)
                ?.joinToString { it.text }
                .orEmpty()
        }.getOrDefault("")

    private fun awaitStep(position: Int) =
        waitUntil("onboarding shows step $position (was '${nodeText(UiTags.ONBOARDING_STEP)}')") {
            nodeText(UiTags.ONBOARDING_STEP).contains("Step $position of 3")
        }

    private fun webViewUrl(): String? {
        val webView = findWebView() ?: return null
        var url: String? = null
        onMain { url = webView.url }
        return url
    }

    private fun awaitWebViewUrl(expected: String) =
        waitUntil("WebView url is $expected (was ${webViewUrl()})") { webViewUrl() == expected }

    private fun awaitHome() = awaitNode(UiTags.HOME)

    private fun isDestroyed() = scenario?.state == Lifecycle.State.DESTROYED

    /** Hold OK on a tile: open the options panel, then release OK as the real key would. */
    private fun holdOkOnTile(siteId: Long) {
        awaitNode(UiTags.homeTile(siteId))
        compose.onNodeWithTag(UiTags.homeTile(siteId)).performSemanticsAction(SemanticsActions.OnLongClick)
        awaitNode(UiTags.OPTIONS)
        waitUntil("options panel has focus") { isFocused(UiTags.OPTIONS_OPEN) }
        // The release of the hold: swallowed by OkReleaseGuard (it never reaches the panel's first row).
        pressRemote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
    }

    private fun goToOnboardingSiteStep() {
        awaitNode(UiTags.ONBOARDING_POINTER)
        click(UiTags.ONBOARDING_POINTER)
        awaitNode(UiTags.ONBOARDING_THEME_DARK)
        click(UiTags.ONBOARDING_CONTINUE)
        awaitNode(UiTags.ONBOARDING_URL)
    }

    // ---- Case 1 to 4: onboarding -------------------------------------------------------------

    // 1
    @Test
    fun freshInstallShowsOnboardingAndHoldBackDoesNothing() {
        launchOnboarding()
        awaitNode(UiTags.ONBOARDING)
        awaitStep(1)
        assertFalse(nodeExists(UiTags.HOME))

        holdBackExpectingNothing()

        assertTrue(nodeExists(UiTags.ONBOARDING))
        assertFalse(nodeExists(UiTags.MENU))
        assertFalse(isDestroyed())
    }

    // 2
    @Test
    fun onboardingSavesChoicesOpensTheSiteAndBackLandsOnHome() {
        launchOnboarding()
        awaitNode(UiTags.ONBOARDING_DPAD)
        click(UiTags.ONBOARDING_DPAD)

        awaitStep(2)
        awaitNode(UiTags.ONBOARDING_THEME_LIGHT)
        click(UiTags.ONBOARDING_THEME_LIGHT)
        waitUntil("Light saved") { runBlocking { repository.themeMode.first() } == ThemeMode.Light }
        click(UiTags.ONBOARDING_CONTINUE)

        awaitStep(3)
        awaitNode(UiTags.ONBOARDING_URL)
        replaceText(UiTags.ONBOARDING_URL, "fixture.test")
        click(UiTags.ONBOARDING_OPEN)

        awaitWebView()
        assertEquals(NavigationMode.DPad, runBlocking { repository.browserSettings.first() }.defaultNavigationMode)
        assertEquals(ThemeMode.Light, runBlocking { repository.themeMode.first() })
        assertTrue(runBlocking { repository.onboardingDone.first() })
        val site = sitesInDb().single()
        assertEquals("https://fixture.test", site.url)
        assertEquals("fixture.test", site.name)

        // The site can't load (the .test TLD never resolves): an error panel, no history.
        press(KeyEvent.KEYCODE_BACK)
        awaitHome()
        awaitNode(UiTags.homeTile(site.id))
        awaitText("fixture.test")
    }

    // 3
    @Test
    fun onboardingBackWalksBackThroughTheSteps() {
        launchOnboarding()
        awaitNode(UiTags.ONBOARDING_DPAD)
        click(UiTags.ONBOARDING_DPAD)
        awaitStep(2)
        awaitNode(UiTags.ONBOARDING_CONTINUE)
        click(UiTags.ONBOARDING_CONTINUE)
        awaitStep(3)

        press(KeyEvent.KEYCODE_BACK)
        awaitStep(2)

        press(KeyEvent.KEYCODE_BACK)
        awaitStep(1)
        // The earlier choice is still the selected one, and focus starts on it.
        waitUntil("D-pad card is focused") { isFocused(UiTags.ONBOARDING_DPAD) }
        assertEquals(NavigationMode.DPad, runBlocking { repository.browserSettings.first() }.defaultNavigationMode)
    }

    // 4
    @Test
    fun onboardingRejectsAnInvalidAddressAndStaysOnTheStep() {
        launchOnboarding()
        goToOnboardingSiteStep()
        replaceText(UiTags.ONBOARDING_URL, "youtube")
        click(UiTags.ONBOARDING_OPEN)

        awaitNode(UiTags.ONBOARDING_ERROR)
        assertTrue(nodeText(UiTags.ONBOARDING_ERROR).contains("doesn't look like a website address"))
        awaitStep(3)
        assertTrue(sitesInDb().isEmpty())
        assertFalse(runBlocking { repository.onboardingDone.first() })
        assertNull(findWebView())
    }

    // ---- Case 5: migration -------------------------------------------------------------------

    // 5
    @Test
    fun legacyHomeUrlBecomesOneSiteAndSurvivesRelaunch() {
        val legacyKey = stringPreferencesKey("home_url")
        runBlocking { targetContext.settingsDataStore.edit { it[legacyKey] = "https://fixture.test" } }

        launchOnboarding()
        awaitHome()
        assertFalse(nodeExists(UiTags.ONBOARDING))
        waitUntil("one tile") { sitesInDb().size == 1 }
        awaitText("fixture.test")
        waitUntil("legacy key removed") {
            runBlocking { targetContext.settingsDataStore.data.first() }[legacyKey] == null
        }

        relaunch()
        awaitHome()
        awaitNode(UiTags.homeTile(sitesInDb().single().id))
        assertEquals(1, sitesInDb().size)
    }

    // ---- Case 6 to 8: Back across screens ----------------------------------------------------

    // 6
    @Test
    fun openingASiteAndGoingBackFocusesThatTile() {
        val (idA, idB) = launchHome(
            SeedSite("Site A", "about:blank"),
            SeedSite("Site B", "about:blank#b"),
        )
        awaitNode(UiTags.homeTile(idA))
        waitUntil("tile A is focused first") { isFocused(UiTags.homeTile(idA)) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitUntil("tile B is focused") { isFocused(UiTags.homeTile(idB)) }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitWebView()

        press(KeyEvent.KEYCODE_BACK)

        awaitHome()
        waitUntil("B's tile is focused again") { isFocused(UiTags.homeTile(idB)) }
        assertNull(findWebView())
    }

    // 7
    @Test
    fun backInASiteGoesThroughPageHistoryBeforeHome() {
        launchOnSite()
        loadFixture("zoom-a")
        loadFixture("zoom-b")

        press(KeyEvent.KEYCODE_BACK)
        waitUntil("page A again (title)") { evalJs("document.title") == "\"zoom-a\"" }
        assertFalse("still in the browser", nodeExists(UiTags.HOME))
        assertTrue(findWebView() != null)

        // The site's own first page (about:blank here) is still in the page history ...
        press(KeyEvent.KEYCODE_BACK)
        awaitWebViewUrl("about:blank")
        assertFalse("still in the browser", nodeExists(UiTags.HOME))

        // ... and with nothing left, Back goes Home.
        press(KeyEvent.KEYCODE_BACK)
        awaitHome()
        assertNull(findWebView())
    }

    // 8
    @Test
    fun doubleBackOnHomeExitsTheApp() {
        launchHome(SeedSite("Site A", "about:blank"))
        awaitHome()

        press(KeyEvent.KEYCODE_BACK)
        awaitMainLooper(300)
        assertFalse("the first Back only asks", isDestroyed())
        assertTrue(nodeExists(UiTags.HOME))

        press(KeyEvent.KEYCODE_BACK)
        waitUntil("the Activity finished") { isDestroyed() }
    }

    // ---- Case 9 and 10: resume ---------------------------------------------------------------

    // 9
    @Test
    fun openingASiteResumesItsLastPage() {
        val id = launchHome(SeedSite("Site", "about:blank", lastUrl = "about:blank#resume")).single()
        openSiteFromHome(id)
        awaitWebViewUrl("about:blank#resume")
    }

    // 10
    @Test
    fun pagesOnTheSiteAreSavedAsTheResumePage() {
        launchHome(SeedSite("Site", "https://fixture.test/"))
        val id = sitesInDb().single().id
        openSiteFromHome(id)

        loadFixture("zoom-a")

        waitUntil("lastUrl saved (now: ${sitesInDb().single().lastUrl})") {
            sitesInDb().single().lastUrl == "https://fixture.test/zoom-a.html"
        }
    }

    // ---- Case 11 to 14: add, edit, delete, move ----------------------------------------------

    // 11
    @Test
    fun addingASiteFocusesItsTileAndADuplicateIsRejected() {
        val (idA) = launchHome(SeedSite("Site A", "about:blank"))
        awaitNode(UiTags.homeTile(idA))
        click(UiTags.HOME_ADD)
        awaitNode(UiTags.EDITOR)
        replaceText(UiTags.EDITOR_URL, "fixture.test/b")
        click(UiTags.EDITOR_SAVE)

        awaitHome()
        waitUntil("two sites") { sitesInDb().size == 2 }
        val added = sitesInDb().last()
        assertEquals("https://fixture.test/b", added.url)
        assertEquals("fixture.test", added.name)
        awaitNode(UiTags.homeTile(added.id))
        waitUntil("the new tile is focused") { isFocused(UiTags.homeTile(added.id)) }

        // The same address again.
        click(UiTags.HOME_ADD)
        awaitNode(UiTags.EDITOR)
        replaceText(UiTags.EDITOR_URL, "fixture.test/b")
        click(UiTags.EDITOR_SAVE)
        awaitNode(UiTags.EDITOR_ERROR)
        assertTrue(nodeText(UiTags.EDITOR_ERROR).contains("already in your sites"))
        assertEquals(2, sitesInDb().size)
        assertTrue(nodeExists(UiTags.EDITOR))
    }

    // 12
    @Test
    fun editingASiteRenamesItAndANewAddressForgetsTheResumePage() {
        val (id) = launchHome(SeedSite("Old name", "https://fixture.test/a", lastUrl = "https://fixture.test/a/deep"))
        holdOkOnTile(id)
        click(UiTags.OPTIONS_EDIT)
        awaitNode(UiTags.EDITOR)
        replaceText(UiTags.EDITOR_NAME, "Renamed")
        click(UiTags.EDITOR_SAVE)
        awaitHome()
        awaitText("Renamed")
        assertEquals("https://fixture.test/a/deep", sitesInDb().single().lastUrl)

        holdOkOnTile(id)
        click(UiTags.OPTIONS_EDIT)
        awaitNode(UiTags.EDITOR)
        replaceText(UiTags.EDITOR_URL, "https://fixture.test/other")
        click(UiTags.EDITOR_SAVE)
        awaitHome()
        waitUntil("url changed") { sitesInDb().single().url == "https://fixture.test/other" }
        assertNull(sitesInDb().single().lastUrl)
    }

    // 13
    @Test
    fun deleteAsksFirstKeepCancelsAndDeleteRemovesTheTile() {
        val (id) = launchHome(SeedSite("Doomed", "https://fixture.test/a"))

        holdOkOnTile(id)
        click(UiTags.OPTIONS_DELETE)
        awaitNode(UiTags.OPTIONS_KEEP)
        waitUntil("Keep is focused first") { isFocused(UiTags.OPTIONS_KEEP) }
        click(UiTags.OPTIONS_KEEP)
        awaitNodeGone(UiTags.OPTIONS_KEEP)
        assertTrue(nodeExists(UiTags.OPTIONS))
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.OPTIONS)
        assertTrue(nodeExists(UiTags.homeTile(id)))
        assertEquals(1, sitesInDb().size)

        holdOkOnTile(id)
        click(UiTags.OPTIONS_DELETE)
        awaitNode(UiTags.OPTIONS_DELETE_CONFIRM)
        click(UiTags.OPTIONS_DELETE_CONFIRM)

        awaitNodeGone(UiTags.homeTile(id))
        waitUntil("database empty") { sitesInDb().isEmpty() }
        // Only the Add tile is left, and it takes focus.
        waitUntil("Add tile is focused") { isFocused(UiTags.HOME_ADD) }
    }

    // 14
    @Test
    fun moveModeReordersWithTheArrowsAndSurvivesRelaunch() {
        val (a, b, c) = launchHome(
            SeedSite("A", "https://fixture.test/a"),
            SeedSite("B", "https://fixture.test/b"),
            SeedSite("C", "https://fixture.test/c"),
        )
        holdOkOnTile(a)
        click(UiTags.OPTIONS_MOVE)
        awaitNodeGone(UiTags.OPTIONS)
        // The hint changes once move mode is on, so the key handler is registered after this.
        awaitText("Use the arrows to move the site, then press OK")

        pressRemote(KeyEvent.KEYCODE_DPAD_RIGHT)
        pressRemote(KeyEvent.KEYCODE_DPAD_CENTER)

        waitUntil("order saved: ${sitesInDb().map { it.name }}") { sitesInDb().map { it.id } == listOf(b, a, c) }
        awaitText("Your sites")
        assertFalse(textShown("Use the arrows to move the site, then press OK"))

        relaunch()
        awaitHome()
        awaitNode(UiTags.homeTile(a))
        assertEquals(listOf(b, a, c), sitesInDb().map { it.id })
    }

    // ---- Case 15 and 16: Settings route and the menu -----------------------------------------

    // 15
    @Test
    fun settingsOpensFromTheHomeButtonAndFromHoldBack() {
        launchHome(SeedSite("Site A", "about:blank"))
        awaitHome()
        awaitNode(UiTags.HOME_SETTINGS)

        click(UiTags.HOME_SETTINGS)
        awaitNode(UiTags.SETTINGS)
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.SETTINGS)
        awaitHome()

        holdBack { nodeExists(UiTags.SETTINGS) }
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.SETTINGS)
        awaitHome()
    }

    // 16a
    @Test
    fun menuSiteStartPageLoadsTheStartUrlNotTheResumePage() {
        val (id) = launchHome(SeedSite("Site", "https://fixture.test/start", lastUrl = "https://fixture.test/deep"))
        openSiteFromHome(id)
        awaitWebViewUrl("https://fixture.test/deep")

        openMenu()
        click(UiTags.MENU_START_PAGE)

        awaitWebViewUrl("https://fixture.test/start")
    }

    // 16b
    @Test
    fun menuHomeGoesHomeWithTheSiteFocused() {
        val (idA, idB) = launchHome(SeedSite("A", "about:blank"), SeedSite("B", "about:blank#b"))
        awaitNode(UiTags.homeTile(idA))
        waitUntil("tile A is focused") { isFocused(UiTags.homeTile(idA)) }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        openSiteFromHome(idB)

        openMenu()
        click(UiTags.MENU_HOME)

        awaitHome()
        waitUntil("B's tile is focused") { isFocused(UiTags.homeTile(idB)) }
        assertNull(findWebView())
    }
}
