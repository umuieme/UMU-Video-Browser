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
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.settingsDataStore
import com.umuieme.videowebbrowser.input.InputTuning
import com.umuieme.videowebbrowser.ui.UiTags
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule

/**
 * Shared setup for the UI tests.
 *
 * - Starts every test from clean settings (the DataStore is cleared, not the process, so the
 *   instrumentation survives) and launches [MainActivity] itself, so a test can seed settings first.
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

    protected var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun clearSettings() {
        runBlocking { targetContext.settingsDataStore.edit { it.clear() } }
    }

    @After
    fun closeActivity() {
        scenario?.close()
        scenario = null
    }

    /** Saves [homeUrl] (null = first run, setup screen) and launches the Activity. */
    protected fun launch(homeUrl: String? = ABOUT_BLANK) {
        if (homeUrl != null) runBlocking { repository.saveHomeUrl(homeUrl) }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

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
            webView.loadDataWithBaseURL("https://fixture.test/$name.html", html, "text/html", "utf-8", null)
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
        val downTime = SystemClock.uptimeMillis()
        sendKey(code, KeyEvent.ACTION_DOWN, downTime)
        sendKey(code, KeyEvent.ACTION_UP, downTime)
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
