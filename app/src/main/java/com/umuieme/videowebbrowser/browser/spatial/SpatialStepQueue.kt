package com.umuieme.videowebbrowser.browser.spatial

import com.umuieme.videowebbrowser.input.Direction
import com.umuieme.videowebbrowser.input.InputTuning

/** One arrow step to run now. The [id] comes back in [SpatialStepQueue.onStepFinished]. */
data class SpatialStep(val id: Int, val direction: Direction)

/**
 * Paces arrow steps so a busy page never gets more work than it can answer. Each step is an
 * asynchronous round trip to the page (query, decide, focus), so:
 *
 * - at most one step is in flight and at most one waits; a newer waiting direction replaces the
 *   older one, so holding an arrow stops moving soon after release instead of replaying a backlog;
 * - repeats of a held arrow closer than [repeatIntervalMs] to the last start are dropped, which
 *   gives a steady pace on fast pages; a first press is never dropped.
 *
 * Pure: the caller passes the time, and decides what a step does. Main thread only.
 */
class SpatialStepQueue(private val repeatIntervalMs: Long = InputTuning.SPATIAL_REPEAT_INTERVAL_MS) {

    private var nextId = 0
    private var inFlight: Int? = null
    private var waiting: Direction? = null
    private var lastStartMs = Long.MIN_VALUE / 2

    /** Set by [clear] until the next step starts: answers to older steps are stale then. */
    private var cleared = false

    /** A key press: the step to start now, or null if it was queued or dropped as too fast. */
    fun offer(direction: Direction, isRepeat: Boolean, nowMs: Long): SpatialStep? {
        if (isRepeat && nowMs - lastStartMs < repeatIntervalMs) return null
        if (inFlight != null) {
            waiting = direction
            return null
        }
        return start(direction, nowMs)
    }

    /**
     * The step [stepId] has been answered. Returns the waiting step to start now, if any. An id
     * that isn't the one in flight (a late answer for a step that timed out) is ignored.
     */
    fun onStepFinished(stepId: Int, nowMs: Long): SpatialStep? {
        if (stepId != inFlight) return null
        inFlight = null
        val direction = waiting ?: return null
        waiting = null
        return start(direction, nowMs)
    }

    /** The script didn't answer step [stepId] in time: the same as finishing it. */
    fun onTimeout(stepId: Int, nowMs: Long): SpatialStep? = onStepFinished(stepId, nowMs)

    /** True while any step is in flight. */
    val isBusy: Boolean get() = inFlight != null

    /** True while [stepId] is the step in flight (not finished, timed out or cleared). */
    fun isInFlight(stepId: Int): Boolean = stepId == inFlight

    /**
     * True if no step started after [stepId] and the queue wasn't cleared since. An answer that
     * arrives after its timeout is still worth using then: on a slow page (or a busy TV) the
     * press would otherwise do nothing at all. Once a newer step has started, its answer wins.
     */
    fun isLatest(stepId: Int): Boolean = stepId == nextId && !cleared

    /** Forgets the step in flight and the waiting one (the page changed under us, or input was reset). */
    fun clear() {
        inFlight = null
        waiting = null
        cleared = true
    }

    private fun start(direction: Direction, nowMs: Long): SpatialStep {
        val step = SpatialStep(++nextId, direction)
        inFlight = step.id
        cleared = false
        lastStartMs = nowMs
        return step
    }
}
