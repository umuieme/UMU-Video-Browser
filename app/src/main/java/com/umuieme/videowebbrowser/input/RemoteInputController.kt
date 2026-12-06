package com.umuieme.videowebbrowser.input

/**
 * What the remote's keys currently do.
 */
enum class InputMode {
    /** Arrows move an on-screen pointer, OK clicks at it. */
    Pointer,

    /**
     * Arrows scroll the element under the pointer instead of moving it. Entered with a long OK
     * press in [Pointer]. A short OK or Back returns to [Pointer]; a long OK goes on to [DPad]
     * (the hold-OK cycle D-pad → Pointer → Scroll → D-pad).
     */
    Scroll,

    /**
     * A video is full screen: OK = play/pause, Left/Right = seek. Up/Down = [FullscreenPointer]
     * in pointer base mode, [InputCommand.WakeControls] (no mode change) in D-pad base mode.
     */
    FullscreenVideo,

    /**
     * Pointer over the full-screen video (for subtitles, quality and other player buttons).
     * Behaves like [Pointer]; Back, or the pointer fading out
     * ([RemoteInputController.fullscreenPointerFaded]), returns to [FullscreenVideo].
     */
    FullscreenPointer,

    /**
     * Spatial navigation: the arrows jump a highlight ring between the page's links and buttons
     * ([InputCommand.SpatialMove]), OK taps the highlighted item ([InputCommand.SpatialActivate]),
     * and a long OK press switches to [Pointer] ([InputCommand.PointerModeChosen]). There is no
     * pointer here. Media keys are handled like in [Pointer]. A full-screen
     * video still switches to [FullscreenVideo] and returns here. While the ring is on a large
     * player, the UI turns SpatialActivate and Left/Right SpatialMoves into play/pause and seeks,
     * and Up/Down also wake the player's controls (the controller doesn't know what the ring is on).
     */
    DPad,
}

enum class Direction { Up, Down, Left, Right }

/** What the remote asks the active video to do. Executed by the media layer (agent or fallback). */
sealed interface MediaAction {
    data object TogglePlay : MediaAction
    data object Play : MediaAction
    data object Pause : MediaAction

    /** Relative seek; negative = backwards. */
    data class SeekBy(val seconds: Int) : MediaAction
}

/** Output of the controller; the UI layer turns these into pointer movement, injected input and media commands. */
sealed interface InputCommand {
    /** The set of held arrow directions changed. Empty = stop moving. */
    data class DirectionsChanged(val held: Set<Direction>) : InputCommand

    /** Short OK press finished (emitted on key UP). */
    data object Click : InputCommand

    /**
     * The controller switched between [InputMode.Pointer], [InputMode.Scroll] and [InputMode.DPad]
     * itself (long OK, including the hold-OK switch from D-pad mode to pointer, OK in scroll mode,
     * or the D-pad setting). Full-screen switches are driven from outside and don't emit this.
     */
    data class ModeChanged(val mode: InputMode) : InputCommand

    /**
     * D-pad mode: an arrow went down. The UI highlights the next item in [direction]. [isRepeat] is
     * true for the auto-repeats of a held arrow, which the UI paces.
     */
    data class SpatialMove(val direction: Direction, val isRepeat: Boolean) : InputCommand

    /** D-pad mode: short OK press finished (on key UP). The UI taps the highlighted item. */
    data object SpatialActivate : InputCommand

    /**
     * D-pad mode: a long OK press switched the base mode to [InputMode.Pointer]. Emitted right
     * before the [ModeChanged]; the UI puts the pointer where the highlight was and remembers the
     * choice for the site.
     */
    data object PointerModeChosen : InputCommand

    /**
     * Scroll mode: a long OK press switched the base mode to [InputMode.DPad], completing the
     * hold-OK cycle. Emitted right before the [ModeChanged]; the UI remembers the choice for the
     * site.
     */
    data object DPadModeChosen : InputCommand

    /**
     * Scroll mode: the first arrow went down while none was held. The UI locates the scroll
     * target once here and keeps it until every arrow is released. Followed by a
     * [DirectionsChanged] with the same set.
     */
    data class ScrollGestureStarted(val held: Set<Direction>) : InputCommand

    /** Control the active video. */
    data class Media(val action: MediaAction) : InputCommand

    /** Show or hide the pointer overlay (switching between full-screen video and pointer). */
    data class PointerVisibility(val visible: Boolean) : InputCommand

