package com.umuieme.videowebbrowser.update

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.umuieme.videowebbrowser.data.SettingsRepository
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdaterTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val source = FakeUpdateSource()
    private val installer = FakeUpdateInstaller()
    private lateinit var settings: SettingsRepository
    private lateinit var updater: AppUpdater
    private var now = 1_000_000_000_000L

    @Before
    fun setUp() {
        settings = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "s.preferences_pb") })
        updater = AppUpdater(source, installer, settings, AppVersion(1, 1, 0)) { now }
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun `a newer release is available`() = runBlocking {
        assertTrue(updater.checkAutomatically())
        assertEquals(UpdateStatus.Available(testUpdate), updater.status.value)
    }

    @Test
    fun `the same, an older or no release means up to date`() = runBlocking {
        listOf(testUpdate.copy(version = AppVersion(1, 1, 0)), testUpdate.copy(version = AppVersion(1, 0, 9)), null).forEach {
            source.release = it
            updater.check()
            assertEquals(UpdateStatus.UpToDate, updater.status.value)
        }
        assertEquals("old downloads are deleted", 3, source.cleared)
    }

    @Test
    fun `automatic checks run once a day, manual ones always`() = runBlocking {
        updater.checkAutomatically()
        now += AppUpdater.CHECK_INTERVAL_MS - 1
        assertFalse(updater.checkAutomatically())
        assertEquals(1, source.checks)
        updater.check()
        assertEquals(2, source.checks)
        now += AppUpdater.CHECK_INTERVAL_MS
        assertTrue(updater.checkAutomatically())
        assertEquals(3, source.checks)
    }

    @Test
    fun `a clock set back doesn't stop the checks`() = runBlocking {
        updater.checkAutomatically()
        now -= 10 * AppUpdater.CHECK_INTERVAL_MS
        assertTrue(updater.checkAutomatically())
    }

    @Test
    fun `turned off, nothing is checked automatically`() = runBlocking {
        settings.setAutoUpdateCheck(false)
        assertFalse(updater.checkAutomatically())
        assertEquals(0, source.checks)
    }

    @Test
    fun `a failed automatic check is silent and tried again at the next start`() = runBlocking {
        source.offline = true
        assertFalse(updater.checkAutomatically())
        assertEquals(UpdateStatus.Unknown, updater.status.value)
        source.offline = false
        assertTrue(updater.checkAutomatically())
    }

    @Test
    fun `a failed manual check says so`() = runBlocking {
        source.offline = true
        updater.check()
        assertEquals(UpdateStatus.CheckFailed, updater.status.value)
    }

    @Test
    fun `install downloads and opens the installer, and can be repeated`() = runBlocking {
        updater.check()
        repeat(2) { updater.downloadAndInstall() }
        assertEquals(2, installer.installs)
        assertEquals(UpdateStatus.Available(testUpdate), updater.status.value)
    }

    @Test
    fun `a failed download or a refused apk can be tried again`() = runBlocking {
        updater.check()
        source.offline = true
        updater.downloadAndInstall()
        assertEquals(UpdateStatus.Failed(testUpdate), updater.status.value)
        assertEquals(0, installer.installs)
        source.offline = false
        installer.accepts = false
        updater.downloadAndInstall()
        assertEquals(UpdateStatus.Failed(testUpdate), updater.status.value)
        installer.accepts = true
        updater.downloadAndInstall()
        assertEquals(UpdateStatus.Available(testUpdate), updater.status.value)
    }

    @Test
    fun `cancelling a download never reaches the installer`() = runBlocking {
        updater.check()
        source.downloadGate = CompletableDeferred()
        val job = launch(Dispatchers.Unconfined) { updater.downloadAndInstall() }
        assertEquals(UpdateStatus.Downloading(testUpdate, 50), updater.status.value)
        updater.check() // ignored: one thing at a time
        assertEquals(1, source.checks)
        job.cancelAndJoin()
        assertEquals(UpdateStatus.Available(testUpdate), updater.status.value)
        assertEquals(0, installer.installs)
    }

    @Test
    fun `nothing to install without a found update`() = runBlocking {
        updater.downloadAndInstall()
        assertEquals(0, installer.installs)
    }
}
