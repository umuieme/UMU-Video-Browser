package com.umuieme.videowebbrowser.data.sites

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SettingsRepository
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

class LegacyHomeUrlMigrationTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settings: SettingsRepository
    private val dao = FakeSiteDao()
    private lateinit var sites: SitesRepository
    private lateinit var migration: LegacyHomeUrlMigration

    @Before
    fun setUp() {
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
        sites = SitesRepository(dao, FakeFaviconStore())
        migration = LegacyHomeUrlMigration(settings, sites)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `no legacy key changes nothing`() = runTest {
        migration.run()
        assertEquals(emptyList<Site>(), sites.sites.first())
        assertEquals(false, settings.onboardingDone.first())
    }

    @Test
    fun `legacy key becomes one site and finishes onboarding`() = runTest {
        settings.writeLegacyHomeUrl("https://www.example.com/")

        migration.run()

        val list = sites.sites.first()
        assertEquals(1, list.size)
        assertEquals("https://www.example.com/", list.single().url)
        assertEquals("example.com", list.single().name)
        assertEquals(true, settings.onboardingDone.first())
        assertNull(settings.legacyHomeUrl.first())
    }

    @Test
    fun `running twice still gives one site`() = runTest {
        settings.writeLegacyHomeUrl("https://example.com")
        migration.run()
        migration.run()
        assertEquals(1, sites.sites.first().size)
    }

    @Test
    fun `legacy url already stored is not duplicated but the key is removed`() = runTest {
        sites.add("Mine", "https://example.com")
        settings.writeLegacyHomeUrl("https://example.com")

        migration.run()

        assertEquals(listOf("Mine"), sites.sites.first().map { it.name })
        assertNull(settings.legacyHomeUrl.first())
        assertEquals(true, settings.onboardingDone.first())
    }

    @Test
    fun `other settings are untouched`() = runTest {
        settings.setDefaultNavigationMode(NavigationMode.DPad)
        settings.setZoomPercent(125)
        settings.addAllowedDomain("example.org")
        settings.writeLegacyHomeUrl("https://example.com")

        migration.run()

        val s = settings.browserSettings.first()
        assertEquals(NavigationMode.DPad, s.defaultNavigationMode)
        assertEquals(125, s.zoomPercent)
        assertEquals(setOf("example.org"), settings.allowedDomains.first())
        assertEquals(com.umuieme.videowebbrowser.data.ThemeMode.Dark, settings.themeMode.first())
    }
}
