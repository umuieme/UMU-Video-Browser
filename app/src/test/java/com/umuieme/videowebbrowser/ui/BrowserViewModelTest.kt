package com.umuieme.videowebbrowser.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.ThemeMode
import com.umuieme.videowebbrowser.data.sites.FakeFaviconStore
import com.umuieme.videowebbrowser.data.sites.FakeSiteDao
import com.umuieme.videowebbrowser.data.sites.LegacyHomeUrlMigration
import com.umuieme.videowebbrowser.data.sites.SiteInputError
import com.umuieme.videowebbrowser.data.sites.SitesRepository
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import java.io.File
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
    private lateinit var sites: SitesRepository
    private var now = 100L

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = ioScope) { File(folder.root, "settings.preferences_pb") },
        )
        sites = SitesRepository(dao, FakeFaviconStore()) { now++ }
    }

    @After
    fun tearDown() {
        collectorScope.cancel()
        ioScope.cancel()
        Dispatchers.resetMain()
    }

    private fun createViewModel(): BrowserViewModel {
        val vm = BrowserViewModel(settings, sites, LegacyHomeUrlMigration(settings, sites))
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

    private fun startOnHome(vararg urls: String): Pair<BrowserViewModel, List<Long>> {
        val ids = runBlocking {
            settings.setOnboardingDone(true)
            urls.map { sites.add("n", it).id }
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
        vm.openSettings()
        assertEquals(AppOverlay.Settings, vm.ready().overlay)

        vm.showHome()

        assertEquals(listOf(AppRoute.Home), vm.stack())
        assertEquals(AppOverlay.None, vm.ready().overlay)
    }

    @Test
    fun `Settings from Home is a route and Back pops it`() {
        val (vm, _) = startOnHome()
        vm.openSettings()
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
        vm.onPageVisited(ids.single(), "https://example.com/watch", setOf("example.com"))
        eventually("lastUrl written") { runBlocking { sites.site(ids.single())?.lastUrl } == "https://example.com/watch" }
    }

    @Test
    fun `onPageVisited on another domain or about blank does not write`() {
        val (vm, ids) = startOnHome("https://example.com")
        vm.onPageVisited(ids.single(), "https://other.org/x", setOf("example.com"))
        vm.onPageVisited(ids.single(), "about:blank", setOf("example.com"))
        // A sentinel write goes through the same scope; once it lands, earlier writes would have too.
        vm.onPageVisited(ids.single(), "https://example.com/sentinel", setOf("example.com"))
        eventually("sentinel written") { runBlocking { sites.site(ids.single())?.lastUrl } == "https://example.com/sentinel" }
    }

    @Test
    fun `the same url twice is written once`() {
        val (vm, ids) = startOnHome("https://example.com")
        val id = ids.single()
        vm.onPageVisited(id, "https://example.com/a", setOf("example.com"))
        eventually("first write") { runBlocking { sites.site(id)?.lastUrl } == "https://example.com/a" }
        // Reset the stored value behind the ViewModel's back: a second write would restore it.
        runBlocking { sites.rememberPage(id, "marker") }
        vm.onPageVisited(id, "https://example.com/a", setOf("example.com"))
        runBlocking { delay(100) }
        assertEquals("marker", runBlocking { sites.site(id)?.lastUrl })
    }

    @Test
    fun `a site's navigation mode is stored on its row only`() {
        val (vm, ids) = startOnHome("https://a.com", "https://b.com")
        vm.setSiteNavigationMode(ids[0], NavigationMode.DPad)
        eventually("stored") { dao.rows.first { it.id == ids[0] }.navigationMode == "DPad" }
        assertNull(dao.rows.first { it.id == ids[1] }.navigationMode)
        assertEquals(false, vm.ready().settings.dpadMode)
    }

    // ---- Onboarding ------------------------------------------------------------------------

    @Test
    fun `choices are saved at once`() {
        val vm = createViewModel()
        vm.awaitStack(listOf(AppRoute.Onboarding))
        vm.chooseNavigationMode(dpad = true)
        vm.chooseTheme(ThemeMode.Light)
        eventually("saved") { vm.ready().settings.dpadMode && vm.ready().themeMode == ThemeMode.Light }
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
}
