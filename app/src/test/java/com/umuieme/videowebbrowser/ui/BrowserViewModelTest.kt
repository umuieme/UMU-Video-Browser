package com.umuieme.videowebbrowser.ui

import android.graphics.Bitmap
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.umuieme.videowebbrowser.browser.FakeBrowsingDataCleaner
import com.umuieme.videowebbrowser.data.ClearDataKind
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SearchEngine
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.bookmarks.BookmarksRepository
import com.umuieme.videowebbrowser.data.bookmarks.FakeBookmarkDao
import com.umuieme.videowebbrowser.data.history.FakeHistoryDao
import com.umuieme.videowebbrowser.data.history.HistoryRepository
import com.umuieme.videowebbrowser.data.sites.FakeFaviconStore
import com.umuieme.videowebbrowser.data.sites.FakeSiteDao
import com.umuieme.videowebbrowser.data.sites.LegacyHomeUrlMigration
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.data.sites.SitesRepository
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import com.umuieme.videowebbrowser.update.AppUpdater
import com.umuieme.videowebbrowser.update.AppVersion
import com.umuieme.videowebbrowser.update.FakeUpdateInstaller
import com.umuieme.videowebbrowser.update.FakeUpdateSource
import com.umuieme.videowebbrowser.update.UpdateStatus
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito

