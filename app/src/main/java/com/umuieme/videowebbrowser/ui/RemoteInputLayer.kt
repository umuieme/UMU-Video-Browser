package com.umuieme.videowebbrowser.ui

import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.webkit.WebView
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.umuieme.videowebbrowser.BuildConfig
import com.umuieme.videowebbrowser.browser.FullscreenVideoState
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.browser.back.BackStepCallback
import com.umuieme.videowebbrowser.browser.media.MediaController
import com.umuieme.videowebbrowser.browser.media.MediaRoute
import com.umuieme.videowebbrowser.browser.media.MediaRouter
import com.umuieme.videowebbrowser.browser.media.NativeMediaKeyFallback
import com.umuieme.videowebbrowser.browser.media.VideoState
import com.umuieme.videowebbrowser.browser.scroll.ScrollTarget
import com.umuieme.videowebbrowser.browser.spatial.SpatialNavDriver
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.input.Direction
import com.umuieme.videowebbrowser.input.Edge
import com.umuieme.videowebbrowser.input.InputCommand
import com.umuieme.videowebbrowser.input.InputInjector
import com.umuieme.videowebbrowser.input.InputMode
import com.umuieme.videowebbrowser.input.InputTuning
import com.umuieme.videowebbrowser.input.KeyHandler
import com.umuieme.videowebbrowser.input.KeyMap
import com.umuieme.videowebbrowser.input.KeyRouter
import com.umuieme.videowebbrowser.input.MediaAction
import com.umuieme.videowebbrowser.input.PointerBounds
import com.umuieme.videowebbrowser.input.PointerMotion
import com.umuieme.videowebbrowser.input.PointerPhysics
import com.umuieme.videowebbrowser.input.RemoteInputController
import com.umuieme.videowebbrowser.input.ScrollPhysics
import com.umuieme.videowebbrowser.input.Vec2
import com.umuieme.videowebbrowser.input.isFullscreen
import com.umuieme.videowebbrowser.ui.pointer.PointerOverlay
import com.umuieme.videowebbrowser.ui.pointer.PointerState
import com.umuieme.videowebbrowser.ui.video.OsdState
import com.umuieme.videowebbrowser.ui.video.OsdEvent
import com.umuieme.videowebbrowser.ui.video.osdEventFor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

private const val SCROLL_TAG = "VWB-Scroll"

/** How long after waking a player's controls the page is asked for their buttons (they fade in). */
private const val PLAYER_RING_DELAY_MS = 250L

/** How often the page is asked for the player's buttons after one wake before giving up. */
private const val PLAYER_RING_ATTEMPTS = 2

/** While the ring is on a player's buttons: how often the player is kept awake. */
private const val PLAYER_RING_KEEP_AWAKE_MS = 1_000L

/**
 * Input facts that must outlive [RemoteInputLayer], which leaves composition while the menu, the
 * ask dialog or the error panel shows. Remember one per WebView.
 */
class RemoteInputMemory {
    /**
     * The document (MediaController.documents) in which Back left a page-filling player, or
     * null. A rebuilt layer starts with the player dismissed only on that same document.
     */
    var pagePlayerDismissedIn: Int? = null
}

/**
 * Remote control for the browser screen while the page is shown: takes keys from [keyRouter],
 * runs the input state machine, moves and draws the pointer (Pointer mode) or drives the
 * highlight ring (D-pad mode, see [SpatialNavDriver]), injects clicks/hover/scrolling, sends
 * media commands, and owns the mode-specific steps of the Back chain.
 *
 * The injection target is the full-screen video view while one is showing, otherwise
 * [webView]. Leaving composition unregisters the key handler and the Back callbacks, so other
 * screens keep normal focus navigation.
 *
 * @param dpadMode true for D-pad navigation, false for the pointer; follows the site's mode.
 * @param onNavigationModeChange the user switched mode with the remote (hold OK in D-pad mode);
 *   the caller stores it for the site.
 */
