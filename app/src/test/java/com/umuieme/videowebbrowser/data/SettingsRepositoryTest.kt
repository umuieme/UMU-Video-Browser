package com.umuieme.videowebbrowser.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
        assertNull(repository.legacyHomeUrl.first())
        assertEquals(false, repository.onboardingDone.first())
        assertEquals(ThemeMode.Dark, repository.themeMode.first())
        assertEquals(emptySet<String>(), repository.allowedDomains.first())
    }

    @Test
    fun `each setter round-trips`() = runTest {
        repository.setDesktopMode(true)
        assertEquals(BrowserSettings(desktopMode = true), repository.browserSettings.first())

        repository.setDPadMode(true)
        repository.setZoomPercent(125)
        assertEquals(BrowserSettings(desktopMode = true, dpadMode = true, zoomPercent = 125), repository.browserSettings.first())

        repository.setDesktopMode(false)
        assertEquals(false, repository.browserSettings.first().desktopMode)
    }

    @Test
    fun `zoom is snapped to a known level before storing`() = runTest {
        repository.setZoomPercent(103)
        assertEquals(100, repository.browserSettings.first().zoomPercent)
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
