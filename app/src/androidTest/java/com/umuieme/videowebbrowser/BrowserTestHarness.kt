package com.umuieme.videowebbrowser

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.umuieme.videowebbrowser.browser.policy.AdBlocker
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.bookmarks.BookmarksRepository
import com.umuieme.videowebbrowser.data.history.HistoryRepository
import com.umuieme.videowebbrowser.data.sites.SitesRepository
import com.umuieme.videowebbrowser.ui.AppUiState
import com.umuieme.videowebbrowser.ui.BrowserViewModel
import com.umuieme.videowebbrowser.ui.nav.AppRoute
import androidx.lifecycle.ViewModelProvider
import com.umuieme.videowebbrowser.data.settingsDataStore
import com.umuieme.videowebbrowser.input.InputTuning
import com.umuieme.videowebbrowser.ui.UiTags
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule

/**
 * Shared setup for the UI tests.
 *
 * - Starts every test from clean settings and an empty sites table (the DataStore and the database
 *   are cleared, not the process, so the instrumentation survives) and launches [MainActivity]
 *   itself, so a test can seed settings and sites first.
 * - Drives the app like a remote: real key events through [Instrumentation.sendKeySync], which pass
 *   through MainActivity.dispatchKeyEvent. Hold Back = DOWN, wait for the menu, UP.
 * - Loads fixture pages from the *test* APK's assets with loadDataWithBaseURL: the app's WebView
 *   can't see `file:///android_asset/` of the test APK, and nothing touches the network.
 */
abstract class BrowserTestHarness {

    @get:Rule
    val compose: ComposeTestRule = createEmptyComposeRule()

    protected val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    protected val targetContext: Context = instrumentation.targetContext
    protected val repository: SettingsRepository
        get() = (targetContext.applicationContext as VideoWebBrowserApp).container.settingsRepository

    protected val sitesRepository: SitesRepository
        get() = (targetContext.applicationContext as VideoWebBrowserApp).container.sitesRepository

    protected val historyRepository: HistoryRepository
        get() = (targetContext.applicationContext as VideoWebBrowserApp).container.historyRepository

    protected val bookmarksRepository: BookmarksRepository
        get() = (targetContext.applicationContext as VideoWebBrowserApp).container.bookmarksRepository

    protected var scenario: ActivityScenario<MainActivity>? = null

    /** The Activity's ViewModel: the same instance AppRoot uses. */
    protected fun viewModel(): BrowserViewModel {
        var vm: BrowserViewModel? = null
        scenario!!.onActivity { vm = ViewModelProvider(it, BrowserViewModel.Factory)[BrowserViewModel::class.java] }
        return vm!!
    }

    /** The current back stack, or empty while the app is still loading. */
    protected fun backStack(): List<AppRoute> =
        (viewModel().uiState.value as? AppUiState.Ready)?.backStack.orEmpty()

    /** Writes a history row with an explicit visit time (the repository would use the clock). */
    protected fun seedHistory(url: String, title: String?, visitedAt: Long) {
        val container = (targetContext.applicationContext as VideoWebBrowserApp).container
        runBlocking { container.historyDao.upsertVisit(url, title, visitedAt) }
    }

    /** Writes a bookmark with an explicit time, so "newest first" is deterministic. */
    protected fun seedBookmark(url: String, title: String, createdAt: Long = System.currentTimeMillis()) {
        val container = (targetContext.applicationContext as VideoWebBrowserApp).container
        runBlocking { container.bookmarkDao.insert(Bookmark(url = url, title = title, createdAt = createdAt)) }
    }

    /** A site to put in the database before launching. */
    protected data class SeedSite(
        val name: String,
        val url: String,
        val lastUrl: String? = null,
        val navigationMode: NavigationMode? = null,
    )

    @Before
    fun clearSettingsAndSites() {
        // A developer's dev-sites.txt must not add sites to tests that expect none.
        (targetContext.applicationContext as VideoWebBrowserApp).container.devSitesEnabled = false
        runBlocking {
            targetContext.settingsDataStore.edit { it.clear() }
            (targetContext.applicationContext as VideoWebBrowserApp).container.database.clearAllTables()
        }
    }