/**
 * The ViewModel on the JVM. Main is [Dispatchers.Unconfined], so viewModelScope work runs where it
 * is resumed; the DataStore really runs on IO threads, so tests poll ([eventually]) for results.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BrowserViewModelTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var settings: SettingsRepository
    private val dao = FakeSiteDao()
    private val faviconStore = FakeFaviconStore()
    private lateinit var sites: SitesRepository
    private val historyDao = FakeHistoryDao()
    private val bookmarkDao = FakeBookmarkDao()
    private lateinit var history: HistoryRepository
    private lateinit var bookmarks: BookmarksRepository
    private val cleaner = FakeBrowsingDataCleaner()
    private var now = 100L

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = ioScope) { File(folder.root, "settings.preferences_pb") },
        )
        sites = SitesRepository(dao, faviconStore) { now++ }
        history = HistoryRepository(historyDao, { now++ })
        bookmarks = BookmarksRepository(bookmarkDao) { now++ }
    }

    @After
    fun tearDown() {
        collectorScope.cancel()
        ioScope.cancel()
        Dispatchers.resetMain()
    }

    private val updateSource = FakeUpdateSource()
    private val updateInstaller = FakeUpdateInstaller()
    private var updater: AppUpdater? = null

    private fun createViewModel(): BrowserViewModel {
        val vm = BrowserViewModel(
            settings, sites, LegacyHomeUrlMigration(settings, sites), history, bookmarks, cleaner, updater = updater,
        )
        // WhileSubscribed: keep one collector alive so state keeps updating.
        collectorScope.launch { vm.uiState.collect {} }
        return vm
    }

    private fun eventually(what: String, condition: () -> Boolean) = runBlocking {
        withTimeout(5_000) {
            while (!condition()) delay(10)
        }
    }.also { check(condition()) { "Condition not met: $what" } }

    private fun BrowserViewModel.ready(): AppUiState.Ready {
        eventually("state is Ready") { uiState.value is AppUiState.Ready }
        return uiState.value as AppUiState.Ready
    }

    private fun BrowserViewModel.stack(): List<AppRoute> = (uiState.value as AppUiState.Ready).backStack

    private fun BrowserViewModel.awaitStack(expected: List<AppRoute>) =
        eventually("stack is $expected, was ${(uiState.value as? AppUiState.Ready)?.backStack}") {
            (uiState.value as? AppUiState.Ready)?.backStack == expected
        }

    /** Opens [siteId] and waits until its Browser route is on top. */
    private fun BrowserViewModel.openSiteAndWait(siteId: Long) {
        openSite(siteId)
        eventually("browser on top") { (uiState.value as? AppUiState.Ready)?.backStack?.last() is AppRoute.Browser }
    }

    /** Reports a page of the visit on screen, like BrowserScreen does. */
    private fun BrowserViewModel.visit(url: String, homeDomains: Set<String>, title: String? = null) =
        onPageVisited(stack().last() as AppRoute.Browser, url, homeDomains, title)

    private fun startOnHome(vararg urls: String): Pair<BrowserViewModel, List<Long>> {
        val ids = runBlocking {
            settings.setOnboardingDone(true)
            urls.map { checkNotNull(sites.add("n", it)).id }
        }
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Home))
        return vm to ids
    }

    // ---- Startup ---------------------------------------------------------------------------

    @Test
    fun `fresh install starts on onboarding`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        assertEquals(ThemeMode.Dark, vm.ready().themeMode)
    }

    @Test
    fun `legacy home url starts on Home with one site`() {
        runBlocking { settings.writeLegacyHomeUrl("https://example.com") }
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Home))
        eventually("one site") { vm.ready().sites.size == 1 }
        assertEquals("https://example.com", vm.ready().sites.single().url)
        assertNull(runBlocking { settings.legacyHomeUrl.first() })
    }

    // ---- Hold Back -------------------------------------------------------------------------

    @Test
    fun `hold Back on onboarding does nothing`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        vm.onMenuRequested()
        assertEquals(listOf(AppRoute.Onboarding), vm.stack())
        assertEquals(AppOverlay.None, vm.ready().overlay)
    }

    @Test
    fun `hold Back on Home opens Settings`() {
        val (vm, _) = startOnHome()
        vm.onMenuRequested()
        assertEquals(listOf(AppRoute.Home, AppRoute.Settings), vm.stack())
    }

    @Test
    fun `hold Back on a site toggles the menu`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSite(ids.single())
        eventually("browser on top") { vm.ready().backStack.last() is AppRoute.Browser }

        vm.onMenuRequested()
        assertEquals(AppOverlay.Menu, vm.ready().overlay)
        vm.onMenuRequested()
        assertEquals(AppOverlay.None, vm.ready().overlay)
    }

    @Test
    fun `leaving the browser resets the overlay`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSite(ids.single())
        eventually("browser on top") { vm.ready().backStack.last() is AppRoute.Browser }
        vm.onMenuRequested()
        vm.openOverlayOrRoute(AppOverlay.Settings)
        assertEquals(AppOverlay.Settings, vm.ready().overlay)

        vm.showHome()

        assertEquals(listOf(AppRoute.Home), vm.stack())
        assertEquals(AppOverlay.None, vm.ready().overlay)
    }

    @Test
    fun `Settings from Home is a route and Back pops it`() {
        val (vm, _) = startOnHome()
        vm.openOverlayOrRoute(AppOverlay.Settings)
        assertEquals(listOf(AppRoute.Home, AppRoute.Settings), vm.stack())
        vm.navigateBack()
        assertEquals(listOf(AppRoute.Home), vm.stack())
    }

    // ---- Opening and resume ----------------------------------------------------------------

    @Test
    fun `openSite uses the start url and marks the site opened`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSite(ids.single())
        eventually("browser on top") { vm.ready().backStack.last() is AppRoute.Browser }
        assertEquals(AppRoute.Browser(ids.single(), "https://example.com"), vm.stack().last())
        eventually("opened written") { runBlocking { sites.site(ids.single())?.lastOpenedAt } != null }
    }

    @Test
    fun `openSite uses lastUrl when set`() {
        val (vm, ids) = startOnHome("https://example.com")
        runBlocking { sites.rememberPage(ids.single(), "https://example.com/deep") }
        vm.openSite(ids.single())
        eventually("browser on top") { vm.ready().backStack.last() is AppRoute.Browser }
        assertEquals(AppRoute.Browser(ids.single(), "https://example.com/deep"), vm.stack().last())
    }

    @Test
    fun `onPageVisited on a home domain writes lastUrl`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        vm.visit("https://example.com/watch", setOf("example.com"))
        eventually("lastUrl written") { runBlocking { sites.site(ids.single())?.lastUrl } == "https://example.com/watch" }
    }

    @Test
    fun `onPageVisited on another domain or about blank does not write`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        vm.visit("https://other.org/x", setOf("example.com"))
        vm.visit("about:blank", setOf("example.com"))
        // A sentinel write goes through the same scope; once it lands, earlier writes would have too.
        vm.visit("https://example.com/sentinel", setOf("example.com"))
        eventually("sentinel written") { runBlocking { sites.site(ids.single())?.lastUrl } == "https://example.com/sentinel" }
    }

    @Test
    fun `the same url twice is written once`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        val id = ids.single()
        vm.visit("https://example.com/a", setOf("example.com"))
        eventually("first write") { runBlocking { sites.site(id)?.lastUrl } == "https://example.com/a" }
        // Reset the stored value behind the ViewModel's back: a second write would restore it.
        runBlocking { sites.rememberPage(id, "marker") }
        vm.visit("https://example.com/a", setOf("example.com"))
        runBlocking { delay(100) }
        assertEquals("marker", runBlocking { sites.site(id)?.lastUrl })
    }

    @Test
    fun `a site's navigation mode is stored on its row only`() {
        val (vm, ids) = startOnHome("https://a.com", "https://b.com")
        vm.setSiteNavigationMode(ids[0], NavigationMode.DPad)
        eventually("stored") { dao.rows.first { it.id == ids[0] }.navigationMode == "DPad" }
        assertNull(dao.rows.first { it.id == ids[1] }.navigationMode)
        assertEquals(NavigationMode.Pointer, vm.ready().settings.defaultNavigationMode)
    }

    // ---- Onboarding ------------------------------------------------------------------------

    @Test
    fun `choices are saved at once`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        vm.chooseNavigationMode(NavigationMode.DPad)
        vm.setThemeMode(ThemeMode.Light)
        eventually("saved") {
            vm.ready().settings.defaultNavigationMode == NavigationMode.DPad && vm.ready().themeMode == ThemeMode.Light
        }
    }

    @Test
    fun `finish with an invalid address stays on onboarding with an error`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        vm.finishOnboarding("", "youtube")
        eventually("error shown") { vm.ready().onboardingError == SiteInputError.INVALID }
        assertEquals(listOf(AppRoute.Onboarding), vm.stack())
        assertTrue(runBlocking { sites.sites.first() }.isEmpty())
        assertEquals(false, runBlocking { settings.onboardingDone.first() })

        vm.clearOnboardingError()
        assertNull(vm.ready().onboardingError)
    }

    @Test
    fun `finish with a valid address inserts the site and opens it over Home`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        vm.finishOnboarding("", "fixture.test")
        eventually("browser on top") { vm.ready().backStack.size == 2 }
        val site = runBlocking { sites.sites.first() }.single()
        assertEquals("https://fixture.test", site.url)
        assertEquals("fixture.test", site.name)
        assertEquals(listOf(AppRoute.Home, AppRoute.Browser(site.id, "https://fixture.test")), vm.stack())
        assertEquals(true, runBlocking { settings.onboardingDone.first() })
    }

    // ---- Site editor -----------------------------------------------------------------------

    @Test
    fun `saveSite adds a site, pops the editor and focuses the new tile`() {
        val (vm, _) = startOnHome()
        vm.openAddSite()
        assertEquals(listOf(AppRoute.Home, AppRoute.SiteEditor(null)), vm.stack())

        vm.saveSite(null, "", "example.com/b")

        vm.awaitStack(listOf(AppRoute.Home))
        val saved = runBlocking { sites.sites.first() }.single()
        assertEquals("https://example.com/b", saved.url)
        assertEquals(saved.id, vm.ready().focusSiteId)
        vm.onFocusHandled()
        assertNull(vm.ready().focusSiteId)
    }

    @Test
    fun `saveSite rejects a duplicate and keeps the editor open`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.openAddSite()
        vm.saveSite(null, "", "example.com")
        eventually("error") { vm.ready().editorError == SiteInputError.DUPLICATE }
        assertEquals(listOf(AppRoute.Home, AppRoute.SiteEditor(null)), vm.stack())

        vm.clearEditorError()
        assertNull(vm.ready().editorError)
    }

    @Test
    fun `editing a site changes it`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openEditSite(ids.single())
        vm.saveSite(ids.single(), "Renamed", "example.com")
        vm.awaitStack(listOf(AppRoute.Home))
        eventually("renamed") { runBlocking { sites.site(ids.single())?.name } == "Renamed" }
    }

    @Test
    fun `the editor error is cleared when leaving the editor`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.openAddSite()
        vm.saveSite(null, "", "example.com")
        eventually("error") { vm.ready().editorError != null }
        vm.navigateBack()
        assertNull(vm.ready().editorError)
    }

    @Test
    fun `delete and reorder go through the repository`() {
        val (vm, ids) = startOnHome("https://a.com", "https://b.com")
        vm.reorderSites(listOf(ids[1], ids[0]))
        eventually("reordered") { vm.ready().sites.map { it.id } == listOf(ids[1], ids[0]) }
        vm.deleteSite(ids[1])
        eventually("deleted") { vm.ready().sites.map { it.id } == listOf(ids[0]) }
    }

    // ---- History ---------------------------------------------------------------------------

    private fun historyRows() = historyDao.rows

    @Test
    fun `a visit is recorded in history`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        vm.visit("https://example.com/watch", setOf("example.com"))
        eventually("row recorded") { historyRows().map { it.url } == listOf("https://example.com/watch") }
        assertEquals(1, historyRows().single().visitCount)
    }

    @Test
    fun `the same url twice in a row is recorded once`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        val id = ids.single()
        vm.visit("https://example.com/a", setOf("example.com"))
        vm.visit("https://example.com/a", setOf("example.com"))
        // A sentinel goes through the same ordered writes; once it lands, an earlier extra write would have too.
        vm.visit("https://example.com/sentinel", setOf("example.com"))
        eventually("sentinel recorded") { historyRows().size == 2 }
        assertEquals(1, historyRows().first { it.url.endsWith("/a") }.visitCount)
    }

    @Test
    fun `about blank is not recorded`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        vm.visit("about:blank", setOf("example.com"))
        vm.visit("https://example.com/sentinel", setOf("example.com"))
        eventually("sentinel recorded") { historyRows().isNotEmpty() }
        assertEquals(listOf("https://example.com/sentinel"), historyRows().map { it.url })
    }

    @Test
    fun `a title after the visit is stored`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        vm.visit("https://example.com/watch", setOf("example.com"))
        vm.onPageTitle("https://example.com/watch", "Watch page")
        eventually("title stored") { historyRows().singleOrNull()?.title == "Watch page" }
        assertEquals(1, historyRows().single().visitCount)
    }

    @Test
    fun `a page on another domain is recorded in history but is not the resume page`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.first())
        vm.visit("https://other.org/x", setOf("example.com"))
        vm.visit("https://example.com/sentinel", setOf("example.com"))
        eventually("both recorded") { historyRows().size == 2 }
        assertEquals(setOf("https://other.org/x", "https://example.com/sentinel"), historyRows().map { it.url }.toSet())
        eventually("resume written") { runBlocking { sites.site(ids.single())?.lastUrl } == "https://example.com/sentinel" }
    }

    @Test
    fun `history is listed only while History shows`() {
        runBlocking { history.recordVisit("https://example.com/a", null) }
        val (vm, ids) = startOnHome("https://example.com")
        assertNull(vm.ready().history)

        vm.openSiteAndWait(ids.single())
        vm.onMenuRequested()
        vm.openOverlayOrRoute(AppOverlay.History)
        eventually("history listed") { vm.ready().history?.map { it.url } == listOf("https://example.com/a") }

        vm.onOverlayBack()
        eventually("history dropped") { vm.ready().history == null }
    }

    @Test
    fun `clearHistory empties the table and removeHistoryEntry removes one row`() {
        runBlocking {
            history.recordVisit("https://example.com/a", null)
            history.recordVisit("https://example.com/b", null)
        }
        val (vm, _) = startOnHome()
        vm.removeHistoryEntry(historyRows().first().id)
        eventually("one removed") { historyRows().size == 1 }
        vm.clearHistory()
        eventually("cleared") { historyRows().isEmpty() }
    }

    // ---- Bookmarks -------------------------------------------------------------------------

    @Test
    fun `toggleBookmark twice adds then removes the row`() {
        val (vm, _) = startOnHome()
        vm.toggleBookmark("https://example.com/a", "A page")
        eventually("added") { bookmarkDao.rows.map { it.title } == listOf("A page") }
        eventually("in the state") { vm.ready().bookmarks.size == 1 }
        vm.toggleBookmark("https://example.com/a", "A page")
        eventually("removed") { bookmarkDao.rows.isEmpty() }
    }

    @Test
    fun `removeBookmark removes the row and the page is no longer bookmarked`() {
        runBlocking { bookmarks.toggle("https://example.com/a", "A page") }
        val (vm, _) = startOnHome()
        eventually("listed") { vm.ready().bookmarks.size == 1 }
        vm.removeBookmark(vm.ready().bookmarks.single().id)
        eventually("gone") { vm.ready().bookmarks.none { it.url == "https://example.com/a" } }
    }

    // ---- Address bar and routing -----------------------------------------------------------

    private fun BrowserViewModel.openAddressBarOver(siteId: Long) {
        openSiteAndWait(siteId)
        onMenuRequested()
        openOverlayOrRoute(AppOverlay.AddressBar)
    }

    @Test
    fun `an address on the current site loads in place`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddressBarOver(ids.single())
        val stackBefore = vm.stack()

        vm.navigateTo("https://example.com/other")

        eventually("pending load") { vm.ready().pendingLoad?.url == "https://example.com/other" }
        assertEquals(stackBefore, vm.stack())
        assertEquals(AppOverlay.None, vm.ready().overlay)

        vm.onPendingLoadHandled(vm.ready().pendingLoad!!.token)
        assertNull(vm.ready().pendingLoad)
    }

    @Test
    fun `handling an old token does not clear a newer load`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddressBarOver(ids.single())
        vm.navigateTo("https://example.com/one")
        eventually("first") { vm.ready().pendingLoad != null }
        val first = vm.ready().pendingLoad!!
        vm.navigateTo("https://example.com/two")
        eventually("second") { vm.ready().pendingLoad?.url == "https://example.com/two" }

        vm.onPendingLoadHandled(first.token)

        assertEquals("https://example.com/two", vm.ready().pendingLoad?.url)
    }

    @Test
    fun `an address on another saved site opens that site and marks it opened`() {
        val (vm, ids) = startOnHome("https://a.com", "https://b.com")
        vm.openAddressBarOver(ids[0])

        vm.navigateTo("https://b.com/x")

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(ids[1], "https://b.com/x")))
        assertEquals(AppOverlay.None, vm.ready().overlay)
        eventually("opened written") { runBlocking { sites.site(ids[1])?.lastOpenedAt } != null }
    }

    @Test
    fun `an unknown address opens an unsaved visit`() {
        val (vm, ids) = startOnHome("https://a.com")
        vm.openAddressBarOver(ids.single())

        vm.navigateTo("https://c.test")

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://c.test")))
    }

    @Test
    fun `from Home a saved address pushes the site and is never in place`() {
        val (vm, ids) = startOnHome("https://a.com")

        vm.navigateTo("https://a.com/x")

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(ids.single(), "https://a.com/x")))
        assertNull(vm.ready().pendingLoad)
    }

    @Test
    fun `an unsupported address shows an error and changes nothing`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddressBarOver(ids.single())
        val stackBefore = vm.stack()

        vm.submitAddress("javascript:alert(1)")

        eventually("error shown") { vm.ready().addressError == AddressError.UNSUPPORTED_SCHEME }
        assertEquals(stackBefore, vm.stack())
        assertEquals(AppOverlay.AddressBar, vm.ready().overlay)
        assertNull(vm.ready().pendingLoad)

        vm.onAddressQueryChanged("example.com")
        assertNull(vm.ready().addressError)
    }

    @Test
    fun `a blank address does nothing`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddressBarOver(ids.single())
        val stackBefore = vm.stack()
        vm.submitAddress("  ")
        assertEquals(stackBefore, vm.stack())
        assertEquals(AppOverlay.AddressBar, vm.ready().overlay)
    }

    @Test
    fun `a search opens an unsaved visit on the results page`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddressBarOver(ids.single())

        vm.submitAddress("cats")

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://duckduckgo.com/?q=cats")))
    }

    @Test
    fun `an unsaved visit writes no resume page and no site mode`() {
        val (vm, ids) = startOnHome("https://a.com")
        vm.openAddressBarOver(ids.single())
        vm.navigateTo("https://c.test")
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://c.test")))

        vm.visit("https://c.test/page", setOf("c.test"))
        vm.setSiteNavigationMode(null, NavigationMode.DPad)

        eventually("mode kept for the visit") { vm.ready().visitNavigationMode == NavigationMode.DPad }
        eventually("visit recorded") { historyRows().any { it.url == "https://c.test/page" } }
        assertEquals(listOf(null), dao.rows.map { it.lastUrl })
        assertEquals(listOf(null), dao.rows.map { it.navigationMode })
    }

    @Test
    fun `a new visit forgets the previous visit's mode`() {
        val (vm, ids) = startOnHome("https://a.com")
        vm.openAddressBarOver(ids.single())
        vm.navigateTo("https://c.test")
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://c.test")))
        vm.setSiteNavigationMode(null, NavigationMode.DPad)
        eventually("mode set") { vm.ready().visitNavigationMode == NavigationMode.DPad }

        vm.onMenuRequested()
        vm.openOverlayOrRoute(AppOverlay.AddressBar)
        vm.navigateTo("https://d.test")

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://d.test")))
        assertNull(vm.ready().visitNavigationMode)
    }

    @Test
    fun `the address bar from Home is a route and Back pops it`() {
        val (vm, _) = startOnHome()
        vm.openOverlayOrRoute(AppOverlay.AddressBar)
        assertEquals(listOf(AppRoute.Home, AppRoute.AddressBar), vm.stack())
        vm.navigateBack()
        assertEquals(listOf(AppRoute.Home), vm.stack())
    }

    // ---- Suggestions -----------------------------------------------------------------------

    private fun seedSuggestions() = runBlocking {
        history.recordVisit("https://fixture.test/watch/1", "Cat video")
        bookmarks.toggle("https://fixture.test/b", "Bookmarked cats")
    }

    @Test
    fun `typing gives ranked suggestions while the address bar shows`() {
        seedSuggestions()
        val (vm, ids) = startOnHome("https://fixture.test")
        vm.openAddressBarOver(ids.single())

        vm.onAddressQueryChanged("cat")

        eventually("ranked") {
            vm.ready().addressSuggestions.map { it.url } ==
                listOf("https://fixture.test/b", "https://fixture.test/watch/1")
        }
        assertTrue(vm.ready().addressSuggestions.first().isBookmark)
    }

    @Test
    fun `a blank query gives bookmarks then recent history`() {
        seedSuggestions()
        val (vm, ids) = startOnHome("https://fixture.test")
        vm.openAddressBarOver(ids.single())

        vm.onAddressQueryChanged("")

        eventually("bookmarks first") {
            vm.ready().addressSuggestions.map { it.url } ==
                listOf("https://fixture.test/b", "https://fixture.test/watch/1")
        }
    }

    @Test
    fun `no database search is made while the address bar is closed`() {
        seedSuggestions()
        val (vm, ids) = startOnHome("https://fixture.test")
        vm.openSiteAndWait(ids.single())

        vm.onAddressQueryChanged("cat")
        runBlocking { delay(400) }

        assertEquals(0, historyDao.searchCalls)
        assertEquals(0, bookmarkDao.searchCalls)
        assertEquals(emptyList<Any>(), vm.ready().addressSuggestions)
    }

    @Test
    fun `a stale report from the old visit is ignored`() {
        val (vm, ids) = startOnHome("https://a.com")
        vm.openAddressBarOver(ids.single())
        val oldRoute = vm.stack().last() as AppRoute.Browser
        vm.navigateTo("https://c.test")
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://c.test")))

        vm.onPageVisited(oldRoute, "https://a.com/late", setOf("a.com"), null)

        assertEquals("https://c.test", vm.ready().currentUrl)
        runBlocking { delay(100) }
        assertTrue(historyRows().isEmpty())
        assertNull(dao.rows.single().lastUrl)
    }

    @Test
    fun `a title that arrived before the visit is stored with it`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.single())
        vm.visit("https://example.com/watch", setOf("example.com"), title = "Early title")
        eventually("title stored") { historyRows().singleOrNull()?.title == "Early title" }
    }

    // ---- Settings --------------------------------------------------------------------------

    @Test
    fun `a saved search engine is used for the next search`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddressBarOver(ids.single())
        vm.setSearchEngine(SearchEngine.Bing)
        eventually("engine saved") { vm.ready().settings.searchEngine == SearchEngine.Bing }

        vm.submitAddress("cats")

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(null, "https://www.bing.com/search?q=cats")))
    }

    @Test
    fun `theme, force dark and ad blocking round-trip through the state`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        vm.setThemeMode(ThemeMode.Light)
        vm.setForceDark(true)
        vm.setAdBlocking(false)
        eventually("saved") {
            val ready = vm.ready()
            ready.themeMode == ThemeMode.Light && ready.settings.forceDark && !ready.settings.adBlocking
        }
    }

    @Test
    fun `the default navigation mode leaves every site's own mode alone`() {
        val (vm, ids) = startOnHome("https://a.com", "https://b.com")
        vm.setSiteNavigationMode(ids[0], NavigationMode.Pointer)
        eventually("site mode stored") { dao.rows.first { it.id == ids[0] }.navigationMode == "Pointer" }

        vm.setDefaultNavigationMode(NavigationMode.DPad)

        eventually("default saved") { vm.ready().settings.defaultNavigationMode == NavigationMode.DPad }
        assertEquals(listOf("Pointer", null), dao.rows.map { it.navigationMode })
    }

    // ---- Clearing data ---------------------------------------------------------------------

    @Test
    fun `clearing history leaves bookmarks and sites alone`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.single())
        vm.visit("https://example.com/a", setOf("example.com"))
        vm.toggleBookmark("https://example.com/a", "A")
        eventually("history and bookmark written") { historyRows().isNotEmpty() && bookmarkDao.rows.isNotEmpty() }

        vm.clearData(ClearDataKind.History)

        eventually("history empty") { historyRows().isEmpty() }
        assertEquals(1, bookmarkDao.rows.size)
        assertEquals(1, dao.rows.size)
        eventually("marked cleared") { vm.ready().clearedData == setOf(ClearDataKind.History) }
    }

    @Test
    fun `clearing cookies and the cache calls the cleaner once each`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.clearData(ClearDataKind.CookiesAndSiteData)
        vm.clearData(ClearDataKind.Cache)
        eventually("both marked") {
            vm.ready().clearedData == setOf(ClearDataKind.CookiesAndSiteData, ClearDataKind.Cache)
        }
        assertEquals(1, cleaner.cookieClears)
        assertEquals(1, cleaner.cacheClears)
    }

    @Test
    fun `cleared marks are forgotten when Settings closes`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.openOverlayOrRoute(AppOverlay.Settings)
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Settings))
        vm.clearData(ClearDataKind.Cache)
        eventually("marked") { vm.ready().clearedData.isNotEmpty() }

        vm.navigateBack()

        vm.awaitStack(listOf(AppRoute.Home))
        assertTrue(vm.ready().clearedData.isEmpty())
    }

    @Test
    fun `a failing cleaner marks nothing and does not crash`() {
        val (vm, _) = startOnHome("https://example.com")
        cleaner.failure = IllegalStateException("no WebView")

        vm.clearData(ClearDataKind.Cache)

        runBlocking { delay(100) }
        assertTrue(vm.ready().clearedData.isEmpty())
    }

    // ---- Run setup again -------------------------------------------------------------------

    @Test
    fun `run setup again puts onboarding over Home and keeps onboarding done`() {
        val (vm, _) = startOnHome("https://example.com")

        vm.replayOnboarding()

        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Onboarding))
        assertEquals(true, runBlocking { settings.onboardingDone.first() })
    }

    @Test
    fun `finishing a replay returns Home and keeps the sites`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.replayOnboarding()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Onboarding))

        vm.finishReplay()

        vm.awaitStack(listOf(AppRoute.Home))
        assertEquals(1, dao.rows.size)
    }

    @Test
    fun `a replay can add a site and open it with Home underneath`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.replayOnboarding()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Onboarding))

        vm.finishOnboarding("", "new.test")

        eventually("browser on top") { (vm.stack().last() as? AppRoute.Browser)?.openUrl == "https://new.test" }
        assertEquals(2, dao.rows.size)
        assertEquals(AppRoute.Home, vm.stack().first())
    }

    @Test
    fun `a replay with an existing address shows the duplicate error`() {
        val (vm, _) = startOnHome("https://example.com")
        vm.replayOnboarding()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Onboarding))

        vm.finishOnboarding("", "example.com")

        eventually("duplicate shown") { vm.ready().onboardingError == SiteInputError.DUPLICATE }
        assertEquals(1, dao.rows.size)
    }

    // ---- Route and save guards -------------------------------------------------------------

    @Test
    fun `opening a site twice pushes one browser route`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSite(ids.single())
        vm.openSite(ids.single())
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Browser(ids.single(), "https://example.com")))
    }

    @Test
    fun `the add and edit editors push only from Home`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openAddSite()
        vm.openAddSite()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.SiteEditor(null)))

        vm.navigateBack()
        vm.openSiteAndWait(ids.single())
        vm.openEditSite(ids.single())
        assertEquals(listOf(AppRoute.Home, AppRoute.Browser(ids.single(), "https://example.com")), vm.stack())
    }

    @Test
    fun `saving twice in a row adds one site and pops once`() {
        val (vm, _) = startOnHome()
        vm.openAddSite()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.SiteEditor(null)))

        vm.saveSite(null, "", "x.com")
        vm.saveSite(null, "", "x.com")

        vm.awaitStack(listOf(AppRoute.Home))
        assertEquals(1, dao.rows.size)
        assertNull(vm.ready().editorError)
    }

    @Test
    fun `two icons of the same size in one visit are saved once and a new visit saves again`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.single())
        val icon = Mockito.mock(Bitmap::class.java)
        Mockito.`when`(icon.width).thenReturn(64)

        vm.onFavicon(ids.single(), "https://example.com/", setOf("example.com"), icon)
        eventually("first icon saved") { faviconStore.saved.size == 1 }
        vm.onFavicon(ids.single(), "https://example.com/", setOf("example.com"), icon)
        // Nothing to poll for (a skipped write leaves no trace), so give the queued write time to run.
        runBlocking { delay(200) }
        assertEquals(listOf(ids.single()), faviconStore.saved)

        // Leaving and re-entering the site is a new visit: the same size may be written again.
        vm.navigateBack()
        vm.awaitStack(listOf(AppRoute.Home))
        vm.openSiteAndWait(ids.single())
        vm.onFavicon(ids.single(), "https://example.com/", setOf("example.com"), icon)
        eventually("saved again in the new visit") { faviconStore.saved.size == 2 }
    }

    @Test
    fun `an icon from a page off the site's domains is not saved`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids.single())
        val icon = Mockito.mock(Bitmap::class.java)
        Mockito.`when`(icon.width).thenReturn(64)

        // An allowed-once page on another site, and a page with no URL yet.
        vm.onFavicon(ids.single(), "https://other.org/", setOf("example.com"), icon)
        vm.onFavicon(ids.single(), null, setOf("example.com"), icon)
        runBlocking { delay(200) }
        assertEquals(emptyList<Long>(), faviconStore.saved)

        vm.onFavicon(ids.single(), "https://www.example.com/watch", setOf("example.com"), icon)
        eventually("on-site icon saved") { faviconStore.saved.size == 1 }
    }

    @Test
    fun `finishing onboarding twice adds one site`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))

        vm.finishOnboarding("", "x.com")
        vm.finishOnboarding("", "x.com")

        eventually("browser on top") { vm.stack().last() is AppRoute.Browser }
        assertEquals(1, dao.rows.size)
        assertEquals(2, vm.stack().size)
    }

    // ---- App updates -----------------------------------------------------------------------

    private fun withUpdater() {
        updater = AppUpdater(updateSource, updateInstaller, settings, AppVersion(1, 1, 0))
    }

    private fun BrowserViewModel.overlay() = (uiState.value as AppUiState.Ready).overlay

    @Test
    fun `a new version opens the update screen on Home, once`() {
        withUpdater()
        runBlocking { settings.setOnboardingDone(true) }
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Update))
        vm.navigateBack()
        vm.awaitStack(listOf(AppRoute.Home))
        vm.openAddSite()
        vm.navigateBack()
        vm.awaitStack(listOf(AppRoute.Home))
    }

    @Test
    fun `without a new version Home stays`() {
        withUpdater()
        updateSource.release = null
        val (vm, _) = startOnHome()
        eventually("checked") { vm.ready().updateStatus == UpdateStatus.UpToDate }
        assertEquals(listOf(AppRoute.Home), vm.stack())
    }

    @Test
    fun `the update screen waits until onboarding is over`() {
        withUpdater()
        val vm = createViewModel()
        eventually("found") { vm.ready().updateStatus is UpdateStatus.Available }
        assertEquals(listOf(AppRoute.Onboarding), vm.stack())
        vm.finishOnboarding("", "https://example.com")
        eventually("browser on top") { vm.stack().last() is AppRoute.Browser }
        assertEquals(AppOverlay.None, vm.overlay())
        vm.showHome()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Update))
    }

    @Test
    fun `over a page the update screen is an overlay and Back returns to Settings`() {
        withUpdater()
        runBlocking { settings.setAutoUpdateCheck(false) }
        val (vm, ids) = startOnHome("https://example.com")
        vm.openSiteAndWait(ids[0])
        val stack = vm.stack()
        vm.checkForUpdates()
        eventually("found") { vm.ready().updateStatus is UpdateStatus.Available }
        vm.openUpdate()
        eventually("overlay") { vm.overlay() == AppOverlay.Update }
        assertEquals("the page stays", stack, vm.stack())
        vm.onOverlayBack()
        eventually("back in Settings") { vm.overlay() == AppOverlay.Settings }
    }

    @Test
    fun `leaving the update screen stops the download`() {
        withUpdater()
        updateSource.downloadGate = CompletableDeferred()
        runBlocking { settings.setOnboardingDone(true) }
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Home, AppRoute.Update))
        vm.installUpdate()
        eventually("downloading") { vm.ready().updateStatus is UpdateStatus.Downloading }
        vm.navigateBack()
        eventually("stopped") { vm.ready().updateStatus is UpdateStatus.Available }
        updateSource.downloadGate?.complete(Unit)
        assertEquals(0, updateInstaller.installs)
    }

    @Test
    fun `builds without an updater have no update status`() {
        val (vm, _) = startOnHome()
        vm.checkForUpdates()
        assertNull(vm.ready().updateStatus)
    }
}
