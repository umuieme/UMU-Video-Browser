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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DevSitesTest {

    // --- Parsing ---

    @Test
    fun `parses url, name and url, and name url and mode`() {
        val text = """
            # comment
            https://a.example

              B | https://b.example
            C | https://c.example | dpad
            | https://d.example | Pointer
        """.trimIndent()
        assertEquals(
            listOf(
                DevSite(null, "https://a.example", null),
                DevSite("B", "https://b.example", null),
                DevSite("C", "https://c.example", NavigationMode.DPad),
                DevSite(null, "https://d.example", NavigationMode.Pointer),
            ),
            DevSitesSeeder.parse(text),
        )
    }

    @Test
    fun `skips lines with a misspelt mode, too many fields or no url`() {
        val text = "A | https://a.example | dapd\nB | https://b.example | dpad | x\nC |\n"
        assertEquals(emptyList<DevSite>(), DevSitesSeeder.parse(text))
    }

    // --- Seeding ---

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settings: SettingsRepository
    private lateinit var sites: SitesRepository

    @Before
    fun setUp() {
        settings = SettingsRepository(
            PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") },
        )
        sites = SitesRepository(FakeSiteDao(), FakeFaviconStore())
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `adds the sites with their modes and skips onboarding`() = runTest {
        DevSitesSeeder("Films | https://films.example | dpad\nnews.example", settings, sites).run()

        val list = sites.sites.first()
        assertEquals(listOf("Films", SiteLabels.defaultName(list[1].url)), list.map { it.name })
        assertEquals(NavigationMode.DPad, NavigationMode.fromStored(list[0].navigationMode))
        assertEquals(null, list[1].navigationMode)
        assertEquals(true, settings.onboardingDone.first())
    }

    @Test
    fun `running again adds nothing twice and keeps changes made in the app`() = runTest {
        val seeder = DevSitesSeeder("Films | https://films.example | dpad", settings, sites)
        seeder.run()
        val id = sites.sites.first().single().id
        sites.setNavigationMode(id, NavigationMode.Pointer)

        seeder.run()

        val site = sites.sites.first().single()
        assertEquals("Pointer", site.navigationMode)
    }

    @Test
    fun `a file without valid sites changes nothing`() = runTest {
        DevSitesSeeder("# only a comment\nnot a url at all", settings, sites).run()
        assertEquals(emptyList<Site>(), sites.sites.first())
        assertEquals(false, settings.onboardingDone.first())
    }
}