    @After
    fun closeActivity() {
        scenario?.close()
        scenario = null
    }

    /** Fresh install: nothing seeded, so the app starts on onboarding. */
    protected fun launchOnboarding() {
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    /** Seeds [sites] (in order) and marks onboarding done, then launches on the Home grid. Returns the site ids. */
    protected fun launchHome(vararg sites: SeedSite): List<Long> {
        val ids = runBlocking {
            repository.setOnboardingDone(true)
            sites.map { seed ->
                val site = checkNotNull(sitesRepository.add(seed.name, seed.url))
                seed.lastUrl?.let { sitesRepository.rememberPage(site.id, it) }
                seed.navigationMode?.let { sitesRepository.setNavigationMode(site.id, it) }
                site.id
            }
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        return ids
    }

    /** Seeds one site, launches, opens it from Home with OK and waits for the WebView. */
    protected fun launchOnSite(url: String = ABOUT_BLANK, navigationMode: NavigationMode? = null): Long {
        val id = launchHome(SeedSite(name = "Test site", url = url, navigationMode = navigationMode)).single()
        openSiteFromHome(id)
        return id
    }

    /** On Home: waits for the tile of [siteId] to be focused, presses OK and waits for the WebView. */
    protected fun openSiteFromHome(siteId: Long) {
        awaitNode(UiTags.homeTile(siteId))
        waitUntil("tile $siteId is focused") { isFocused(UiTags.homeTile(siteId)) }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        awaitWebView()
    }

    /** The saved browsing options, read from DataStore. */
    protected fun settings() = runBlocking { repository.browserSettings.first() }

    /**
     * Scrolls the Settings list until [tag] is composed. A LazyColumn doesn't compose rows that are
     * off screen, so rows below the fold must be scrolled to before they can be found or clicked.
     */
    protected fun scrollSettingsTo(tag: String) {
        compose.onNodeWithTag(UiTags.SETTINGS_LIST).performScrollToNode(hasTestTag(tag))
        compose.waitForIdle()
    }

    protected fun isFocused(tag: String) = runCatching { compose.onNodeWithTag(tag).assertIsFocused() }.isSuccess

    protected fun relaunch() {
        scenario?.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    // ---- WebView -------------------------------------------------------------------------

    protected fun findWebView(): WebView? {
        var result: WebView? = null
        scenario?.onActivity { activity -> result = activity.window.decorView.firstWebView() }
        return result
    }

    private fun View.firstWebView(): WebView? {
        if (this is WebView) return this
        if (this is ViewGroup) {
            for (i in 0 until childCount) getChildAt(i).firstWebView()?.let { return it }
        }
        return null
    }

    protected fun dumpTree(): String {
        val sb = StringBuilder()
        fun walk(v: View, d: Int) {
            sb.append("  ".repeat(d)).append(v.javaClass.simpleName).append('\n')
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), d + 1)
        }
        scenario?.onActivity { walk(it.window.decorView, 0) }
        sb.append(runCatching { compose.onRoot().printToString() }.getOrElse { "no compose: $it" })
        return sb.toString()
    }

    protected fun awaitWebView(): WebView {
        var webView: WebView? = null
        waitUntil("the WebView is attached\n${dumpTree()}") { findWebView().also { webView = it } != null }
        return webView!!
    }

    /** Loads `fixtures/<name>.html` and waits until the page's `<title>` is [name]. */
    protected fun loadFixture(name: String) {
        val html = instrumentation.context.assets.open("fixtures/$name.html").bufferedReader().use { it.readText() }
        val webView = awaitWebView()
        instrumentation.runOnMainSync {
            // historyUrl = the base URL, so WebView.getUrl() reports it like it would for a real page
            // (null would make it "about:blank" and page titles would arrive for the wrong URL).
            val url = "https://fixture.test/$name.html"
            webView.loadDataWithBaseURL(url, html, "text/html", "utf-8", url)
        }
        waitUntil("fixture $name is loaded") { evalJs("document.title") == "\"$name\"" }
    }

    /** Runs [script] in the page and returns the raw JSON result, or null on timeout. */
    protected fun evalJs(script: String): String? {
        val webView = findWebView() ?: return null
        val latch = CountDownLatch(1)
        var result: String? = null
        instrumentation.runOnMainSync {
            webView.evaluateJavascript(script) { value -> result = value; latch.countDown() }
        }
        return if (latch.await(5, TimeUnit.SECONDS)) result else null
    }

    /**
     * Replaces the ad list with [domains] (no never-block entries). Waits for the real asynchronous
     * load first, so it can't overwrite the test list later. The `.test` hosts never resolve, so
     * nothing reaches the network.
     */
    protected fun useTestAdList(vararg domains: String) {
        val holder = (targetContext.applicationContext as VideoWebBrowserApp).container.adBlockerHolder
        waitUntil("the ad list is loaded") { holder.adBlocker != null }
        holder.adBlocker = AdBlocker(domains.toSet())
    }

    protected fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    // ---- Waiting --------------------------------------------------------------------------

    /**
     * Polls [condition] until it is true. Not `compose.waitUntil`: that also waits for Compose to
     * be idle, which the page-loading bar and the pointer's animations can prevent.
     */
    protected fun waitUntil(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { "Timed out waiting for: $what" }
            // The compose rule runs effects (LaunchedEffect) on its own test dispatcher, which only
            // advances when the rule syncs. Without this, e.g. a zoom change would not reach the
            // WebView until something else touched the rule.
            compose.waitForIdle()
            awaitMainLooper(POLL_MS)
        }
    }

