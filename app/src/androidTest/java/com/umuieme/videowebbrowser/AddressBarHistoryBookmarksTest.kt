package com.umuieme.videowebbrowser

import android.view.KeyEvent
import android.webkit.WebView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.history.HistoryEntry
import com.umuieme.videowebbrowser.data.sites.Site
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Milestone 10 flows: the new menu rows, the address bar and where a typed address opens, the
 * History and Bookmarks screens, Switch mode and the Home header buttons. Plan cases 1 to 15
 * (case 16, the migration, is AppDatabaseMigrationTest).
 *
 * Only `.test` hosts are used (reserved, they never resolve), so nothing leaves the device and a
 * page that is "loaded for real" ends on the error panel. No test types a search: that would load
 * the real search engine. Assertions are about the back stack, the WebView instance and the
 * database, not page content.
 */
class AddressBarHistoryBookmarksTest : BrowserTestHarness() {

    // ---- Helpers -----------------------------------------------------------------------------

    // The OnClick semantics action, not a touch: touch would put the window in touch mode.
    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun nodeText(tag: String): String =
        runCatching {
            compose.onNodeWithTag(tag).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.Text)
                ?.joinToString { it.text }
                .orEmpty()
        }.getOrDefault("")

    private fun fieldText(): String =
        runCatching {
            compose.onNodeWithTag(UiTags.ADDRESS_FIELD).fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.EditableText)?.text.orEmpty()
        }.getOrDefault("")

    private fun textShown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun focusedTag(tag: String) = isFocused(tag)

    private fun webViewUrl(): String? {
        val webView = findWebView() ?: return null
        var url: String? = null
        onMain { url = webView.url }
        return url
    }

    private fun awaitWebViewUrl(expected: String) =
        waitUntil("WebView url is $expected (was ${webViewUrl()})") { webViewUrl() == expected }

    private fun sitesInDb(): List<Site> = runBlocking { sitesRepository.sites.first() }

    private fun historyRows(): List<HistoryEntry> = runBlocking { historyRepository.latest(100) }

    private fun bookmarkRows(): List<Bookmark> = runBlocking { bookmarksRepository.latest(100) }

    private fun siteMode(siteId: Long) = runBlocking { sitesRepository.site(siteId)?.navigationMode }

    private fun awaitHome() = awaitNode(UiTags.HOME)

    /** Presses Back (twice if a keyboard needs one first) until [done] holds. */
    private fun backUntil(what: String, done: () -> Boolean) {
        repeat(3) {
            if (done()) return
            press(KeyEvent.KEYCODE_BACK)
            awaitMainLooper(400)
        }
        waitUntil(what, condition = done)
    }

    private fun openAddressBarFromMenu() {
        openMenu()
        click(UiTags.MENU_ADDRESS_BAR)
        awaitNode(UiTags.ADDRESS_FIELD)
    }

    private fun typeAddress(text: String) {
        compose.onNodeWithTag(UiTags.ADDRESS_FIELD).performTextReplacement(text)
        compose.waitForIdle()
    }

    private fun submitAddress(text: String) {
        typeAddress(text)
        compose.onNodeWithTag(UiTags.ADDRESS_FIELD).performImeAction()
        compose.waitForIdle()
    }

    private fun backStackIs(vararg routes: AppRoute) = backStack() == routes.toList()

    /** Waits for a WebView other than [old] (a new visit builds a new one). */
    private fun awaitNewWebView(old: WebView?): WebView {
        waitUntil("a new WebView replaces the old one") { findWebView().let { it != null && it !== old } }
        return awaitWebView()
    }

    /** Hold OK on a list row: its long-click action, then the release of OK, as the real key sends it. */
    private fun holdOkOn(rowTag: String, optionsTag: String) {
        awaitNode(rowTag)
        compose.onNodeWithTag(rowTag).performSemanticsAction(SemanticsActions.OnLongClick)
        awaitNode(optionsTag)
        waitUntil("options panel has focus") { focusedTag(optionsTag) }
        pressRemote(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
    }

    private fun rowY(tag: String): Float =
        compose.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y

    // ---- 1: menu rows ------------------------------------------------------------------------

    // 1
    @Test
    fun menuShowsTheNewRowsWithRefreshFocusedAndBackForwardDisabled() {
        launchOnSite()
        openMenu()
        waitUntil("Refresh is focused") { focusedTag(UiTags.MENU_REFRESH) }
        compose.onNodeWithTag(UiTags.MENU_BACK).assertIsNotEnabled()
        compose.onNodeWithTag(UiTags.MENU_FORWARD).assertIsNotEnabled()
        for (tag in listOf(
            UiTags.MENU_HOME, UiTags.MENU_ADDRESS_BAR, UiTags.MENU_BOOKMARK, UiTags.MENU_BOOKMARKS,
            UiTags.MENU_HISTORY, UiTags.MENU_SWITCH_MODE, UiTags.MENU_START_PAGE,
        )) {
            assertTrue("$tag exists", nodeExists(tag))
        }
    }

    // 1b: an unsaved visit has no Site start page.
    @Test
    fun unsavedVisitHidesSiteStartPage() {
        launchOnSite()
        val old = awaitWebView()
        openAddressBarFromMenu()
        submitAddress("c.test")
        waitUntil("unsaved visit on screen: ${backStack()}") {
            backStackIs(AppRoute.Home, AppRoute.Browser(null, "https://c.test"))
        }
        awaitNewWebView(old)
        openMenu()
        assertFalse(nodeExists(UiTags.MENU_START_PAGE))
        assertTrue(nodeExists(UiTags.MENU_HOME))
    }

    // ---- 2 to 4: Back, Forward, Refresh, Home ------------------------------------------------

    // 2
    @Test
    fun menuBackAndForwardUseThePageHistory() {
        launchOnSite()
        loadFixture("history-a")
        loadFixture("history-b")
        val atB = historyIndex()

        // The check is the WebView's own history position, not the restored page's content: WebView
        // restores a loadDataWithBaseURL entry (how fixtures are loaded) from memory and, under load,
        // sometimes returns an empty document (url "data:text/html;...;base64,") for it.
        openMenu()
        click(UiTags.MENU_BACK)
        waitUntil("history went back one entry (index ${historyIndex()}, was $atB)") { historyIndex() == atB - 1 }
        awaitNodeGone(UiTags.MENU)

        openMenu()
        click(UiTags.MENU_FORWARD)
        waitUntil("history went forward one entry (index ${historyIndex()}, was $atB)") { historyIndex() == atB }
        awaitNodeGone(UiTags.MENU)
    }

    private fun historyIndex(): Int {
        val webView = awaitWebView()
        var index = -1
        onMain { index = webView.copyBackForwardList().currentIndex }
        return index
    }

    // 3
    @Test
    fun menuRefreshReloadsThePage() {
        launchOnSite()
        loadFixture("history-a")
        assertEquals("\"load\"", evalJs("window.__marker"))
        evalJs("window.__marker = 1")
        assertEquals("1", evalJs("window.__marker"))

        openMenu()
        click(UiTags.MENU_REFRESH)

        waitUntil("the page reloaded (marker was ${evalJs("window.__marker")})") {
            evalJs("window.__marker") == "\"load\""
        }
        awaitNodeGone(UiTags.MENU)
    }

    // 4
    @Test
    fun menuHomeGoesHomeWithTheSiteTileFocused() {
        val id = launchOnSite()
        openMenu()
        click(UiTags.MENU_HOME)
        awaitHome()
        waitUntil("the site's tile is focused") { focusedTag(UiTags.homeTile(id)) }
        assertEquals(listOf<AppRoute>(AppRoute.Home), backStack())
    }

    // ---- 5 to 8: the address bar -------------------------------------------------------------

    // 5
    @Test
    fun addressOnTheSameSiteLoadsInPlace() {
        val id = launchOnSite("https://fixture.test")
        loadFixture("history-a")
        val webView = awaitWebView()
        val stackBefore = backStack()

        openAddressBarFromMenu()
        waitUntil("field shows the page address (was '${fieldText()}')") {
            fieldText() == "https://fixture.test/history-a.html"
        }
        submitAddress("fixture.test/other")

        awaitNodeGone(UiTags.ADDRESS_BAR)
        assertEquals(stackBefore, backStack())
        assertSame(webView, findWebView())
        awaitWebViewUrl("https://fixture.test/other")
        assertEquals(listOf(AppRoute.Home, AppRoute.Browser(id, "https://fixture.test")), backStack())
    }

    // 6
    @Test
    fun addressOnAnotherSavedSiteOpensThatSiteAndUnknownOneIsUnsaved() {
        val (idA, idB) = launchHome(SeedSite("Site A", "https://a.test"), SeedSite("Site B", "https://b.test"))
        openSiteFromHome(idA)
        val webViewA = awaitWebView()
        assertNull(sitesInDb().first { it.id == idB }.lastOpenedAt)

        openAddressBarFromMenu()
        submitAddress("b.test/x")
        waitUntil("B opened: ${backStack()}") {
            backStackIs(AppRoute.Home, AppRoute.Browser(idB, "https://b.test/x"))
        }
        assertNotNull(sitesInDb().first { it.id == idB }.lastOpenedAt)
        val webViewB = awaitNewWebView(webViewA)

        openAddressBarFromMenu()
        submitAddress("c.test")
        waitUntil("unsaved visit: ${backStack()}") {
            backStackIs(AppRoute.Home, AppRoute.Browser(null, "https://c.test"))
        }
        awaitNewWebView(webViewB)

        // The error panel has no page history, so Back goes straight Home.
        press(KeyEvent.KEYCODE_BACK)
        awaitHome()
        assertEquals(listOf<AppRoute>(AppRoute.Home), backStack())
        // No tile was added for the unsaved visit.
        assertEquals(2, sitesInDb().size)
    }

    // 7
    @Test
    fun unsupportedSchemeShowsAnErrorAndChangesNothing() {
        launchOnSite("https://fixture.test")
        loadFixture("history-a")
        val stackBefore = backStack()
        val urlBefore = webViewUrl()

        openAddressBarFromMenu()
        submitAddress("javascript:alert(1)")

        awaitNode(UiTags.ADDRESS_ERROR)
        assertTrue(nodeExists(UiTags.ADDRESS_BAR))
        assertEquals(stackBefore, backStack())
        assertEquals(urlBefore, webViewUrl())
    }

    // 8
    @Test
    fun backFromTheAddressBarReturnsToTheMenuOnItsRowWithoutReloading() {
        launchOnSite("https://fixture.test")
        loadFixture("history-a")
        val webView = awaitWebView()
        evalJs("window.__marker = 'kept'")

        openAddressBarFromMenu()
        backUntil("the menu is back") { nodeExists(UiTags.MENU) && !nodeExists(UiTags.ADDRESS_BAR) }

        waitUntil("Address bar row is focused") { focusedTag(UiTags.MENU_ADDRESS_BAR) }
        assertSame(webView, findWebView())
        assertEquals("\"kept\"", evalJs("window.__marker"))
    }

    // ---- 9: suggestions ----------------------------------------------------------------------

    // 9
    @Test
    fun suggestionsListBookmarksBeforeHistoryAndOkOpensInPlace() {
        launchOnSite("https://fixture.test")
        val webView = awaitWebView()
        seedHistory("https://fixture.test/watch/1", "Cat video", System.currentTimeMillis())
        seedBookmark("https://fixture.test/b", "Bookmarked cats")
        val stackBefore = backStack()

        openAddressBarFromMenu()
        typeAddress("cat")

        val searchLabel = targetContext.getString(R.string.address_action_search, SearchEngine.DEFAULT.label, "cat")
        awaitNode(UiTags.addressSuggestion(1))
        assertEquals(searchLabel, nodeText(UiTags.ADDRESS_ACTION))
        assertTrue(nodeText(UiTags.addressSuggestion(0)).contains("Bookmarked cats"))
        assertTrue(nodeText(UiTags.addressSuggestion(1)).contains("Cat video"))
        assertTrue(rowY(UiTags.ADDRESS_ACTION) < rowY(UiTags.addressSuggestion(0)))
        assertTrue(rowY(UiTags.addressSuggestion(0)) < rowY(UiTags.addressSuggestion(1)))

        click(UiTags.addressSuggestion(1))

        awaitNodeGone(UiTags.ADDRESS_BAR)
        awaitWebViewUrl("https://fixture.test/watch/1")
        assertSame(webView, findWebView())
        assertEquals(stackBefore, backStack())
    }

    // ---- 10: recording visits ----------------------------------------------------------------

    // 10
    @Test
    fun visitsAreRecordedWithTheirTitleAndRevisitsCount() {
        launchOnSite("https://fixture.test")
        val urlA = "https://fixture.test/history-a.html"

        loadFixture("history-a")
        waitUntil("A recorded with its title: ${historyRows()}") {
            historyRows().any { it.url == urlA && it.title == "history-a" }
        }
        assertEquals(1, historyRows().first { it.url == urlA }.visitCount)

        // The same URL twice in a row is written once, so go through B before A again.
        loadFixture("history-b")
        waitUntil("B recorded") { historyRows().any { it.url == "https://fixture.test/history-b.html" } }
        loadFixture("history-a")
        waitUntil("A counted twice: ${historyRows()}") { historyRows().firstOrNull { it.url == urlA }?.visitCount == 2 }
        // about:blank and the error page are never recorded.
        assertTrue(historyRows().all { it.url.startsWith("https://") })
    }

    // ---- 11 and 12: bookmarks ----------------------------------------------------------------

    // 11
    @Test
    fun bookmarkPageAddsARowAndTheMenuOffersRemoving() {
        launchOnSite("https://fixture.test")
        loadFixture("history-a")
        val urlA = "https://fixture.test/history-a.html"
        // The title reaches the history row and the page state about together; wait for it so the
        // bookmark gets the title and not the URL.
        waitUntil("title recorded") { historyRows().any { it.url == urlA && it.title == "history-a" } }

        openMenu()
        assertTrue(nodeText(UiTags.MENU_BOOKMARK).contains("Bookmark page"))
        click(UiTags.MENU_BOOKMARK)
        waitUntil("bookmark stored: ${bookmarkRows()}") { bookmarkRows().any { it.url == urlA } }
        assertEquals("history-a", bookmarkRows().single { it.url == urlA }.title)

        if (!nodeExists(UiTags.MENU)) openMenu()
        waitUntil("the row reads Remove bookmark (was '${nodeText(UiTags.MENU_BOOKMARK)}')") {
            nodeText(UiTags.MENU_BOOKMARK).contains("Remove bookmark")
        }
        click(UiTags.MENU_BOOKMARK)
        waitUntil("bookmark removed") { bookmarkRows().none { it.url == urlA } }
    }

    // 12
    @Test
    fun bookmarksScreenListsNewestFirstDeletesWithConfirmAndOpens() {
        launchOnSite("https://fixture.test")
        val now = System.currentTimeMillis()
        seedBookmark("https://fixture.test/old", "Older bookmark", now - 10_000)
        seedBookmark("https://fixture.test/new", "Newer bookmark", now)
        val webView = awaitWebView()

        openMenu()
        click(UiTags.MENU_BOOKMARKS)
        awaitNode(UiTags.BOOKMARKS)
        val rows = bookmarkRows()
        val newer = rows.first { it.title == "Newer bookmark" }
        val older = rows.first { it.title == "Older bookmark" }
        awaitNode(UiTags.bookmark(older.id))
        assertTrue(rowY(UiTags.bookmark(newer.id)) < rowY(UiTags.bookmark(older.id)))
        waitUntil("the newest row is focused") { focusedTag(UiTags.bookmark(newer.id)) }

        // Delete the newer one: Keep first, then Delete.
        holdOkOn(UiTags.bookmark(newer.id), UiTags.BOOKMARK_OPTIONS_OPEN)
        click(UiTags.BOOKMARK_OPTIONS_DELETE)
        awaitNode(UiTags.BOOKMARK_KEEP)
        waitUntil("Keep is focused first") { focusedTag(UiTags.BOOKMARK_KEEP) }
        click(UiTags.BOOKMARK_KEEP)
        awaitNodeGone(UiTags.BOOKMARK_KEEP)
        assertEquals(2, bookmarkRows().size)

        click(UiTags.BOOKMARK_OPTIONS_DELETE)
        awaitNode(UiTags.BOOKMARK_DELETE_CONFIRM)
        click(UiTags.BOOKMARK_DELETE_CONFIRM)
        waitUntil("deleted") { bookmarkRows().map { it.title } == listOf("Older bookmark") }
        awaitNodeGone(UiTags.bookmark(newer.id))

        // OK on the other one opens it, in place (same site).
        click(UiTags.bookmark(older.id))
        awaitNodeGone(UiTags.BOOKMARKS)
        awaitWebViewUrl("https://fixture.test/old")
        assertSame(webView, findWebView())
    }

    // ---- 13: history screen ------------------------------------------------------------------

    // 13
    @Test
    fun historyScreenGroupsByDayRemovesAndClearsWithConfirm() {
        launchOnSite("https://fixture.test")
        val now = System.currentTimeMillis()
        val startOfToday = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        seedHistory("https://fixture.test/today", "Today page", now)
        seedHistory("https://fixture.test/yesterday", "Yesterday page", startOfToday - 12 * 60 * 60 * 1000)

        openMenu()
        click(UiTags.MENU_HISTORY)
        awaitNode(UiTags.HISTORY)
        val today = historyRows().first { it.title == "Today page" }
        val yesterday = historyRows().first { it.title == "Yesterday page" }
        awaitNode(UiTags.historyEntry(yesterday.id))
        assertTrue(textShown("Today"))
        assertTrue(textShown("Yesterday"))
        assertTrue(rowY(UiTags.historyEntry(today.id)) < rowY(UiTags.historyEntry(yesterday.id)))

        // Hold OK on an entry, Remove: gone at once, no confirmation.
        holdOkOn(UiTags.historyEntry(yesterday.id), UiTags.HISTORY_OPTIONS_OPEN)
        click(UiTags.HISTORY_OPTIONS_REMOVE)
        awaitNodeGone(UiTags.historyEntry(yesterday.id))
        waitUntil("row removed from the table") { historyRows().none { it.id == yesterday.id } }
        assertEquals(1, historyRows().size)

        // Clear history: Keep changes nothing.
        waitUntil("Clear history is focused") { focusedTag(UiTags.HISTORY_CLEAR) }
        click(UiTags.HISTORY_CLEAR)
        awaitNode(UiTags.HISTORY_KEEP)
        waitUntil("Keep is focused first") { focusedTag(UiTags.HISTORY_KEEP) }
        click(UiTags.HISTORY_KEEP)
        awaitNode(UiTags.HISTORY_CLEAR)
        assertEquals(1, historyRows().size)
        assertTrue(nodeExists(UiTags.historyEntry(today.id)))

        // Clear history, Clear: the real empty message (not a loading state) and an empty table.
        click(UiTags.HISTORY_CLEAR)
        awaitNode(UiTags.HISTORY_CLEAR_CONFIRM)
        click(UiTags.HISTORY_CLEAR_CONFIRM)
        awaitNode(UiTags.HISTORY_EMPTY)
        assertTrue(historyRows().isEmpty())
        assertTrue(textShown(targetContext.getString(R.string.history_empty)))
    }

    // ---- 14: switch mode ---------------------------------------------------------------------

    // 14
    @Test
    fun switchModeFlipsThePerSiteModeAndClosesTheMenu() {
        val id = launchOnSite(navigationMode = NavigationMode.Pointer)
        loadFixture("spatial-grid")
        val webView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }

        openMenu()
        assertTrue(nodeText(UiTags.MENU_SWITCH_MODE).contains("Switch to D-pad"))
        click(UiTags.MENU_SWITCH_MODE)
        waitUntil("the site row says DPad") { siteMode(id) == "DPad" }
        awaitNodeGone(UiTags.MENU)
        waitUntil("WebView focused again") { var f = false; onMain { f = webView.hasFocus() }; f }

        pressRemote(KeyEvent.KEYCODE_DPAD_DOWN)
        waitUntil("the ring is on b1 (was ${activeId()})") { activeId() == "b1" }

        openMenu()
        assertTrue(nodeText(UiTags.MENU_SWITCH_MODE).contains("Switch to pointer"))
        click(UiTags.MENU_SWITCH_MODE)
        waitUntil("the site row says Pointer") { siteMode(id) == "Pointer" }
        awaitNodeGone(UiTags.MENU)
    }

    // ---- 15: Home header ---------------------------------------------------------------------

    // 15
    @Test
    fun homeHeaderOpensTheThreeRoutesAndTheAddressBarOpensASavedSite() {
        val id = launchHome(SeedSite("Fixture", "https://fixture.test")).single()
        awaitHome()
        awaitNode(UiTags.HOME_ADDRESS_BAR)

        click(UiTags.HOME_BOOKMARKS)
        awaitNode(UiTags.BOOKMARKS)
        assertEquals(listOf(AppRoute.Home, AppRoute.Bookmarks), backStack())
        backUntil("Home again") { nodeExists(UiTags.HOME) && !nodeExists(UiTags.BOOKMARKS) }

        click(UiTags.HOME_HISTORY)
        awaitNode(UiTags.HISTORY)
        assertEquals(listOf(AppRoute.Home, AppRoute.History), backStack())
        backUntil("Home again") { nodeExists(UiTags.HOME) && !nodeExists(UiTags.HISTORY) }

        click(UiTags.HOME_ADDRESS_BAR)
        awaitNode(UiTags.ADDRESS_FIELD)
        assertEquals(listOf(AppRoute.Home, AppRoute.AddressBar), backStack())
        backUntil("Home again") { nodeExists(UiTags.HOME) && !nodeExists(UiTags.ADDRESS_BAR) }

        click(UiTags.HOME_ADDRESS_BAR)
        awaitNode(UiTags.ADDRESS_FIELD)
        submitAddress("fixture.test")
        waitUntil("the saved site opened: ${backStack()}") {
            backStackIs(AppRoute.Home, AppRoute.Browser(id, "https://fixture.test"))
        }
        awaitWebView()
    }
}
