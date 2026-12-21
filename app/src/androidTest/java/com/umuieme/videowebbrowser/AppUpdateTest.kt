package com.umuieme.videowebbrowser

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import com.umuieme.videowebbrowser.ui.UiTags
import com.umuieme.videowebbrowser.update.AppUpdate
import com.umuieme.videowebbrowser.update.AppUpdater
import com.umuieme.videowebbrowser.update.AppVersion
import com.umuieme.videowebbrowser.update.UpdateInstaller
import com.umuieme.videowebbrowser.update.UpdateSource
import com.umuieme.videowebbrowser.update.UpdateStatus
import java.io.File
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

/** The in-app update flow with a fake release and installer: nothing touches the network or installs anything. */
class AppUpdateTest : BrowserTestHarness() {

    private enum class Download { Succeeds, Fails, Hangs }

    private var download = Download.Succeeds
    private var installs = 0
    private var original: AppUpdater? = null
    private val container get() = (targetContext.applicationContext as VideoWebBrowserApp).container

    @Before
    fun useFakeUpdater() {
        original = container.appUpdater
        val source = object : UpdateSource {
            override suspend fun latest() = AppUpdate(AppVersion(9, 0, 0), "• New", "https://update.test/a.apk", 1, null)
            override suspend fun clear() = Unit
            override suspend fun download(update: AppUpdate, onProgress: (Int) -> Unit): File {
                onProgress(42)
                return when (download) {
                    Download.Succeeds -> File("update.apk")
                    Download.Fails -> throw IOException("offline")
                    Download.Hangs -> awaitCancellation()
                }
            }
        }
        val installer = object : UpdateInstaller {
            override suspend fun install(apk: File) = true.also { installs++ }
        }
        container.appUpdater = AppUpdater(source, installer, repository, AppVersion(1, 0, 0))
    }

    @After
    fun restoreUpdater() {
        container.appUpdater = original
    }

    private fun click(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun awaitFocus(tag: String) = waitUntil("$tag is focused") { isFocused(tag) }

    @Test
    fun promptOnHomeStartsOnLaterAndReturnsToTheGrid() {
        val site = launchHome(SeedSite("Test site", ABOUT_BLANK)).single()
        awaitNode(UiTags.UPDATE)
        awaitFocus(UiTags.UPDATE_CLOSE)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitNodeGone(UiTags.UPDATE)
        awaitFocus(UiTags.homeTile(site))
        assertEquals(0, installs)
    }

    @Test
    fun aFailedDownloadCanBeTriedAgainWithTheRemote() {
        download = Download.Fails
        launchHome()
        awaitFocus(UiTags.UPDATE_CLOSE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        awaitFocus(UiTags.UPDATE_INSTALL)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        // Focus moves to Cancel and then to Try again; wait for the failure itself.
        waitUntil("the download failed") {
            viewModelStatusIsFailed() && isFocused(UiTags.UPDATE_INSTALL)
        }
        download = Download.Succeeds
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil("the installer was opened") { installs == 1 }
    }

    private fun viewModelStatusIsFailed() =
        container.appUpdater!!.status.value is UpdateStatus.Failed

    @Test
    fun overAPageThePageSurvivesAndBackStopsTheDownload() {
        download = Download.Hangs
        runBlocking { repository.setAutoUpdateCheck(false) }
        launchOnSite()
        loadFixture("zoom-a")
        val webView = findWebView()

        openMenu()
        click(UiTags.MENU_SETTINGS)
        awaitNode(UiTags.SETTINGS)
        scrollSettingsTo(UiTags.SETTINGS_CHECK_UPDATES)
        click(UiTags.SETTINGS_CHECK_UPDATES)
        waitUntil("the update was found") { found() }
        compose.waitForIdle()
        click(UiTags.SETTINGS_CHECK_UPDATES)
        awaitNode(UiTags.UPDATE)

        awaitFocus(UiTags.UPDATE_CLOSE)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        awaitFocus(UiTags.UPDATE_INSTALL)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitNodeGone(UiTags.UPDATE_INSTALL)
        awaitFocus(UiTags.UPDATE_CLOSE)

        press(KeyEvent.KEYCODE_BACK)
        awaitNode(UiTags.SETTINGS)
        waitUntil("the download stopped") { found() }
        assertFalse(nodeExists(UiTags.UPDATE))
        assertEquals(0, installs)
        assertSame("the page was kept", webView, findWebView())
        assertEquals("\"zoom-a\"", evalJs("document.title"))
    }

    private fun found() =
        container.appUpdater!!.status.value is UpdateStatus.Available

    @Test
    fun buildsWithoutAnUpdaterHideTheRows() {
        container.appUpdater = null
        launchHome()
        awaitNode(UiTags.HOME_SETTINGS)
        click(UiTags.HOME_SETTINGS)
        awaitNode(UiTags.SETTINGS)
        scrollSettingsTo(UiTags.SETTINGS_REPLAY_ONBOARDING)
        assertFalse(nodeExists(UiTags.SETTINGS_CHECK_UPDATES))
    }
}