@Composable
fun RemoteInputLayer(
    webView: WebView,
    fullscreen: FullscreenVideoState,
    mediaController: MediaController,
    osd: OsdState,
    state: PointerState,
    keyRouter: KeyRouter,
    pageScripts: PageScripts,
    memory: RemoteInputMemory,
    dpadMode: Boolean,
    onNavigationModeChange: (NavigationMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    // Read through the State, so the long-lived session always calls the latest callback.
    val currentOnNavigationModeChange by rememberUpdatedState(onNavigationModeChange)
    val session = remember(state, mediaController) {
        val dismissed = memory.pagePlayerDismissedIn == mediaController.documents.value
        InputSession(
            state, RemoteInputController(pagePlayerDismissed = dismissed), InputInjector(), mediaController, osd,
            fullscreen, scope, webView, pageScripts, memory, onNavigationModeChange = { currentOnNavigationModeChange(it) },
        )
    }
    val fullscreenView = fullscreen.current?.view
    session.injector.target = fullscreenView ?: webView
    // Density only changes with display settings; refresh it on recomposition.
    session.density = LocalDensity.current.density

    // Register for keys while shown; unregister (and drop anything held) when we leave.
    DisposableEffect(keyRouter, session) {
        keyRouter.register(session)
        onDispose {
            keyRouter.unregister(session)
            session.resetInput()
            session.spatial.release()
            session.stopPagePlayerChecks()
            session.stopPlayerRingTimer()
            session.injector.release()
        }
    }

    // D-pad mode follows the setting (also applies the saved value when this layer first appears).
    LaunchedEffect(dpadMode, session) { session.setDPadMode(dpadMode) }

    // Input mode follows full screen: entering switches to video control, leaving (by any
    // path: Back, the player's button, page navigation) returns to the base mode (pointer or D-pad).
    val isFullscreen = fullscreenView != null

    // A new page document has no ring and no player yet, so D-pad mode is no longer on a player.
    LaunchedEffect(session) {
        mediaController.documents.drop(1).collect { session.onNewDocument() }
    }
    // D-pad mode: a playing video whose player fills the page gets the remote, like full screen.
    // The agent reports at least once a second while a video plays, and on layout changes.
    LaunchedEffect(session) {
        mediaController.activeVideo.collect { session.onActiveVideo(it) }
    }
    LaunchedEffect(isFullscreen, session) { session.onFullscreenChanged(isFullscreen) }

    // Back chain steps 1–3 (see BackStepCallback for how the dispatcher orders them). Added in
    // one effect, lowest priority first, so they are always (re-)added together and keep their
    // order even when this layer leaves and re-enters composition. All of them are added after
    // MainActivity's PageBackCallback, so each one, while enabled, wins over popup/history/exit.
    // Tied to the lifecycle like PageBackCallback: the dispatcher removes lifecycle-bound callbacks
    // on stop and re-adds them on start, in registration order. Unbound, these would stay put
    // while PageBackCallback came back on top of them after the app returned from the background.
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val backLifecycleOwner = LocalLifecycleOwner.current
    val exitFullscreenBack = remember(session) { BackStepCallback(session::onExitFullscreenBack) }
    val fullscreenPointerBack = remember(session) { BackStepCallback(session::onFullscreenPointerBack) }
    val exitScrollBack = remember(session) { BackStepCallback(session::onExitScrollBack) }
    DisposableEffect(dispatcher, backLifecycleOwner, session) {
        dispatcher?.addCallback(backLifecycleOwner, exitFullscreenBack) // 3
        dispatcher?.addCallback(backLifecycleOwner, fullscreenPointerBack) // 2
        dispatcher?.addCallback(backLifecycleOwner, exitScrollBack) // 1
        onDispose {
            exitScrollBack.remove()
            fullscreenPointerBack.remove()
            exitFullscreenBack.remove()
        }
    }
    // Each step enabled exactly when it applies. session.mode is Compose state, so a mode change
    // recomposes this function and SideEffect runs again with the new values.
    val mode = session.mode
    SideEffect {
        exitScrollBack.isEnabled = mode == InputMode.Scroll
        fullscreenPointerBack.isEnabled = mode == InputMode.FullscreenPointer || mode == InputMode.PlayerRing
        // Also leaves a page-filling player (D-pad mode), which has no real full screen to exit.
        exitFullscreenBack.isEnabled = isFullscreen || session.pagePlayer
    }

    // A key held while the app goes to the background never sends its UP to us.
    // Forget held keys on pause so the pointer can't keep drifting when we come back.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, session) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) session.resetInput()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Frame loop: runs only while an arrow is held (pointer movement, edge scrolling and scroll
    // mode all use it). withFrameNanos suspends until the next display frame and hands us its
    // timestamp, so motion is synced to vsync and uses the real time between frames. When
    // `moving` turns false, the effect is cancelled.
    val moving = state.held.isNotEmpty()
    LaunchedEffect(moving, session) {
        if (!moving) return@LaunchedEffect
        var lastFrameNanos = withFrameNanos { it }
        while (isActive) {
            withFrameNanos { now ->
                session.onFrame(dtSec = (now - lastFrameNanos) / 1_000_000_000f)
                lastFrameNanos = now
            }
        }
    }

    // Timer for the controller's deadlines (OK long press, held-seek steps). The controller is
    // pure and has no timers, so we wake it at its deadline; it then reports the next one.
    LaunchedEffect(session.deadline, session) {
        val deadline = session.deadline ?: return@LaunchedEffect
        delay((deadline - SystemClock.uptimeMillis()).coerceAtLeast(0L).milliseconds)
        session.tick()
    }

    // Auto-hide: restarts on every activity; never hides while moving or in scroll mode.
    // `visible` is checked inside rather than used as a key: this effect sets it to false itself,
    // and a key change would cancel the effect in the middle of its own fade-out.
    LaunchedEffect(state.activityCount, moving, state.scrollMode, session) {
        if (moving || state.scrollMode || !state.visible) return@LaunchedEffect
        delay(InputTuning.IDLE_HIDE_MS.milliseconds)
        state.visible = false
        session.onPointerFaded()
        state.alpha.animateTo(0f, tween(InputTuning.FADE_OUT_MS))
    }

    PointerOverlay(
        state = state,
        modifier = modifier.onSizeChanged { size ->
            // The overlay fills the same Box as the WebView, so its size is the WebView's size.
            state.updateBounds(size.width / session.density, size.height / session.density)
        },
    )
}

/**
 * Glue between key events, the pure controller/physics and the Android-facing injector,
 * page scripts and media router. Remembered once per [PointerState]; all methods run on the
 * main thread.
 */
private class InputSession(
    private val state: PointerState,
    private val controller: RemoteInputController,
    val injector: InputInjector,
    private val media: MediaController,
    private val osd: OsdState,
    private val fullscreen: FullscreenVideoState,
    private val scope: CoroutineScope,
    private val webView: WebView,
    private val scripts: PageScripts,
    private val memory: RemoteInputMemory,
    private val onNavigationModeChange: (NavigationMode) -> Unit,
) : KeyHandler {

    var density = 1f

    /** D-pad mode's page side: the highlight ring, its moves and taps. */
    val spatial = SpatialNavDriver(webView, injector, scripts, scope)

    private val router = MediaRouter(media, NativeMediaKeyFallback { injector.target })

    /**
     * Media keys whose DOWN we let through to the WebView (no video known while browsing).
     * Their repeats and UP must go the same way, or the page sees a DOWN without an UP.
     */
    private val passedThrough = HashSet<Int>()

    /**
     * True from hold OK in D-pad mode until the pointer has been put at the highlighted item.
     * The controller emits [InputCommand.PointerModeChosen] and then [InputCommand.ModeChanged]
     * (Pointer); the second one must not reveal the pointer at its old spot before the ring's
     * centre arrives from the page.
     */
    private var awaitingRingCentre = false

    /** Mirrors controller.nextDeadlineMs as Compose state so the timer effect restarts on change. */
    var deadline by mutableStateOf<Long?>(null)
        private set

    /** Mirrors controller.mode as Compose state; drives which Back steps are enabled. */
    var mode by mutableStateOf(controller.mode)
        private set

    /** Mirrors controller.isPagePlayer as Compose state; enables Back step 3 for it. */
    var pagePlayer by mutableStateOf(false)
        private set

    // --- Scroll gesture state (scroll mode) ---

    /** Bumped per gesture; a locator answer for an older gesture is ignored. */
    private var gestureId = 0

    /** True while scroll-locator.js hasn't answered for the current gesture. */
    private var locating = false

    /** The gesture's locked target, in dp; null until located. */
    private var scrollTargetDp: Vec2? = null

    /** Scroll amount (px) produced while still locating; sent as soon as the target is known. */
    private var pendingDx = 0f
    private var pendingDy = 0f

    /** Per-axis hold times: scroll mode, and the pointer pushing against an edge. */
    private var vHold = 0f
    private var hHold = 0f
    private var vEdgeHold = 0f
    private var hEdgeHold = 0f

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val key = KeyMap.fromKeyCode(event.keyCode) ?: return false
        if (event.keyCode in passedThrough) {
            if (event.action == KeyEvent.ACTION_UP) passedThrough.remove(event.keyCode)
            return false
        }
        val result = when (event.action) {
            KeyEvent.ACTION_DOWN -> controller.onKeyDown(key, event.eventTime, isRepeat = event.repeatCount > 0)
            KeyEvent.ACTION_UP -> controller.onKeyUp(key, event.eventTime)
            else -> return false
        }
        val passThrough = apply(result.commands)
        if (event.action == KeyEvent.ACTION_UP) retryDeferredPagePlayerCheck()
        if (passThrough) {
            passedThrough += event.keyCode
            return false
        }
        return result.consumed
    }

    fun tick() {
        apply(controller.onTick(SystemClock.uptimeMillis()))
    }

    fun resetInput() {
        apply(controller.reset())
        passedThrough.clear()
    }

    fun setDPadMode(enabled: Boolean) {
        apply(controller.setDPadMode(enabled))
        // Also when nothing changed here: this layer is created anew after the menu, and a ring
        // left on the page by the D-pad mode the site just left must go.
        if (!enabled) spatial.clear()
    }

    fun onFullscreenChanged(showing: Boolean) {
        apply(if (showing) controller.enterFullscreen() else controller.exitFullscreen())
    }

    // --- Page-filling player (D-pad mode) ---

    /**
     * True once a video has played in this document. Before that a page-filling player keeps
     * normal D-pad navigation, so OK still taps the site's own play button: a native tap is the
     * user gesture that starts playback with sound.
     */
    private var videoPlayedHere = false

    /**
     * Since when a dismissed page player has been answering "not filling", or null. Once that
     * lasts [InputTuning.PAGE_PLAYER_SHRUNK_MS], it may take the remote again.
     */
    private var notFillingSinceMs: Long? = null

    /**
     * A page-player answer came while a key was held and was dropped (see [checkPagePlayer]). It is
     * asked again once every key is up: a paused video sends no reports, so nothing else might.
     */
    private var pagePlayerCheckDeferred = false

    private fun retryDeferredPagePlayerCheck() {
        if (!pagePlayerCheckDeferred || controller.isKeyHeld) return
        pagePlayerCheckDeferred = false
        checkPagePlayer()
    }

    fun onNewDocument() {
        pagePlayerCheckDeferred = false
        spatial.onNewDocument()
        videoPlayedHere = false
        allowPagePlayer()
        apply(controller.exitPagePlayer())
    }

    /** The page or player changed: the user's Back on the old player no longer applies. */
    private fun allowPagePlayer() {
        controller.allowPagePlayer()
        notFillingSinceMs = null
    }

    /**
     * The active video changed (or reported its time). In D-pad mode, once it has played, ask
     * the page whether its player fills the page, and enter or leave page-player video control.
     */
    fun onActiveVideo(video: VideoState?) {
        if (video == null) {
            allowPagePlayer()
            apply(controller.exitPagePlayer())
            return
        }
        if (video.playing) videoPlayedHere = true
        if (!videoPlayedHere) return
        if (controller.mode != InputMode.DPad && !controller.isPagePlayer) return
        checkPagePlayer()
    }

    private fun checkPagePlayer() {
        spatial.probePagePlayer { filling ->
            // Switching modes mid-press would lose the press (an OK meant to pause, a hold OK, a
            // held seek). Asked again when the keys are up (retryDeferredPagePlayerCheck).
            if (controller.isKeyHeld) {
                pagePlayerCheckDeferred = true
                return@probePagePlayer
            }
            if (!filling) {
                // Shrunk or gone for a while (not just a layout blip): Back's "leave the player"
                // no longer applies to it.
                if (controller.pagePlayerDismissed) {
                    val now = SystemClock.uptimeMillis()
                    val since = notFillingSinceMs ?: now.also { notFillingSinceMs = it }
                    if (now - since >= InputTuning.PAGE_PLAYER_SHRUNK_MS) allowPagePlayer()
                }
                apply(controller.exitPagePlayer())
                return@probePagePlayer
            }
            notFillingSinceMs = null
            // Re-checked after the answer: the mode may have changed while the page answered.
            if (controller.isPagePlayer || controller.pagePlayerDismissed || controller.mode != InputMode.DPad) {
                return@probePagePlayer
            }
            apply(controller.enterPagePlayer())
            // The ring sat on the play button or a control that has since faded; it means nothing now.
            spatial.clear()
        }
    }

    /**
     * While a page-filling player has the remote, it is re-checked every
     * [InputTuning.PAGE_PLAYER_RECHECK_MS]: a paused video sends no reports, and the site can
     * shrink or hide its player at any time. A main-thread Handler post, not a coroutine, so it
     * runs on real time (also under the Compose test clock) and stops by itself on exit.
     */
    private val pagePlayerRecheck = object : Runnable {
        override fun run() {
            if (!controller.isPagePlayer) return
            checkPagePlayer()
            webView.postDelayed(this, InputTuning.PAGE_PLAYER_RECHECK_MS)
        }
    }

    private var pagePlayerChecking = false

    private fun updatePagePlayerChecks() {
        if (controller.isPagePlayer == pagePlayerChecking) return
        pagePlayerChecking = controller.isPagePlayer
        if (pagePlayerChecking) {
            webView.postDelayed(pagePlayerRecheck, InputTuning.PAGE_PLAYER_RECHECK_MS)
        } else {
            webView.removeCallbacks(pagePlayerRecheck)
        }
    }

    /** Leaving composition: no more checks (the WebView may be destroyed next). */
    fun stopPagePlayerChecks() {
        pagePlayerChecking = false
        webView.removeCallbacks(pagePlayerRecheck)
    }

    // --- Back chain steps 1–3 ---

    fun onExitScrollBack() {
        apply(controller.exitScroll())
    }

    fun onFullscreenPointerBack() {
        apply(controller.fullscreenPointerBack())
    }

    /**
     * Real full screen: exiting triggers onFullscreenChanged(false) on the next composition, back
     * to the base mode (pointer or D-pad). A page-filling player: back to D-pad navigation on the
     * page, and the player doesn't take the remote again until the page or player changes.
     */
    fun onExitFullscreenBack() {
        if (controller.isPagePlayer) {
            apply(controller.dismissPagePlayer())
        } else {
            fullscreen.exitByUser()
        }
    }

    // --- Frames ---

    fun onFrame(dtSec: Float) {
        val bounds = state.bounds ?: return
        if (controller.mode == InputMode.Scroll) {
            scrollFrame(dtSec, bounds)
            return
        }
        val step = PointerPhysics.step(PointerMotion(state.position, state.holdSec), state.held, dtSec, bounds)
        val moved = step.motion.position != state.position
        state.position = step.motion.position
        state.holdSec = step.motion.holdSec
        if (moved) hoverAtPointer(force = false)
        // Edge scrolling only on the page; over a full-screen video there is nothing to scroll.
        if (controller.mode == InputMode.Pointer && step.edgesPushed.isNotEmpty()) {
            edgeScroll(step.edgesPushed, dtSec, bounds)
        } else {
            vEdgeHold = 0f
            hEdgeHold = 0f
        }
    }

    /** Scroll mode, arrows held: continuous scrolling at the gesture's locked target. */
    private fun scrollFrame(dtSec: Float, bounds: PointerBounds) {
        val held = state.held
        val v = ScrollPhysics.stepAxis(vHold, ScrollPhysics.sign(held, Direction.Up, Direction.Down), dtSec, bounds.height * density)
        val h = ScrollPhysics.stepAxis(hHold, ScrollPhysics.sign(held, Direction.Left, Direction.Right), dtSec, bounds.width * density)
        vHold = v.holdSec
        hHold = h.holdSec
        sendScroll(vertical = v.distancePx, horizontal = h.distancePx)
    }

    /**
     * Pointer mode, pushed against [edges]: scroll at the pointer in that direction. No locator:
     * the wheel event lands on whatever is under the pointer and chains up to the page.
     */
    private fun edgeScroll(edges: Set<Edge>, dtSec: Float, bounds: PointerBounds) {
        val vSign = (if (Edge.Bottom in edges) 1 else 0) - (if (Edge.Top in edges) 1 else 0)
        val hSign = (if (Edge.Right in edges) 1 else 0) - (if (Edge.Left in edges) 1 else 0)
        val v = ScrollPhysics.stepAxis(vEdgeHold, vSign, dtSec, bounds.height * density, ScrollPhysics::edgeSpeed)
        val h = ScrollPhysics.stepAxis(hEdgeHold, hSign, dtSec, bounds.width * density, ScrollPhysics::edgeSpeed)
        vEdgeHold = v.holdSec
        hEdgeHold = h.holdSec
        val p = state.position
        injector.scroll(p.x * density, p.y * density, vertical = v.distancePx, horizontal = h.distancePx)
    }

    // --- Commands ---

    /** Runs [commands]; returns true if a media command should pass through to the WebView. */
    private fun apply(commands: List<InputCommand>): Boolean {
        var passThrough = false
        for (command in commands) {
            when (command) {
                is InputCommand.DirectionsChanged -> onDirectionsChanged(command)
                InputCommand.Click -> onClick()
                is InputCommand.ModeChanged -> onModeChanged(command.mode)
                is InputCommand.SpatialMove -> onSpatialMove(command.direction, command.isRepeat)
                InputCommand.SpatialActivate -> onSpatialActivate()
                InputCommand.PointerModeChosen -> onPointerModeChosen()
                // Hold OK in scroll mode: back to D-pad, remembered for the site. The ModeChanged that
                // follows hides the pointer and starts the ring from where the pointer was.
                InputCommand.DPadModeChosen -> onNavigationModeChange(NavigationMode.DPad)
                is InputCommand.ScrollGestureStarted -> startScrollGesture(command.held)
                is InputCommand.Media -> if (!onMedia(command.action)) passThrough = true
                is InputCommand.PointerVisibility -> if (command.visible) showPointerOverVideo() else hidePointer()
                InputCommand.WakeControls -> {
                    wakeVideoControls()
                    // Only D-pad base mode wakes (see the controller), so try the ring on the buttons.
                    tryPlayerRing(attemptsLeft = PLAYER_RING_ATTEMPTS)
                }
            }
        }
        val previousMode = mode
        deadline = controller.nextDeadlineMs
        mode = controller.mode
        pagePlayer = controller.isPagePlayer
        memory.pagePlayerDismissedIn = if (controller.pagePlayerDismissed) media.documents.value else null
        updatePagePlayerChecks()
        if (previousMode == InputMode.PlayerRing && mode != InputMode.PlayerRing) leavePlayerRing()
        // Kept in sync on every path (also when full screen starts while scrolling).
        state.scrollMode = controller.mode == InputMode.Scroll
        if (controller.mode != InputMode.Scroll) abandonScrollGesture()
        if (controller.mode == InputMode.DPad && state.visible) hidePointer()
        return passThrough
    }

    /** The D-pad hides the pointer (the ring is its cursor); the other modes show it. */
    private fun onModeChanged(mode: InputMode) {
        if (mode != InputMode.DPad) {
            if (!awaitingRingCentre) reveal()
            return
        }
        // The first ring press starts from where the pointer was, if it was ever used; a pointer
        // still resting at its initial screen centre says nothing, so the driver keeps top-left.
        state.bounds?.takeIf { state.activityCount > 0 }?.let { bounds ->
            if (bounds.width > 0f && bounds.height > 0f) {
                spatial.setAnchor(state.position.x / bounds.width, state.position.y / bounds.height)
            }
        }
    }

    /**
     * Hold OK in D-pad mode: the pointer takes over at the highlighted item (if one is visible),
     * the ring goes, and the site remembers the pointer.
     */
    private fun onPointerModeChosen() {
        awaitingRingCentre = true
        spatial.currentCentre { centre ->
            val bounds = state.bounds
            if (centre != null && bounds != null) {
                state.position = Vec2(centre.fx * bounds.width, centre.fy * bounds.height)
            }
            awaitingRingCentre = false
            reveal()
        }
        // A page script that never answers must not leave the pointer hidden.
        scope.launch {
            delay(InputTuning.SPATIAL_SCRIPT_TIMEOUT_MS.milliseconds)
            if (awaitingRingCentre) {
                awaitingRingCentre = false
                reveal()
            }
        }
        spatial.clear()
        onNavigationModeChange(NavigationMode.Pointer)
    }

    // --- D-pad mode on a player ---

    /**
     * True when the ring is on a large video or iframe player (a player page, a big inline player)
     * and the media agent knows a video. The player's own buttons can't be highlighted (they live
     * inside a cross-origin iframe), so OK and Left/Right control the video directly, like in
     * full screen. Before the video is known (it hasn't started yet), OK still taps the player's
     * centre, which is the user gesture that starts it.
     */
    private val controlsPlayer: Boolean
        get() = spatial.onPlayer && media.activeVideo.value != null

    /** When the last seek from a held Left/Right on a player was sent; repeats are paced like full screen. */
    private var lastPlayerSeekMs = 0L

    private fun onSpatialMove(direction: Direction, isRepeat: Boolean) {
        if (controller.mode == InputMode.PlayerRing) {
            onPlayerRingActivity()
            spatial.move(direction, isRepeat)
            return
        }
        if (direction == Direction.Up || direction == Direction.Down) wakePlayerControls(isRepeat)
        val seekSign = when (direction) {
            Direction.Left -> -1
            Direction.Right -> 1
            else -> 0
        }
        if (seekSign == 0 || !controlsPlayer) {
            spatial.move(direction, isRepeat)
            return
        }
        val now = SystemClock.uptimeMillis()
        if (isRepeat && now - lastPlayerSeekMs < InputTuning.SEEK_REPEAT_INTERVAL_MS) return
        lastPlayerSeekMs = now
        onMedia(MediaAction.SeekBy(seekSign * InputTuning.SEEK_STEP_SEC))
    }

    /**
     * Up/Down with the ring on a playing player: show the player's controls and the OSD. The ring
     * then still moves if there is something above or below.
     */
    private fun wakePlayerControls(isRepeat: Boolean) {
        val centre = spatial.playerCentre
        if (isRepeat || !controlsPlayer || centre == null) return
        injector.wakeHover(centre.fx * webView.width, centre.fy * webView.height)
        showStatusOsd()
    }

    private fun onSpatialActivate() {
        if (controller.mode == InputMode.PlayerRing) {
            onPlayerRingActivity()
            spatial.activate()
            return
        }
        if (controlsPlayer) onMedia(MediaAction.TogglePlay) else spatial.activate()
    }

    /** Returns false when nothing handled the action (the key should pass through). */
    private fun onMedia(action: MediaAction): Boolean {
        val playingBefore = media.activeVideo.value?.playing
        // A page-filling player isn't full screen for routing: native keys would go to the page.
        val route = router.perform(action, fullscreen = controller.mode.isFullscreen && !controller.isPagePlayer)
        if (route == MediaRoute.PassThrough) return false
        osd.show(osdEventFor(action, if (route == MediaRoute.Agent) playingBefore else null))
        return true
    }

    private fun onDirectionsChanged(command: InputCommand.DirectionsChanged) {
        val previous = state.held
        val wasIdle = previous.isEmpty()
        state.held = command.held
        if (command.held.isEmpty()) {
            state.holdSec = 0f
            vHold = 0f
            hHold = 0f
            vEdgeHold = 0f
            hEdgeHold = 0f
            // Always tell the page the final resting position, even if throttling skipped it.
            if (controller.mode != InputMode.Scroll) hoverAtPointer(force = true)
            state.markActivity()
            return
        }
        reveal()
        val bounds = state.bounds ?: return
        if (controller.mode == InputMode.Scroll) {
            // Each newly pressed arrow scrolls one fixed step right away; holding adds the
            // continuous scroll from the frame loop after the hold delay.
            for (direction in command.held - previous) scrollTap(direction, bounds)
            return
        }
        if (wasIdle) {
            // Immediate small step: a quick tap moves only this far (fine positioning).
            val nudge = PointerPhysics.nudge(state.position, command.held, bounds)
            state.position = nudge.motion.position
            state.holdSec = 0f
            hoverAtPointer(force = true)
        }
    }

    private fun scrollTap(direction: Direction, bounds: PointerBounds) {
        val vStep = ScrollPhysics.tapStepPx(bounds.height * density)
        val hStep = ScrollPhysics.tapStepPx(bounds.width * density)
        when (direction) {
            Direction.Up -> { vHold = 0f; sendScroll(vertical = -vStep, horizontal = 0f) }
            Direction.Down -> { vHold = 0f; sendScroll(vertical = vStep, horizontal = 0f) }
            Direction.Left -> { hHold = 0f; sendScroll(vertical = 0f, horizontal = -hStep) }
            Direction.Right -> { hHold = 0f; sendScroll(vertical = 0f, horizontal = hStep) }
        }
    }

    // --- Scroll target (scroll-locator.js), located once per gesture ---

    /**
     * First arrow of a gesture: ask the page where to scroll. Until it answers (normally within a
     * frame or two), scroll amounts are collected instead of sent, so the first tap already lands
     * on the right element (e.g. a dialog rather than the page behind it). If it doesn't answer
     * within [InputTuning.SCROLL_LOCATOR_TIMEOUT_MS], the pointer position is used.
     */
    private fun startScrollGesture(held: Set<Direction>) {
        // A previous gesture still waiting (very fast re-press): deliver its amount at the pointer.
        finishLocating(null)
        val id = ++gestureId
        locating = true
        scrollTargetDp = null
        pendingDx = 0f
        pendingDy = 0f
        val bounds = state.bounds
        if (bounds == null || bounds.width <= 0f || bounds.height <= 0f) {
            finishLocating(null)
            return
        }
        val script = scripts.scrollLocator(
            fx = state.position.x / bounds.width,
            fy = state.position.y / bounds.height,
            dx = ScrollPhysics.sign(held, Direction.Left, Direction.Right),
            dy = ScrollPhysics.sign(held, Direction.Up, Direction.Down),
        )
        webView.evaluateJavascript(script) { json ->
            if (id == gestureId) finishLocating(ScrollTarget.parse(json))
        }
        scope.launch {
            delay(InputTuning.SCROLL_LOCATOR_TIMEOUT_MS.milliseconds)
            if (id == gestureId) finishLocating(null)
        }
    }

    /** Locks the gesture's target ([target] null = the pointer) and sends what was collected. */
    private fun finishLocating(target: ScrollTarget?) {
        if (!locating) return
        locating = false
        val bounds = state.bounds
        scrollTargetDp = if (target != null && bounds != null) {
            Vec2(target.fx * bounds.width, target.fy * bounds.height)
        } else {
            state.position
        }
        if (BuildConfig.DEBUG) Log.d(SCROLL_TAG, "target ${target?.kind ?: "pointer (no answer)"} at $scrollTargetDp")
        val dy = pendingDy
        val dx = pendingDx
        pendingDx = 0f
        pendingDy = 0f
        sendScroll(vertical = dy, horizontal = dx)
    }

    /** Leaving scroll mode: drop the gesture; a late locator answer is then ignored. */
    private fun abandonScrollGesture() {
        if (!locating && scrollTargetDp == null) return
        gestureId++
        locating = false
        scrollTargetDp = null
        pendingDx = 0f
        pendingDy = 0f
    }

    private fun sendScroll(vertical: Float, horizontal: Float) {
        if (vertical == 0f && horizontal == 0f) return
        if (locating) {
            pendingDy += vertical
            pendingDx += horizontal
            return
        }
        val target = scrollTargetDp ?: state.position
        injector.scroll(target.x * density, target.y * density, vertical = vertical, horizontal = horizontal)
    }

    // --- Pointer ---

    private fun onClick() {
        if (!state.visible) {
            // Hidden pointer: the user can't see where a click would land, so only show it.
            reveal()
            return
        }
        reveal()
        injector.click(state.position.x * density, state.position.y * density)
        scope.launch {
            state.clickPulse.snapTo(0f)
            state.clickPulse.animateTo(1f, tween(InputTuning.CLICK_PULSE_MS))
        }
    }

    /**
     * First Up/Down in D-pad video control: hover the video's centre so its controls show, and
     * show the OSD. The target is the full-screen view, or the WebView under a page-filling player.
     */
    private fun wakeVideoControls() {
        wakeHoverAtCentre()
        showStatusOsd()
    }

    // --- The ring on the player's buttons (D-pad mode, video control) ---

    /** When a key last went to the player ring; it goes after [InputTuning.IDLE_HIDE_MS] without one. */
    private var lastPlayerRingKeyMs = 0L

    /**
     * After Up/Down woke the controls: put the ring on the player's buttons, starting at the
     * bottom-left corner, where the play button usually is. The controls fade in (players animate
     * their opacity from 0, and the ring skips invisible items), so the page is asked a moment
     * later, and once more if nothing showed yet. No buttons found (a player in a cross-origin
     * iframe, or none at all): nothing changes, and a second Up/Down brings the pointer.
     */
    private fun tryPlayerRing(attemptsLeft: Int) {
        webView.postDelayed({
            // Pressed Up twice (the pointer), Back, or full screen ended meanwhile: too late.
            if (controller.mode != InputMode.FullscreenVideo) return@postDelayed
            spatial.playerControls = true
            spatial.showRingAt(0f, 1f) { found ->
                when {
                    // A key held now (a seek, an OK not yet released): switching to the ring would
                    // forget that press (see RemoteInputController.isKeyHeld), so the user's press
                    // wins and the ring is dropped. Up/Down again tries once more.
                    found && controller.isKeyHeld -> leavePlayerRing()
                    found && controller.mode == InputMode.FullscreenVideo -> {
                        lastPlayerRingKeyMs = SystemClock.uptimeMillis()
                        apply(controller.enterPlayerRing())
                        if (controller.mode == InputMode.PlayerRing) startPlayerRingTimer() else leavePlayerRing()
                    }
                    found -> leavePlayerRing() // The user moved on while the page answered.
                    else -> {
                        spatial.playerControls = false
                        if (attemptsLeft > 1) tryPlayerRing(attemptsLeft - 1)
                    }
                }
            }
        }, PLAYER_RING_DELAY_MS)
    }

    /** A key on the player ring: restart its idle time and keep the player's controls showing. */
    private fun onPlayerRingActivity() {
        lastPlayerRingKeyMs = SystemClock.uptimeMillis()
        wakeHoverAtCentre()
    }

    /**
     * While the ring is on the player's buttons: wakes the player every
     * [PLAYER_RING_KEEP_AWAKE_MS], since players hide their controls on their own idle timer
     * (often about 3 s), and ends the ring after [InputTuning.IDLE_HIDE_MS] without a key.
     * A Handler post, so it runs on real time, also under the Compose test clock.
     */
    private val playerRingTick = object : Runnable {
        override fun run() {
            if (controller.mode != InputMode.PlayerRing) return
            if (SystemClock.uptimeMillis() - lastPlayerRingKeyMs >= InputTuning.IDLE_HIDE_MS) {
                apply(controller.playerRingIdle())
                if (controller.mode != InputMode.PlayerRing) return
            } else {
                wakeHoverAtCentre()
            }
            webView.postDelayed(this, PLAYER_RING_KEEP_AWAKE_MS)
        }
    }

    private fun startPlayerRingTimer() {
        webView.removeCallbacks(playerRingTick)
        webView.postDelayed(playerRingTick, PLAYER_RING_KEEP_AWAKE_MS)
    }

    fun stopPlayerRingTimer() {
        webView.removeCallbacks(playerRingTick)
    }

    /** The ring left the player's buttons (Back, idle, full screen ended): remove it. */
    private fun leavePlayerRing() {
        stopPlayerRingTimer()
        spatial.playerControls = false
        spatial.clear()
    }

    private fun wakeHoverAtCentre() {
        val view = injector.target ?: return
        injector.wakeHover(view.width / 2f, view.height / 2f)
    }

    /** Play state and time, only when the agent knows the video (otherwise there is nothing true to show). */
    private fun showStatusOsd() {
        if (media.activeVideo.value != null) osd.show(OsdEvent.Status)
    }

    /** The pointer faded out: over a full-screen video the arrows go back to controlling it. */
    fun onPointerFaded() {
        apply(controller.fullscreenPointerFaded())
    }

    /** Shows the pointer instantly (cancelling any fade) and restarts the idle timer. */
    private fun reveal() {
        state.visible = true
        state.markActivity()
        scope.launch { state.alpha.snapTo(1f) }
    }

    /** Up/Down in full-screen video: show the pointer and hover so the player shows its controls. */
    private fun showPointerOverVideo() {
        reveal()
        hoverAtPointer(force = true)
    }

    /** Hides the pointer instantly (video control in full screen). */
    private fun hidePointer() {
        state.visible = false
        scope.launch { state.alpha.snapTo(0f) }
    }

    private fun hoverAtPointer(force: Boolean) {
        injector.hover(state.position.x * density, state.position.y * density, force = force)
    }
}