    /**
     * Full-screen video with D-pad as the base mode: Up/Down show the player's controls and the
     * OSD; the mode doesn't change.
     */
    data object WakeControls : InputCommand
}

/** Whether the key event was consumed (so it must not reach the WebView) plus resulting commands. */
data class KeyResult(val consumed: Boolean, val commands: List<InputCommand> = emptyList()) {
    companion object {
        val NotConsumed = KeyResult(consumed = false)
        val ConsumedNoOp = KeyResult(consumed = true)
    }
}

/**
 * Pure-Kotlin state machine that turns timestamped key downs/ups into [InputCommand]s.
 * No Android or Compose types and no timers of its own, so it is fully unit-testable with fake
 * timestamps. Time-based behaviour (OK long press, held-seek repeats) is driven by the caller:
 * it schedules a wake-up at [nextDeadlineMs] and then calls [onTick].
 *
 * Timestamps must share one clock; the app passes KeyEvent.eventTime / SystemClock.uptimeMillis.
 */
class RemoteInputController(
    initialMode: InputMode = InputMode.Pointer,
    private val longPressMs: Long = InputTuning.LONG_PRESS_MS,
) {
    var mode: InputMode = initialMode
        private set

    /** The mode to return to after full screen: [InputMode.Pointer] or [InputMode.DPad]. */
    private var baseMode = if (initialMode == InputMode.DPad) InputMode.DPad else InputMode.Pointer

    private val held = LinkedHashSet<Direction>()

    /** Arrows currently down in D-pad mode. Separate from [held]: D-pad mode never moves a pointer. */
    private val dpadHeld = HashSet<Direction>()

    /** When OK went down, or null if OK isn't held (or its press started before we saw it). */
    private var okDownAtMs: Long? = null
    private var longPressFired = false

    /** Held seek in full-screen video: -1 = Left, +1 = Right, 0 = none. */
    private var seekSign = 0
    private var seekDownAtMs = 0L
    private var nextSeekAtMs: Long? = null

    /** When the caller should call [onTick] next, or null if nothing is pending. */
    val nextDeadlineMs: Long?
        get() {
            val longPress = okDownAtMs?.takeIf { !longPressFired }?.plus(longPressMs)
            val seek = nextSeekAtMs
            return when {
                longPress == null -> seek
                seek == null -> longPress
                else -> minOf(longPress, seek)
            }
        }

    /**
     * @param isRepeat true for the auto-repeat DOWNs Android sends while a key is held
     *   (KeyEvent.repeatCount > 0).
     */
    fun onKeyDown(key: RemoteKey, timeMs: Long, isRepeat: Boolean = false): KeyResult {
        // Media keys mean the same thing in every mode, D-pad mode included.
        key.toMediaAction()?.let { action ->
            return if (isRepeat) KeyResult.ConsumedNoOp else KeyResult(true, listOf(InputCommand.Media(action)))
        }
        return when (mode) {
            InputMode.Pointer, InputMode.FullscreenPointer -> pointerKeyDown(key, timeMs, isRepeat)
            InputMode.FullscreenVideo -> videoKeyDown(key, timeMs, isRepeat)
            InputMode.Scroll -> scrollKeyDown(key, timeMs, isRepeat)
            InputMode.DPad -> dpadKeyDown(key, timeMs, isRepeat)
        }
    }

    fun onKeyUp(key: RemoteKey, timeMs: Long): KeyResult {
        if (key.toMediaAction() != null) return KeyResult.ConsumedNoOp
        return when (mode) {
            InputMode.Pointer, InputMode.FullscreenPointer -> pointerKeyUp(key, timeMs)
            InputMode.FullscreenVideo -> videoKeyUp(key)
            InputMode.Scroll -> scrollKeyUp(key, timeMs)
            InputMode.DPad -> dpadKeyUp(key, timeMs)
        }
    }

    /** Fires time-based commands that are due at [nowMs]: the OK long press and held-seek steps. */
    fun onTick(nowMs: Long): List<InputCommand> {
        val commands = ArrayList<InputCommand>(1)
        val longPressAt = okDownAtMs?.takeIf { !longPressFired }?.plus(longPressMs)
        if (longPressAt != null && nowMs >= longPressAt) {
            longPressFired = true
            // Hold OK cycles D-pad → Pointer → Scroll → D-pad. The switch happens while OK is still
            // held: its repeats and UP then arrive in the new mode, which ignores them (the switch
            // resets okDownAtMs, so the UP has no press to finish).
            when (mode) {
                InputMode.Pointer -> commands += enterScroll()
                InputMode.Scroll -> commands += switchToDPadByHold()
                InputMode.DPad -> commands += switchToPointerByHold()
                else -> Unit
            }
        }
        val seekAt = nextSeekAtMs
        if (seekAt != null && nowMs >= seekAt && seekSign != 0) {
            val step = if (nowMs - seekDownAtMs >= InputTuning.SEEK_ACCELERATE_AFTER_MS) {
                InputTuning.SEEK_STEP_FAST_SEC
            } else {
                InputTuning.SEEK_STEP_SEC
            }
            commands += InputCommand.Media(MediaAction.SeekBy(seekSign * step))
            // Schedule from now, not from the missed deadline: a late tick gives one step, not a burst.
            nextSeekAtMs = nowMs + InputTuning.SEEK_REPEAT_INTERVAL_MS
        }
        return commands
    }

    /**
     * Forgets all held keys, e.g. when the app pauses and the matching UPs may never arrive.
     * Returns the commands needed to bring the UI back to rest.
     */
    fun reset(): List<InputCommand> {
        val wasMoving = held.isNotEmpty()
        held.clear()
        dpadHeld.clear()
        okDownAtMs = null
        longPressFired = false
        stopSeeking()
        return if (wasMoving) listOf(InputCommand.DirectionsChanged(emptySet())) else emptyList()
    }

    /** Switches mode, first releasing everything held in the old one. */
    fun switchMode(newMode: InputMode): List<InputCommand> {
        val commands = reset()
        mode = newMode
        return commands
    }

    /** A video went full screen: keys now control it and the pointer hides. */
    fun enterFullscreen(): List<InputCommand> =
        switchMode(InputMode.FullscreenVideo) + InputCommand.PointerVisibility(false)

    /** Full screen ended (either way): back to the base mode (pointer or D-pad). No-op if not in full screen. */
    fun exitFullscreen(): List<InputCommand> =
        if (mode.isFullscreen) switchMode(baseMode) else emptyList()

    /**
     * Turns D-pad mode on or off. Outside full screen the controller switches right away
     * (releasing held keys, ending scroll mode); during full screen it only remembers the choice
     * for [exitFullscreen]. No-op when the choice didn't change.
     */
    fun setDPadMode(enabled: Boolean): List<InputCommand> {
        val newBase = if (enabled) InputMode.DPad else InputMode.Pointer
        if (newBase == baseMode) return emptyList()
        baseMode = newBase
        if (mode.isFullscreen) return emptyList()
        return switchMode(newBase) + InputCommand.ModeChanged(newBase)
    }

    /**
     * Back while the pointer is over a full-screen video: hide it and return to video control.
     * No-op in any other mode (exiting full screen itself is the caller's job).
     */
    fun fullscreenPointerBack(): List<InputCommand> =
        if (mode == InputMode.FullscreenPointer) {
            switchMode(InputMode.FullscreenVideo) + InputCommand.PointerVisibility(false)
        } else {
            emptyList()
        }

    /**
     * The pointer over a full-screen video faded out: give the arrows back to the video. The rule
     * is "visible pointer = arrows move it; no pointer = arrows control the video". No
     * [InputCommand.PointerVisibility] is needed, the pointer is already hidden. No-op in any other
     * mode, or while an arrow or OK is held.
     */
    fun fullscreenPointerFaded(): List<InputCommand> =
        if (mode == InputMode.FullscreenPointer && held.isEmpty() && okDownAtMs == null) {
            switchMode(InputMode.FullscreenVideo)
        } else {
            emptyList()
        }

    /** Leaves scroll mode for the pointer (Back, or OK). No-op outside scroll mode. */
    fun exitScroll(): List<InputCommand> =
        if (mode == InputMode.Scroll) switchMode(InputMode.Pointer) + InputCommand.ModeChanged(InputMode.Pointer) else emptyList()

    private fun enterScroll(): List<InputCommand> =
        switchMode(InputMode.Scroll) + InputCommand.ModeChanged(InputMode.Scroll)

    private fun switchToPointerByHold(): List<InputCommand> {
        baseMode = InputMode.Pointer
        return switchMode(InputMode.Pointer) + InputCommand.PointerModeChosen + InputCommand.ModeChanged(InputMode.Pointer)
    }

    private fun switchToDPadByHold(): List<InputCommand> {
        baseMode = InputMode.DPad
        return switchMode(InputMode.DPad) + InputCommand.DPadModeChosen + InputCommand.ModeChanged(InputMode.DPad)
    }

    // --- D-pad mode ---

    private fun dpadKeyDown(key: RemoteKey, timeMs: Long, isRepeat: Boolean): KeyResult {
        val direction = key.toDirection()
        return when {
            direction != null -> {
                // A repeat for a key we never saw go down started before this screen took over.
                if (isRepeat && direction !in dpadHeld) return KeyResult.ConsumedNoOp
                dpadHeld += direction
                KeyResult(true, listOf(InputCommand.SpatialMove(direction, isRepeat)))
            }
            key == RemoteKey.Ok -> {
                if (!isRepeat && okDownAtMs == null) {
                    okDownAtMs = timeMs
                    longPressFired = false
                }
                KeyResult.ConsumedNoOp
            }
            else -> KeyResult.NotConsumed
        }
    }

    private fun dpadKeyUp(key: RemoteKey, timeMs: Long): KeyResult {
        val direction = key.toDirection()
        return when {
            direction != null -> {
                dpadHeld -= direction
                KeyResult.ConsumedNoOp
            }
            key == RemoteKey.Ok -> {
                val downAt = okDownAtMs ?: return KeyResult.ConsumedNoOp
                okDownAtMs = null
                longPressFired = false
                // The tick may run late; the UP's timestamp decides, so results are deterministic.
                val commands = if (timeMs - downAt >= longPressMs) {
                    switchToPointerByHold()
                } else {
                    listOf(InputCommand.SpatialActivate)
                }
                KeyResult(consumed = true, commands = commands)
            }
            else -> KeyResult.NotConsumed
        }
    }

    // --- Pointer mode (also the pointer over a full-screen video) ---

    private fun pointerKeyDown(key: RemoteKey, timeMs: Long, isRepeat: Boolean): KeyResult {
        val direction = key.toDirection()
        return when {
            direction != null -> {
                // A repeat DOWN for a key we never saw go down started before this screen took
                // over (e.g. held on the setup screen); ignore it rather than start moving.
                if (isRepeat && direction !in held) return KeyResult.ConsumedNoOp
                if (held.add(direction)) changed() else KeyResult.ConsumedNoOp
            }
            key == RemoteKey.Ok -> {
                if (!isRepeat && okDownAtMs == null) {
                    okDownAtMs = timeMs
                    longPressFired = false
                }
                KeyResult.ConsumedNoOp
            }
            else -> KeyResult.NotConsumed
        }
    }

    private fun pointerKeyUp(key: RemoteKey, timeMs: Long): KeyResult {
        val direction = key.toDirection()
        return when {
            direction != null ->
                // An UP without a DOWN (pressed before we took over) is swallowed silently.
                if (held.remove(direction)) changed() else KeyResult.ConsumedNoOp
            key == RemoteKey.Ok -> {
                val downAt = okDownAtMs ?: return KeyResult.ConsumedNoOp
                val alreadyFired = longPressFired
                okDownAtMs = null
                longPressFired = false
                val isLong = alreadyFired || timeMs - downAt >= longPressMs
                val commands = when {
                    // Already handled while held (or a long press over full-screen video, which
                    // means nothing): just don't click.
                    alreadyFired -> emptyList()
                    // The tick may run late; the UP's timestamp decides, so results are deterministic.
                    isLong && mode == InputMode.Pointer -> enterScroll()
                    isLong -> emptyList()
                    else -> listOf(InputCommand.Click)
                }
                KeyResult(consumed = true, commands = commands)
            }
            else -> KeyResult.NotConsumed
        }
    }

    // --- Scroll mode ---

    private fun scrollKeyDown(key: RemoteKey, timeMs: Long, isRepeat: Boolean): KeyResult {
        val direction = key.toDirection()
        return when {
            direction != null -> {
                if (isRepeat && direction !in held) return KeyResult.ConsumedNoOp
                val startsGesture = held.isEmpty()
                if (!held.add(direction)) return KeyResult.ConsumedNoOp
                val snapshot = held.toSet()
                val commands = buildList {
                    if (startsGesture) add(InputCommand.ScrollGestureStarted(snapshot))
                    add(InputCommand.DirectionsChanged(snapshot))
                }
                KeyResult(consumed = true, commands = commands)
            }
            // A new OK press: short leaves for the pointer (on UP), long goes on to D-pad (onTick).
            // Repeats belong to the OK that *entered* scroll mode (still held after the long
            // press): okDownAtMs was reset by that switch, so they start nothing.
            key == RemoteKey.Ok -> {
                if (!isRepeat && okDownAtMs == null) {
                    okDownAtMs = timeMs
                    longPressFired = false
                }
                KeyResult.ConsumedNoOp
            }
            else -> KeyResult.NotConsumed
        }
    }

    private fun scrollKeyUp(key: RemoteKey, timeMs: Long): KeyResult {
        val direction = key.toDirection()
        return when {
            direction != null -> if (held.remove(direction)) changed() else KeyResult.ConsumedNoOp
            key == RemoteKey.Ok -> {
                // No press started here: the UP of the OK that entered scroll mode.
                val downAt = okDownAtMs ?: return KeyResult.ConsumedNoOp
                okDownAtMs = null
                longPressFired = false
                // The tick may run late; the UP's timestamp decides, so results are deterministic.
                val commands = if (timeMs - downAt >= longPressMs) switchToDPadByHold() else exitScroll()
                KeyResult(consumed = true, commands = commands)
            }
            else -> KeyResult.NotConsumed
        }
    }

    // --- Full-screen video control ---

    private fun videoKeyDown(key: RemoteKey, timeMs: Long, isRepeat: Boolean): KeyResult {
        // Repeats never start anything: held-seek steps come from onTick, so they don't depend
        // on the remote's auto-repeat rate (or on it sending repeats at all).
        if (isRepeat) return KeyResult.ConsumedNoOp
        return when (key) {
            // Acts on DOWN so play/pause feels instant. No long press here, so no need to wait.
            RemoteKey.Ok -> media(MediaAction.TogglePlay)
            RemoteKey.Left, RemoteKey.Right -> {
                val sign = if (key == RemoteKey.Left) -1 else 1
                seekSign = sign
                seekDownAtMs = timeMs
                nextSeekAtMs = timeMs + InputTuning.SEEK_REPEAT_DELAY_MS
                media(MediaAction.SeekBy(sign * InputTuning.SEEK_STEP_SEC))
            }
            RemoteKey.Up, RemoteKey.Down -> {
                // D-pad base: only wake the player's controls, the arrows keep controlling the video.
                if (baseMode == InputMode.DPad) {
                    return KeyResult(true, listOf(InputCommand.WakeControls))
                }
                // Show the pointer at its last position. This press only switches modes; the
                // matching UP arrives in FullscreenPointer as an UP-without-DOWN and is ignored.
                val commands = switchMode(InputMode.FullscreenPointer) + InputCommand.PointerVisibility(true)
                KeyResult(true, commands)
            }
            else -> KeyResult.NotConsumed
        }
    }

    private fun videoKeyUp(key: RemoteKey): KeyResult {
        val sign = when (key) {
            RemoteKey.Left -> -1
            RemoteKey.Right -> 1
            // OK/Up/Down act on DOWN. Their UPs are swallowed, including the OK UP that follows the
            // click on the site's full-screen button (pressed in pointer mode, released here).
            RemoteKey.Ok, RemoteKey.Up, RemoteKey.Down -> return KeyResult.ConsumedNoOp
            else -> return KeyResult.NotConsumed
        }
        if (seekSign == sign) stopSeeking()
        return KeyResult.ConsumedNoOp
    }

    private fun stopSeeking() {
        seekSign = 0
        nextSeekAtMs = null
    }

    private fun media(action: MediaAction) = KeyResult(true, listOf(InputCommand.Media(action)))

    private fun changed() =
        KeyResult(consumed = true, commands = listOf(InputCommand.DirectionsChanged(held.toSet())))

    private fun RemoteKey.toDirection(): Direction? = when (this) {
        RemoteKey.Up -> Direction.Up
        RemoteKey.Down -> Direction.Down
        RemoteKey.Left -> Direction.Left
        RemoteKey.Right -> Direction.Right
        else -> null
    }

    private fun RemoteKey.toMediaAction(): MediaAction? = when (this) {
        RemoteKey.PlayPause -> MediaAction.TogglePlay
        RemoteKey.Play -> MediaAction.Play
        RemoteKey.Pause -> MediaAction.Pause
        RemoteKey.FastForward -> MediaAction.SeekBy(InputTuning.SEEK_STEP_SEC)
        RemoteKey.Rewind -> MediaAction.SeekBy(-InputTuning.SEEK_STEP_SEC)
        else -> null
    }
}

/** True for both full-screen modes (video control and pointer over the video). */
val InputMode.isFullscreen: Boolean
    get() = this == InputMode.FullscreenVideo || this == InputMode.FullscreenPointer
