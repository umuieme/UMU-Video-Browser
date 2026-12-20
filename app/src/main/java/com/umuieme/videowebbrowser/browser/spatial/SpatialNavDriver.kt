package com.umuieme.videowebbrowser.browser.spatial

import android.os.SystemClock
import android.util.Log
import android.webkit.WebView
import com.umuieme.videowebbrowser.BuildConfig
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.input.Direction
import com.umuieme.videowebbrowser.input.InputInjector
import com.umuieme.videowebbrowser.input.InputTuning
import com.umuieme.videowebbrowser.input.ScrollPhysics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "VWB-Spatial"

/**
 * Runs D-pad spatial navigation against one [webView]: the Android side of spatial-nav.js.
 *
 * The work is split on purpose. The page script only measures the DOM and draws the ring, because
 * only the page can do that. Every decision (which item is next, scroll instead, where OK taps) is
 * made in Kotlin by [SpatialNavigator], where it is unit-testable and doesn't depend on page
 * quirks. Taps and scrolls are native input through [InputInjector], not script calls: a real
 * touch or wheel event is trusted (`isTrusted`), counts as a user gesture (video with sound, full
 * screen, the keyboard), reaches cross-origin iframes and chains scrolling like a real mouse.
 *
 * One arrow press is one asynchronous step: query the page, decide, then focus the chosen item or
 * scroll. [SpatialStepQueue] keeps at most one step in flight, so holding an arrow moves at a
 * steady pace. All methods run on the main thread.
 *
 * @param scope runs the per-step timeout; a step the page never answers is dropped, so one stuck
 *   page can't freeze the arrows.
 */