    /** Blocks until the main looper has run everything scheduled up to [delayMs] from now. */
    protected fun awaitMainLooper(delayMs: Long) {
        val latch = CountDownLatch(1)
        Handler(Looper.getMainLooper()).postDelayed({ latch.countDown() }, delayMs)
        latch.await(delayMs + 5_000, TimeUnit.MILLISECONDS)
    }

    protected fun nodeExists(tag: String): Boolean =
        compose.onAllNodesWithTagSafe(tag)

    private fun ComposeTestRule.onAllNodesWithTagSafe(tag: String): Boolean =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    protected fun awaitNode(tag: String) = waitUntil("node $tag exists\n${dumpTree()}") { nodeExists(tag) }

    protected fun awaitNodeGone(tag: String) = waitUntil("node $tag is gone") { !nodeExists(tag) }

    // ---- Keys -----------------------------------------------------------------------------

    /**
     * A key press as a real remote sends it. A non-virtual device id matters: MainActivity treats
     * the virtual keyboard's id (what `KeyEvent(action, code)` uses) as typing and skips the
     * remote key routing.
     */
    protected fun sendKey(code: Int, action: Int, downTime: Long = SystemClock.uptimeMillis()) {
        val now = SystemClock.uptimeMillis()
        val event = KeyEvent(
            downTime, now, action, code, 0, 0, REMOTE_DEVICE_ID, 0, 0, InputDevice.SOURCE_DPAD,
        )
        instrumentation.sendKeySync(event)
    }

    protected fun press(code: Int) {
        awaitWindowFocus()
        val downTime = SystemClock.uptimeMillis()
        sendKey(code, KeyEvent.ACTION_DOWN, downTime)
        sendKey(code, KeyEvent.ACTION_UP, downTime)
    }

    /**
     * Instrumentation.sendKeySync goes to the window that has input focus. Right after a screen
     * change (opening a site, closing the menu) the Activity's window can briefly not have it, and
     * a key sent then is dropped silently, which showed up as a rare timeout waiting for a Back to act.
     */
    protected fun awaitWindowFocus() {
        waitUntil("the Activity window has input focus") {
            var focused = false
            scenario?.onActivity { focused = it.hasWindowFocus() }
            focused
        }
    }

