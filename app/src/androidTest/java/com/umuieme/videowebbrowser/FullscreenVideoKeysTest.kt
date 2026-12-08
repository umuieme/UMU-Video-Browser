package com.umuieme.videowebbrowser

import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.input.InputTuning
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The remote keys on a full-screen video (docs/TESTING.md F.1-F.5, F.14): the arrows and OK must keep
 * controlling the video after the player's controls and the pointer have faded.
 */
class FullscreenVideoKeysTest : BrowserTestHarness() {

    private val up = KeyEvent.KEYCODE_DPAD_UP
    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    private fun launch(mode: NavigationMode) {
        launchOnSite(navigationMode = mode)
        loadFixture("fullscreen-video")
        val webView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }
    }

    private fun awaitFullscreenAndPlaying() {
        waitUntil("the video is full screen") { evalJs("!!document.fullscreenElement") == "true" }
        waitUntil("the video is playing") { evalJs("v.paused") == "false" }
        // The media agent reports the video's state a moment later; the OSD and routing need it.
        awaitMainLooper(1_000)
    }

    /**
     * OK on the full-screen button. In Pointer mode the first OK may only reveal a pointer that
     * hid itself, and right after a cold start a tap can land before the page is ready, so OK is
     * repeated until the page reports full screen.
     */
    private fun pressOkUntilFullscreen() {
        repeat(OK_ATTEMPTS) {
            pressRemote(ok)
            val deadline = System.currentTimeMillis() + OK_WAIT_MS
            waitUntil("the page entered full screen or the wait ran out", OK_WAIT_MS + 2_000) {
                evalJs("!!document.fullscreenElement") == "true" || System.currentTimeMillis() > deadline
            }
            if (evalJs("!!document.fullscreenElement") == "true") return
        }
    }

    private fun enterFullscreenDPad() {
        launch(NavigationMode.DPad)
        pressRemote(down)
        waitUntil("the ring is on the full-screen button (was ${activeId()})") { activeId() == "fs" }
        pressOkUntilFullscreen()
        awaitFullscreenAndPlaying()
    }

    private fun currentTime(): Double = evalJs("v.currentTime")?.toDouble() ?: Double.NaN

    private fun moves(): Int = evalJs("window.vwbMoves")?.toInt() ?: -1

    private fun awaitSeek(from: Double, delta: Double) {
        waitUntil("currentTime moved by about $delta from $from (is ${currentTime()})") {
            val diff = currentTime() - from
            if (delta > 0) diff >= delta - 2 else diff <= delta + 2
        }
    }

    private fun awaitPaused(paused: Boolean) =
        waitUntil("paused == $paused") { evalJs("v.paused") == paused.toString() }

    @Test
    fun okAndPlayPauseToggleAndArrowsSeekInDPadFullScreen() {
        enterFullscreenDPad()
        val start = currentTime()
        pressRemote(right)
        awaitSeek(start, 10.0)
        pressRemote(right)
        awaitSeek(start, 20.0)
        assertTrue(currentTime() >= 19)
        val afterTwo = currentTime()
        pressRemote(left)
        awaitSeek(afterTwo, -10.0)

        pressRemote(ok)
        awaitPaused(true)
        pressRemote(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        awaitPaused(false)
        press(KeyEvent.KEYCODE_BACK)
    }

    @Test
    fun upAndDownWakeTheControlsAndKeepVideoControl() {
        enterFullscreenDPad()
        val before = moves()
        pressRemote(up)
        waitUntil("Up woke the controls (moves $before -> ${moves()})") { moves() > before }

        val time = currentTime()
        pressRemote(right)
        awaitSeek(time, 10.0)

        // Past the pointer window, Down only wakes the controls again.
        awaitMainLooper(InputTuning.WAKE_POINTER_WINDOW_MS + 300)
        val afterUp = moves()
        pressRemote(down)
        waitUntil("Down woke the controls (moves $afterUp -> ${moves()})") { moves() > afterUp }
        val afterDown = currentTime()
        pressRemote(left)
        awaitSeek(afterDown, -10.0)
        press(KeyEvent.KEYCODE_BACK)
    }

    @Test
    fun secondUpWhileTheControlsShowBringsThePointer() {
        enterFullscreenDPad()
        pressRemote(up)
        pressRemote(up) // within the window: the pointer appears over the video
        waitUntil("the full-screen view has the focus") { fullscreenView() != null }
        val view = fullscreenView()!!
        // The Back step that hides the pointer is enabled on recomposition; sync Compose first.
        compose.waitForIdle()
        // The first Back only hides the pointer; the video stays full screen.
        press(KeyEvent.KEYCODE_BACK)
        awaitMainLooper(500)
        assertTrue("the first Back hid the pointer, not full screen", view.parent != null)
        // Video control again: OK pauses.
        pressRemote(ok)
        awaitPaused(true)
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BACK)
        waitUntil("the second Back left full screen") { view.parent == null }
    }

    @Test
    fun videoControlStillWorksAfterTheControlsHide() {
        enterFullscreenDPad()
        pressRemote(up)
        awaitMainLooper(InputTuning.IDLE_HIDE_MS + InputTuning.FADE_OUT_MS + 500)
        val time = currentTime()
        pressRemote(right)
        awaitSeek(time, 10.0)
        pressRemote(ok)
        awaitPaused(true)
        press(KeyEvent.KEYCODE_BACK)
    }

    @Test
    fun pointerFadingOutReturnsToVideoControl() {
        launch(NavigationMode.Pointer)
        pressOkUntilFullscreen() // the pointer starts at the centre, on the full-screen button
        awaitFullscreenAndPlaying()

        pressRemote(up) // the pointer appears over the video
        // The pointer's idle-hide is a LaunchedEffect delay on Compose's test clock, which doesn't
        // follow real time, so the clock is advanced explicitly.
        compose.mainClock.advanceTimeBy(InputTuning.IDLE_HIDE_MS + InputTuning.FADE_OUT_MS + 500)
        compose.waitForIdle()

        // Arrows now control the video. OK first, so the seek isn't mixed up with playback.
        pressRemote(ok)
        awaitPaused(true)
        val time = currentTime()
        pressRemote(right)
        awaitSeek(time, 10.0)

        // Full screen shows WebView's custom view and gives it the key focus. One Back must detach it.
        // (The page's own fullscreenElement lags behind on the emulator, so it isn't used here.)
        waitUntil("the full-screen view has the focus") { fullscreenView() != null }
        val view = fullscreenView()!!
        press(KeyEvent.KEYCODE_BACK)
        waitUntil("one Back left full screen") { view.parent == null }
    }

    /** The focused view while it is not the WebView itself: the custom view WebView handed over for full screen. */
    private fun fullscreenView(): View? {
        var focused: View? = null
        scenario!!.onActivity { focused = it.currentFocus }
        return focused?.takeIf { it !is WebView }
    }

    private companion object {
        const val OK_ATTEMPTS = 3
        const val OK_WAIT_MS = 2_000L
    }
}
