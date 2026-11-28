package com.umuieme.videowebbrowser.browser.back

import androidx.activity.OnBackPressedCallback

/**
 * One step of the Back chain that applies only in a known state (scroll mode, pointer over a
 * full-screen video, full screen). Starts disabled; the owner keeps [isEnabled] equal to
 * "this step applies right now".
 *
 * How OnBackPressedDispatcher picks a callback: it keeps callbacks in the order they were added
 * and, on Back, calls only the **most recently added callback that is enabled**. There are no
 * priorities and a callback can't pass the press on, so the chain's order is the order of
 * `addCallback` calls, and a step must be disabled whenever it doesn't apply.
 *
 * The full chain while a site is shown, highest priority first:
 * - dialogs (LeaveSiteDialog), the menu and the Settings overlay - their own BackHandlers, added
 *   later than everything below, so they sit on top while shown
 * 1. exit scroll mode                       - BackStepCallback, added last by RemoteInputLayer
 * 2. pointer over full-screen video → video - BackStepCallback
 * 3. exit full screen                       - BackStepCallback, added first by RemoteInputLayer
 * 4–6. close site popup / history / Home    - [PageBackCallback], added by BrowserScreen before
 *    the WebView host, so everything above is newer than it
 * - Navigation 3's NavDisplay handler (pops the route) - registered when the app starts, so it is
 *   the oldest and never sees a press the page chain wants
 *
 * Other screens: Home has a BackHandler for double-press exit, the Settings route and the site
 * editor are popped by NavDisplay, onboarding steps go back with a BackHandler.
 */
class BackStepCallback(private val onBack: () -> Unit) : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() = onBack()
}