    /**
     * Like [press], but handed straight to the Activity's dispatchKeyEvent, with a real device id.
     *
     * Why: the system rewrites the device id of every injected event (Instrumentation.sendKeySync
     * and UiAutomation.injectInputEvent alike) to the virtual keyboard's (-1), which MainActivity
     * deliberately treats as typing and never routes to the pointer/D-pad logic. A direct call keeps
     * the id and still runs the whole Activity -> KeyRouter -> focused view path.
     */
    protected fun pressRemote(code: Int) {
        val downTime = SystemClock.uptimeMillis()
        scenario!!.onActivity { activity ->
            for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                activity.dispatchKeyEvent(
                    KeyEvent(downTime, SystemClock.uptimeMillis(), action, code, 0, 0, REMOTE_DEVICE_ID, 0, 0, InputDevice.SOURCE_DPAD),
                )
            }
        }
    }

    /**
     * A key held like a real remote: DOWN through the Activity's dispatchKeyEvent with a real device
     * id, held for longer than the long-press time, then UP, and finally waits for [until]. The app's
     * own timer may fire while held; if it doesn't (Compose's test clock can hold back LaunchedEffect
     * delays), the UP's timestamp decides the long press, which the controller handles the same way.
     */
    protected fun holdRemote(code: Int, until: () -> Boolean) {
        val downTime = SystemClock.uptimeMillis()
        dispatchRemote(code, KeyEvent.ACTION_DOWN, downTime)
        awaitMainLooper(InputTuning.LONG_PRESS_MS + 300)
        dispatchRemote(code, KeyEvent.ACTION_UP, downTime)
        waitUntil("hold of key $code took effect") { until() }
    }

    private fun dispatchRemote(code: Int, action: Int, downTime: Long) {
        scenario!!.onActivity { activity ->
            activity.dispatchKeyEvent(
                KeyEvent(downTime, SystemClock.uptimeMillis(), action, code, 0, 0, REMOTE_DEVICE_ID, 0, 0, InputDevice.SOURCE_DPAD),
            )
        }
    }

    /** The id of the page's focused element ("" for none), the way spatial navigation tests read the highlight. */
    protected fun activeId(): String? =
        evalJs("document.activeElement && document.activeElement.id")?.trim('"')

    /** DOWN, wait until [menuStateReached] (the app's own timer fires while held), then UP. */
    protected fun holdBack(menuStateReached: () -> Boolean) {
        val downTime = SystemClock.uptimeMillis()
        sendKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, downTime)
        try {
            waitUntil("hold Back took effect") { menuStateReached() }
        } finally {
            sendKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP, downTime)
        }
    }

    /** Hold Back that is expected to do nothing: held for longer than the long-press threshold. */
    protected fun holdBackExpectingNothing() {
        val downTime = SystemClock.uptimeMillis()
        sendKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, downTime)
        awaitMainLooper(InputTuning.BACK_LONG_PRESS_MS + 400)
        sendKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP, downTime)
    }

    protected fun openMenu() {
        holdBack { nodeExists(UiTags.MENU) }
    }

    protected fun closeMenuWithBack() {
        press(KeyEvent.KEYCODE_BACK)
        awaitNodeGone(UiTags.MENU)
    }

    protected fun activityState(): Activity? {
        var a: Activity? = null
        scenario?.onActivity { a = it }
        return a
    }

    companion object {
        const val ABOUT_BLANK = "about:blank"
        /**
         * A real, non-virtual input device with a D-pad (the emulator's built-in keyboard, a TV's
         * remote). Falls back to 0, which is never the virtual keyboard (-1).
         */
        private val REMOTE_DEVICE_ID: Int = InputDevice.getDeviceIds().firstOrNull { id ->
            id >= 0 && InputDevice.getDevice(id)?.supportsSource(InputDevice.SOURCE_DPAD) == true
        } ?: 0
        private const val POLL_MS = 50L
    }
}
