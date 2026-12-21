package com.umuieme.videowebbrowser

import android.view.KeyEvent
import android.webkit.WebView
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.input.InputTuning
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * D-pad mode on a player the site stretches over the page without real full screen
 * (docs/TESTING.md F.11-F.15): once it plays, the remote controls the video like in full screen,
 * and normal D-pad navigation comes back when the player shrinks.
 */
class PagePlayerKeysTest : BrowserTestHarness() {

    private val up = KeyEvent.KEYCODE_DPAD_UP
    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER

    private fun currentTime(): Double = evalJs("v.currentTime")?.toDouble() ?: Double.NaN

    private fun moves(): Int = evalJs("window.vwbMoves")?.toInt() ?: -1

    private fun startStretchedPlayer() {
        launchOnSite(navigationMode = NavigationMode.DPad)
        loadFixture("page-player")
        val webView: WebView = awaitWebView()
        waitUntil("WebView focused") { var f = false; onMain { f = webView.hasFocus() }; f }
        pressRemote(down)
        waitUntil("the ring is on the play button (was ${activeId()})") { activeId() == "play" }
        // Right after a cold start a tap can land before the page is ready: repeat until it plays.
        repeat(OK_ATTEMPTS) {
            if (evalJs("v.paused") == "false") return@repeat
            pressRemote(ok)
            awaitMainLooper(OK_WAIT_MS)
        }
        waitUntil("the video is playing") { evalJs("v.paused") == "false" }
        assertEquals("not real full screen", "false", evalJs("!!document.fullscreenElement"))
        settle()
    }

    /**
     * The agent reports the video, then the app asks the page whether its player fills it. The
     * app reads the reports in a LaunchedEffect, which only runs when the test syncs Compose, so
     * this waits with [waitUntil] (it syncs on every poll) rather than [awaitMainLooper].
     */
    private fun settle() {
        val end = System.currentTimeMillis() + PAGE_PLAYER_SETTLE_MS
        waitUntil("the app saw the page's player") { System.currentTimeMillis() >= end }
    }

    @Test
    fun stretchedPlayerGetsTheRemoteLikeFullScreen() {
        startStretchedPlayer()
        pressRemote(ok)
        waitUntil("OK paused") { evalJs("v.paused") == "true" }

        // Paused, so only the seek can move the time.
        val start = currentTime()
        pressRemote(right)
        waitUntil("Right seeked about 10 s from $start (is ${currentTime()})") { currentTime() - start >= 9 }

        val before = moves()
        pressRemote(up)
        waitUntil("Up woke the controls (moves $before -> ${moves()})") { moves() > before }
    }

    @Test
    fun shrinkingThePlayerGivesTheRingBack() {
        startStretchedPlayer()
        pressRemote(ok)
        waitUntil("OK paused") { evalJs("v.paused") == "true" }

        // Everything the app had to read so far is read; the player still fills the page.
        settle()
        evalJs("box.classList.remove('big'); true")
        // A paused video reports nothing, so only the app's own periodic re-check can notice.
        // awaitMainLooper doesn't sync Compose, so no stale report can do it instead.
        awaitMainLooper(InputTuning.PAGE_PLAYER_RECHECK_MS * 2 + 500)
        // D-pad navigation again: Right moves the ring instead of seeking the (paused) video.
        val time = currentTime()
        pressRemote(right)
        awaitMainLooper(1_000)
        assertEquals("Right did not seek", time, currentTime(), 0.5)
    }

    @Test
    fun upPutsTheRingOnThePlayersButtons() {
        startStretchedPlayer()
        pressRemote(ok)
        waitUntil("OK paused") { evalJs("v.paused") == "true" }

        pressRemote(up)
        waitUntil("the ring is on the player's first button (on ${activeId()})") { activeId() == "bplay" }
        pressRemote(right)
        waitUntil("Right moved the ring to Subtitles (on ${activeId()})") { activeId() == "bsubs" }
        pressRemote(ok)
        waitUntil("OK pressed Subtitles") { evalJs("window.subsClicks") == "1" }

        // Back hides the ring (its Back step is enabled on recomposition, so sync Compose first);
        // the arrows control the video again.
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_BACK)
        compose.waitForIdle()
        val start = currentTime()
        pressRemote(right)
        waitUntil("Right seeked again after Back (from $start, is ${currentTime()})") { currentTime() - start >= 9 }
    }

    private companion object {
        const val OK_ATTEMPTS = 3
        const val OK_WAIT_MS = 2_000L
        const val PAGE_PLAYER_SETTLE_MS = 2_000L
    }
}