class SpatialNavDriver(
    private val webView: WebView,
    private val injector: InputInjector,
    private val scripts: PageScripts,
    private val scope: CoroutineScope,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {

    private val queue = SpatialStepQueue()

    /** Where the ring last was, else where the pointer was: the first press highlights the item nearest to it. */
    private var anchor = ViewportPoint(0f, 0f)
    private var released = false

    /**
     * True while the ring is on a large video or iframe player (see spatial-nav.js vwbIsPlayer).
     * The input layer then sends OK and Left/Right to the video instead of tapping or moving.
     * Updated whenever the ring moves; false after [clear] and [onNewDocument].
     */
    var onPlayer = false
        private set

    /**
     * True while the ring moves over a video player's own buttons (the input layer's player
     * ring). Large players are then no stops of their own, and an arrow with nothing in its
     * direction stays put instead of scrolling: a wheel event over a player may change the volume
     * or seek. Moving the ring never scrolls the page either.
     *
     * The page's anchor is kept aside meanwhile: the ring on the player's buttons moves the
     * anchor, and once it leaves them the next press on the page starts from where the ring was
     * on the page, not from the player's controls.
     */
    var playerControls = false
        set(value) {
            if (value == field) return
            field = value
            if (value) {
                pageAnchor = anchor
            } else {
                pageAnchor?.let { anchor = it }
                pageAnchor = null
            }
        }

    /** The page's anchor while [playerControls] is on; see there. */
    private var pageAnchor: ViewportPoint? = null

    /**
     * Centre of the ring as a fraction of the viewport while it is on a player ([onPlayer]),
     * else null. Where to hover to wake the player's controls.
     */
    val playerCentre: ViewportPoint?
        get() = if (onPlayer) anchor else null

    /** An arrow press: highlight the next item in [direction], or scroll if there is none. */
    fun move(direction: Direction, isRepeat: Boolean) {
        if (released) return
        queue.offer(direction, isRepeat, clock())?.let(::run)
    }

    /**
     * OK: tap the highlighted item at the centre of its visible part. With nothing highlighted, or
     * nothing of it visible (scrolled away, covered by a popup), only show the ring near the anchor
     * instead, so OK never taps something the user can't see.
     */
    fun activate() {
        if (released) return
        webView.evaluateJavascript(scripts.spatialCurrent(flash = true)) { json ->
            val current = SpatialCurrent.parse(json)
            val point = current?.let { SpatialNavigator.activationPoint(it.rect, it.vw, it.vh) }
            when {
                released -> Unit
                point != null -> injector.click(point.fx * webView.width, point.fy * webView.height)
                // A step in flight is about to place the ring itself.
                else -> if (!queue.isBusy) showRing()
            }
        }
    }

    /** The centre of the highlighted item's visible part, or null if there is none (for hold OK → pointer). */
    fun currentCentre(callback: (ViewportPoint?) -> Unit) {
        if (released) return
        webView.evaluateJavascript(scripts.spatialCurrent(flash = false)) { json ->
            callback(SpatialCurrent.parse(json)?.visibleCentre())
        }
    }

    /** Where the next first press starts from, as fractions of the viewport. */
    fun setAnchor(fx: Float, fy: Float) {
        anchor = ViewportPoint(fx.coerceIn(0f, 1f), fy.coerceIn(0f, 1f))
    }

    /**
     * Asks the page whether a player fills most of it (see spatial-nav.js vwbPagePlayer) and
     * calls [callback] with the answer on the main thread. Independent of the ring. No answer
     * after [release].
     */
    fun probePagePlayer(callback: (Boolean) -> Unit) {
        if (released) return
        webView.evaluateJavascript(scripts.pagePlayer()) { json -> if (!released) callback(json == "true") }
    }

    /** Removes the ring and forgets pending steps (switching to the pointer, D-pad turned off). */
    fun clear() {
        queue.clear()
        onPlayer = false
        if (!released) webView.evaluateJavascript(scripts.spatialClear(), null)
    }

    /**
     * The page started a new document, which has no ring: forget the player flag and pending
     * steps, so arrows and OK don't keep going to a video nobody highlighted.
     */
    fun onNewDocument() {
        queue.clear()
        onPlayer = false
    }

    /** Stops all work for good; call before the WebView is destroyed. */
    fun release() {
        released = true
        queue.clear()
    }

    private fun run(step: SpatialStep) {
        webView.evaluateJavascript(scripts.spatialQuery(step.direction, skipPlayers = playerControls)) { json ->
            onQuery(step, json)
        }
        scope.launch {
            delay(InputTuning.SPATIAL_SCRIPT_TIMEOUT_MS.milliseconds)
            queue.onTimeout(step.id, clock())?.let(::run)
        }
    }

    private fun onQuery(step: SpatialStep, json: String?) {
        // Late answers (after the timeout) still count while no newer step has started: on a slow
        // page the press would otherwise silently do nothing.
        if (released || !queue.isLatest(step.id)) return
        val snapshot = SpatialSnapshot.parse(json)
        if (snapshot == null) {
            finish(step)
            return
        }
        val decision = SpatialNavigator.decide(snapshot, step.direction, anchor)
        if (BuildConfig.DEBUG) Log.d(TAG, "$decision (${snapshot.candidates.size} candidates, ${snapshot.scope})")
        when (decision) {
            is SpatialDecision.Show -> focus(decision.index, reveal = false, then = { finish(step) })
            // On a player's controls nothing scrolls: the player fills the screen, and scrolling it
            // into view would only shift it.
            is SpatialDecision.Move -> focus(decision.index, decision.reveal && !playerControls, then = { finish(step) })
            is SpatialDecision.Scroll -> {
                if (!playerControls) scroll(decision.point, step.direction)
                finish(step)
            }
            SpatialDecision.Stay -> finish(step)
        }
    }

    /**
     * Highlights the item nearest ([fx], [fy]) (fractions of the viewport), ignoring any
     * highlighted one, and calls [callback] with whether there was one. Used to put the ring on a
     * player's buttons, starting at the corner where the play button usually sits.
     */
    fun showRingAt(fx: Float, fy: Float, callback: (Boolean) -> Unit) {
        if (released) return
        setAnchor(fx, fy)
        showRing(callback)
    }

    /** Highlights the item nearest the anchor, ignoring any highlighted one (OK with nothing to tap). */
    private fun showRing(callback: (Boolean) -> Unit = {}) {
        webView.evaluateJavascript(scripts.spatialQuery(Direction.Down, skipPlayers = playerControls)) { json ->
            val snapshot = SpatialSnapshot.parse(json)?.copy(current = null)
            val decision = snapshot?.let { SpatialNavigator.decide(it, Direction.Down, anchor) }
            if (released) return@evaluateJavascript
            if (decision is SpatialDecision.Show) {
                focus(decision.index, reveal = false, then = { callback(true) })
            } else {
                callback(false)
            }
        }
    }

    private fun focus(index: Int, reveal: Boolean, then: () -> Unit) {
        webView.evaluateJavascript(scripts.spatialFocus(index, reveal)) { json ->
            if (released) return@evaluateJavascript
            SpatialCurrent.parse(json)?.let { moved ->
                onPlayer = moved.player
                val rect = moved.rect
                anchor = ViewportPoint(
                    (rect.centreX / moved.vw).coerceIn(0f, 1f),
                    (rect.centreY / moved.vh).coerceIn(0f, 1f),
                )
            }
            then()
        }
    }

    /** One third of a screen, like a scroll-mode tap, as a native wheel event at [point]. */
    private fun scroll(point: ScrollPoint, direction: Direction) {
        val vertical = ScrollPhysics.tapStepPx(webView.height.toFloat())
        val horizontal = ScrollPhysics.tapStepPx(webView.width.toFloat())
        injector.scroll(
            point.fx * webView.width,
            point.fy * webView.height,
            vertical = when (direction) {
                Direction.Up -> -vertical
                Direction.Down -> vertical
                else -> 0f
            },
            horizontal = when (direction) {
                Direction.Left -> -horizontal
                Direction.Right -> horizontal
                else -> 0f
            },
        )
    }

    private fun finish(step: SpatialStep) {
        queue.onStepFinished(step.id, clock())?.let(::run)
    }
}
