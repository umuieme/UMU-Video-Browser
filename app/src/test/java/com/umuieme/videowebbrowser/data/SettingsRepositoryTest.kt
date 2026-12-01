package com.umuieme.videowebbrowser.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: SettingsRepository

    @Before
    fun setUp() {
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(folder.root, "settings.preferences_pb")
        }
        repository = SettingsRepository(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `defaults when nothing is stored`() = runTest {
        assertEquals(BrowserSettings(), repository.browserSettings.first())
        val defaults = repository.browserSettings.first()
        assertEquals(NavigationMode.Pointer, defaults.defaultNavigationMode)
        assertEquals(SearchEngine.DuckDuckGo, defaults.searchEngine)
        assertEquals(false, defaults.forceDark)
        assertEquals(true, defaults.adBlocking)
        assertNull(repository.legacyHomeUrl.first())
        assertEquals(false, repository.onboardingDone.first())
        assertEquals(ThemeMode.Dark, repository.themeMode.first())
        assertEquals(emptySet<String>(), repository.allowedDomains.first())
    }

    @Test
    fun `each setter round-trips`() = runTest {
        repository.setDesktopMode(true)
        assertEquals(BrowserSettings(desktopMode = true), repository.browserSettings.first())

        repository.setDefaultNavigationMode(NavigationMode.DPad)
        repository.setZoomPercent(125)
        repository.setSearchEngine(SearchEngine.Bing)
        repository.setForceDark(true)
        repository.setAdBlocking(false)
        assertEquals(
            BrowserSettings(
                desktopMode = true,
                defaultNavigationMode = NavigationMode.DPad,
                zoomPercent = 125,
                searchEngine = SearchEngine.Bing,
                forceDark = true,
                adBlocking = false,
            ),
            repository.browserSettings.first(),
        )

        repository.setDesktopMode(false)
        assertEquals(false, repository.browserSettings.first().desktopMode)
    }

    @Test
    fun `an install with the old D-pad flag reads D-pad as the default mode`() = runTest {
        repository.setDefaultNavigationMode(NavigationMode.DPad)
        assertEquals(NavigationMode.DPad, repository.browserSettings.first().defaultNavigationMode)
        repository.setDefaultNavigationMode(NavigationMode.Pointer)
        assertEquals(NavigationMode.Pointer, repository.browserSettings.first().defaultNavigationMode)
    }

    @Test
    fun `zoom is snapped to a known level before storing`() = runTest {
        repository.setZoomPercent(103)
        assertEquals(100, repository.browserSettings.first().zoomPercent)
    }

    @Test
    fun `two zoom steps started together both apply`() = runTest {
        // Both start before either write lands; each must step from the other's result.
        val first = async(Dispatchers.IO) { repository.updateZoomPercent(ZoomLevels::next) }
        val second = async(Dispatchers.IO) { repository.updateZoomPercent(ZoomLevels::next) }
        awaitAll(first, second)
        val expected = ZoomLevels.next(ZoomLevels.next(ZoomLevels.DEFAULT))
        assertEquals(expected, repository.browserSettings.first().zoomPercent)
    }

    @Test
    fun `allowlist add and remove`() = runTest {
        repository.addAllowedDomain("example.org")
        repository.addAllowedDomain("example.net")
        assertEquals(setOf("example.org", "example.net"), repository.allowedDomains.first())

        repository.removeAllowedDomain("example.org")
        assertEquals(setOf("example.net"), repository.allowedDomains.first())
    }

    @Test
    fun `onboarding flag and theme round-trip`() = runTest {
        repository.setOnboardingDone(true)
        repository.setThemeMode(ThemeMode.Light)
        assertEquals(true, repository.onboardingDone.first())
        assertEquals(ThemeMode.Light, repository.themeMode.first())
    }

    @Test
    fun `clearing the legacy home url also finishes onboarding`() = runTest {
        repository.writeLegacyHomeUrl("https://example.com/")
        assertEquals("https://example.com/", repository.legacyHomeUrl.first())

        repository.clearLegacyHomeUrlAndFinishOnboarding()

        assertNull(repository.legacyHomeUrl.first())
        assertEquals(true, repository.onboardingDone.first())
    }

    @Test
    fun `an unknown stored theme reads as Dark`() {
        assertEquals(ThemeMode.Dark, ThemeMode.fromStored("Sepia"))
        assertEquals(ThemeMode.Dark, ThemeMode.fromStored(null))
    }
}
