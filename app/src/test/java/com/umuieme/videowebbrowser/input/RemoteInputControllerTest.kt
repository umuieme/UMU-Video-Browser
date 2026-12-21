package com.umuieme.videowebbrowser.input

import com.umuieme.videowebbrowser.input.InputCommand.Click
import com.umuieme.videowebbrowser.input.InputCommand.DPadModeChosen
import com.umuieme.videowebbrowser.input.InputCommand.DirectionsChanged
import com.umuieme.videowebbrowser.input.InputCommand.Media
import com.umuieme.videowebbrowser.input.InputCommand.ModeChanged
import com.umuieme.videowebbrowser.input.InputCommand.PointerVisibility
import com.umuieme.videowebbrowser.input.InputCommand.PointerModeChosen
import com.umuieme.videowebbrowser.input.InputCommand.ScrollGestureStarted
import com.umuieme.videowebbrowser.input.InputCommand.SpatialActivate
import com.umuieme.videowebbrowser.input.InputCommand.SpatialMove
import com.umuieme.videowebbrowser.input.InputCommand.WakeControls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All timestamps are fake milliseconds; the controller never reads a clock itself. */
class RemoteInputControllerTest {

    private val controller = RemoteInputController(longPressMs = 500)

    @Test
    fun `arrow down and up emit direction changes and are consumed`() {
        val down = controller.onKeyDown(RemoteKey.Up, 0)
        assertTrue(down.consumed)
        assertEquals(listOf(DirectionsChanged(setOf(Direction.Up))), down.commands)

        val up = controller.onKeyUp(RemoteKey.Up, 100)
        assertTrue(up.consumed)
        assertEquals(listOf(DirectionsChanged(emptySet())), up.commands)
    }

    @Test
    fun `two arrows held give a diagonal set`() {
        controller.onKeyDown(RemoteKey.Up, 0)
        val second = controller.onKeyDown(RemoteKey.Right, 10)
        assertEquals(listOf(DirectionsChanged(setOf(Direction.Up, Direction.Right))), second.commands)

        val releaseOne = controller.onKeyUp(RemoteKey.Up, 20)
        assertEquals(listOf(DirectionsChanged(setOf(Direction.Right))), releaseOne.commands)
    }

    @Test
    fun `auto-repeat downs are consumed without commands`() {
        controller.onKeyDown(RemoteKey.Left, 0)
        val repeat = controller.onKeyDown(RemoteKey.Left, 450, isRepeat = true)
        assertTrue(repeat.consumed)
        assertTrue(repeat.commands.isEmpty())
    }

    @Test
    fun `repeat down for a key pressed before we took over is ignored`() {
        val repeat = controller.onKeyDown(RemoteKey.Down, 0, isRepeat = true)
        assertTrue(repeat.consumed)
        assertTrue(repeat.commands.isEmpty())

        val okRepeat = controller.onKeyDown(RemoteKey.Ok, 0, isRepeat = true)
        assertTrue(okRepeat.commands.isEmpty())
        assertTrue(controller.onKeyUp(RemoteKey.Ok, 100).commands.isEmpty())
    }

    @Test
    fun `up without a matching down is consumed silently`() {
        val arrowUp = controller.onKeyUp(RemoteKey.Right, 0)
        assertTrue(arrowUp.consumed)
        assertTrue(arrowUp.commands.isEmpty())

        // E.g. OK pressed on the setup screen's "Open" button, released after Browsing appeared.
        val okUp = controller.onKeyUp(RemoteKey.Ok, 0)
        assertTrue(okUp.consumed)
        assertTrue(okUp.commands.isEmpty())
    }

    @Test
    fun `short OK clicks on key up, not on key down`() {
        val down = controller.onKeyDown(RemoteKey.Ok, 1_000)
        assertTrue(down.consumed)
        assertTrue(down.commands.isEmpty())

        val up = controller.onKeyUp(RemoteKey.Ok, 1_120)
        assertEquals(listOf(Click), up.commands)
    }

    @Test
    fun `OK held enters scroll mode at the deadline, and its repeats and release are ignored`() {
        controller.onKeyDown(RemoteKey.Ok, 1_000)
        assertEquals(1_500L, controller.nextDeadlineMs)

        assertTrue(controller.onTick(1_499).isEmpty())
        assertEquals(listOf(ModeChanged(InputMode.Scroll)), controller.onTick(1_500))
        assertEquals(InputMode.Scroll, controller.mode)
        assertNull(controller.nextDeadlineMs)
        assertTrue(controller.onTick(1_600).isEmpty()) // fires only once

        // Still holding OK: repeats must not leave scroll mode again.
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyDown(RemoteKey.Ok, 1_700, isRepeat = true))
        val up = controller.onKeyUp(RemoteKey.Ok, 2_000)
        assertEquals(KeyResult.ConsumedNoOp, up)
        assertEquals(InputMode.Scroll, controller.mode)
    }

    @Test
    fun `late tick - the key up timestamp decides long press`() {
        controller.onKeyDown(RemoteKey.Ok, 0)
        assertEquals(listOf(ModeChanged(InputMode.Scroll)), controller.onKeyUp(RemoteKey.Ok, 500).commands)

        val other = RemoteInputController(longPressMs = 500)
        other.onKeyDown(RemoteKey.Ok, 1_000)
        assertEquals(listOf(Click), other.onKeyUp(RemoteKey.Ok, 1_499).commands)
    }

    @Test
    fun `OK auto-repeat does not restart the long press timer`() {
        controller.onKeyDown(RemoteKey.Ok, 0)
        controller.onKeyDown(RemoteKey.Ok, 400, isRepeat = true)
        assertEquals(500L, controller.nextDeadlineMs)
    }

    @Test
    fun `media keys become media commands in pointer mode`() {
        assertEquals(listOf(Media(MediaAction.TogglePlay)), controller.onKeyDown(RemoteKey.PlayPause, 0).commands)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.PlayPause, 50))
        assertEquals(listOf(Media(MediaAction.Play)), controller.onKeyDown(RemoteKey.Play, 100).commands)
        assertEquals(listOf(Media(MediaAction.Pause)), controller.onKeyDown(RemoteKey.Pause, 200).commands)
        assertEquals(listOf(Media(MediaAction.SeekBy(10))), controller.onKeyDown(RemoteKey.FastForward, 300).commands)
        assertEquals(listOf(Media(MediaAction.SeekBy(-10))), controller.onKeyDown(RemoteKey.Rewind, 400).commands)
    }

    @Test
    fun `media key auto-repeat does not toggle again`() {
        controller.onKeyDown(RemoteKey.PlayPause, 0)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyDown(RemoteKey.PlayPause, 500, isRepeat = true))
    }

    @Test
    fun `media keys work in both full-screen modes`() {
        controller.enterFullscreen()
        assertEquals(listOf(Media(MediaAction.TogglePlay)), controller.onKeyDown(RemoteKey.PlayPause, 0).commands)
        controller.onKeyDown(RemoteKey.Up, 10)
        assertEquals(InputMode.FullscreenPointer, controller.mode)
        assertEquals(listOf(Media(MediaAction.Pause)), controller.onKeyDown(RemoteKey.Pause, 20).commands)
    }

    @Test
    fun `reset releases held arrows and pending OK`() {
        controller.onKeyDown(RemoteKey.Up, 0)
        controller.onKeyDown(RemoteKey.Ok, 0)

        assertEquals(listOf(DirectionsChanged(emptySet())), controller.reset())
        assertNull(controller.nextDeadlineMs)
        // The UPs that arrive afterwards do nothing.
        assertTrue(controller.onKeyUp(RemoteKey.Ok, 100).commands.isEmpty())
        assertTrue(controller.onKeyUp(RemoteKey.Up, 100).commands.isEmpty())
        // Nothing held: reset has nothing to undo.
        assertTrue(controller.reset().isEmpty())
    }

    // --- D-pad mode ---

    private fun dpadController() = RemoteInputController(longPressMs = 500).also { it.setDPadMode(true) }

    @Test
    fun `D-pad arrow down emits a spatial move and is consumed`() {
        val c = dpadController()
        val down = c.onKeyDown(RemoteKey.Down, 0)
        assertTrue(down.consumed)
        assertEquals(listOf(SpatialMove(Direction.Down, isRepeat = false)), down.commands)

        val repeat = c.onKeyDown(RemoteKey.Down, 50, isRepeat = true)
        assertTrue(repeat.consumed)
        assertEquals(listOf(SpatialMove(Direction.Down, isRepeat = true)), repeat.commands)
    }

    @Test
    fun `D-pad repeat for an arrow never seen going down is consumed without a command`() {
        val c = dpadController()
        val repeat = c.onKeyDown(RemoteKey.Left, 0, isRepeat = true)
        assertTrue(repeat.consumed)
        assertTrue(repeat.commands.isEmpty())
    }

    @Test
    fun `D-pad arrow up is consumed without a command and arms no timer`() {
        val c = dpadController()
        c.onKeyDown(RemoteKey.Right, 0)
        val up = c.onKeyUp(RemoteKey.Right, 50)
        assertTrue(up.consumed)
        assertTrue(up.commands.isEmpty())
        assertNull(c.nextDeadlineMs)
    }

    @Test
    fun `short OK in D-pad mode activates on key up`() {
        val c = dpadController()
        val down = c.onKeyDown(RemoteKey.Ok, 0)
        assertTrue(down.consumed)
        assertTrue(down.commands.isEmpty())
        assertEquals(listOf(SpatialActivate), c.onKeyUp(RemoteKey.Ok, 100).commands)
        assertEquals(InputMode.DPad, c.mode)
    }

    @Test
    fun `OK held past the long press switches to the pointer once`() {
        val c = dpadController()
        c.onKeyDown(RemoteKey.Ok, 0)
        assertEquals(500L, c.nextDeadlineMs)
        assertEquals(listOf(PointerModeChosen, ModeChanged(InputMode.Pointer)), c.onTick(500))
        assertEquals(InputMode.Pointer, c.mode)

        // The rest of that OK is swallowed: no click, and no scroll mode.
        assertTrue(c.onKeyDown(RemoteKey.Ok, 600, isRepeat = true).commands.isEmpty())
        assertTrue(c.onTick(1_000).isEmpty())
        assertTrue(c.onKeyUp(RemoteKey.Ok, 1_000).commands.isEmpty())
        assertEquals(InputMode.Pointer, c.mode)
    }

    @Test
    fun `a late OK up with a long timestamp switches to the pointer`() {
        val c = dpadController()
        c.onKeyDown(RemoteKey.Ok, 0)
        val up = c.onKeyUp(RemoteKey.Ok, 700)
        assertEquals(listOf(PointerModeChosen, ModeChanged(InputMode.Pointer)), up.commands)
        assertEquals(InputMode.Pointer, c.mode)
    }

    @Test
    fun `after the hold switch full screen returns to the pointer`() {
        val c = dpadController()
        c.onKeyDown(RemoteKey.Ok, 0)
        c.onTick(500)
        c.enterFullscreen()
        c.exitFullscreen()
        assertEquals(InputMode.Pointer, c.mode)
    }

    @Test
    fun `holding OK in pointer mode is still scroll mode`() {
        controller.onKeyDown(RemoteKey.Ok, 0)
        assertEquals(listOf(ModeChanged(InputMode.Scroll)), controller.onTick(500))
    }

    @Test
    fun `turning D-pad mode on while OK is held leaves no stale long press`() {
        controller.onKeyDown(RemoteKey.Ok, 0)
        controller.setDPadMode(true)
        assertNull(controller.nextDeadlineMs)
        assertTrue(controller.onTick(1_000).isEmpty())
        assertEquals(InputMode.DPad, controller.mode)
    }

    @Test
    fun `media keys are still handled in D-pad mode`() {
        val c = dpadController()
        val down = c.onKeyDown(RemoteKey.PlayPause, 0)
        assertTrue(down.consumed)
        assertEquals(listOf(Media(MediaAction.TogglePlay)), down.commands)
        assertTrue(c.onKeyUp(RemoteKey.PlayPause, 10).consumed)
    }

    @Test
    fun `turning D-pad mode on releases held arrows then switches`() {
        controller.onKeyDown(RemoteKey.Left, 0)
        assertEquals(
            listOf(DirectionsChanged(emptySet()), ModeChanged(InputMode.DPad)),
            controller.setDPadMode(true),
        )
        assertEquals(InputMode.DPad, controller.mode)
    }

    @Test
    fun `turning D-pad mode on ends scroll mode`() {
        enterScrollMode()
        assertEquals(listOf(ModeChanged(InputMode.DPad)), controller.setDPadMode(true))
        assertEquals(InputMode.DPad, controller.mode)
    }

    @Test
    fun `turning D-pad mode off returns to the pointer`() {
        controller.setDPadMode(true)
        assertEquals(listOf(ModeChanged(InputMode.Pointer)), controller.setDPadMode(false))
        assertEquals(InputMode.Pointer, controller.mode)
        assertTrue(controller.setDPadMode(false).isEmpty())
    }

    @Test
    fun `full screen from D-pad mode controls the video and returns to D-pad mode`() {
        val c = dpadController()
        c.enterFullscreen()
        assertEquals(listOf(Media(MediaAction.TogglePlay)), c.onKeyDown(RemoteKey.Ok, 0).commands)
        c.onKeyUp(RemoteKey.Ok, 10)

        c.exitFullscreen()
        assertEquals(InputMode.DPad, c.mode)
    }

    @Test
    fun `turning D-pad mode off during full screen applies after it ends`() {
        val c = dpadController()
        c.enterFullscreen()
        assertTrue(c.setDPadMode(false).isEmpty())
        assertEquals(InputMode.FullscreenVideo, c.mode)

        c.exitFullscreen()
        assertEquals(InputMode.Pointer, c.mode)
    }

    // --- Scroll mode ---

    private fun enterScrollMode(c: RemoteInputController = controller) {
        c.onKeyDown(RemoteKey.Ok, 0)
        c.onTick(500)
        c.onKeyUp(RemoteKey.Ok, 600)
        assertEquals(InputMode.Scroll, c.mode)
    }

    @Test
    fun `long OK entering scroll mode releases arrows held in pointer mode`() {
        controller.onKeyDown(RemoteKey.Left, 0)
        controller.onKeyDown(RemoteKey.Ok, 10)
        assertEquals(listOf(DirectionsChanged(emptySet()), ModeChanged(InputMode.Scroll)), controller.onTick(510))
    }

    @Test
    fun `first arrow starts a gesture, later arrows only change directions`() {
        enterScrollMode()
        val first = controller.onKeyDown(RemoteKey.Down, 1_000)
        assertTrue(first.consumed)
        assertEquals(
            listOf(ScrollGestureStarted(setOf(Direction.Down)), DirectionsChanged(setOf(Direction.Down))),
            first.commands,
        )
        assertEquals(
            listOf(DirectionsChanged(setOf(Direction.Down, Direction.Right))),
            controller.onKeyDown(RemoteKey.Right, 1_100).commands,
        )
        assertTrue(controller.onKeyDown(RemoteKey.Down, 1_400, isRepeat = true).commands.isEmpty())
        // Right still held: same gesture, no new start.
        assertEquals(listOf(DirectionsChanged(setOf(Direction.Right))), controller.onKeyUp(RemoteKey.Down, 1_500).commands)
        assertEquals(listOf(DirectionsChanged(emptySet())), controller.onKeyUp(RemoteKey.Right, 1_600).commands)

        // All released: the next arrow is a new gesture.
        assertEquals(
            listOf(ScrollGestureStarted(setOf(Direction.Up)), DirectionsChanged(setOf(Direction.Up))),
            controller.onKeyDown(RemoteKey.Up, 2_000).commands,
        )
    }

    @Test
    fun `short OK in scroll mode returns to the pointer on release, without a click`() {
        enterScrollMode()
        controller.onKeyDown(RemoteKey.Up, 1_000)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyDown(RemoteKey.Ok, 1_100))
        assertEquals(InputMode.Scroll, controller.mode)
        val up = controller.onKeyUp(RemoteKey.Ok, 1_200)
        assertEquals(listOf(DirectionsChanged(emptySet()), ModeChanged(InputMode.Pointer)), up.commands)
        assertEquals(InputMode.Pointer, controller.mode)
        assertNull(controller.nextDeadlineMs)
    }

    @Test
    fun `long OK in scroll mode goes on to D-pad once and is remembered`() {
        enterScrollMode()
        controller.onKeyDown(RemoteKey.Ok, 1_000)
        assertEquals(listOf(DPadModeChosen, ModeChanged(InputMode.DPad)), controller.onTick(1_500))
        assertEquals(InputMode.DPad, controller.mode)
        // Held on: its repeats and release start nothing in D-pad mode (no tap, no switch to the pointer).
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyDown(RemoteKey.Ok, 1_600, isRepeat = true))
        assertNull(controller.nextDeadlineMs)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Ok, 2_000))
        assertEquals(InputMode.DPad, controller.mode)
        // D-pad is now the base mode: full screen returns to it.
        controller.enterFullscreen()
        controller.exitFullscreen()
        assertEquals(InputMode.DPad, controller.mode)
    }

    @Test
    fun `late tick in scroll mode - the key up timestamp decides`() {
        enterScrollMode()
        controller.onKeyDown(RemoteKey.Ok, 1_000)
        assertEquals(listOf(DPadModeChosen, ModeChanged(InputMode.DPad)), controller.onKeyUp(RemoteKey.Ok, 1_500).commands)
    }

    @Test
    fun `the OK held to enter scroll mode does not carry on to D-pad`() {
        controller.onKeyDown(RemoteKey.Ok, 0)
        controller.onTick(500)
        assertEquals(InputMode.Scroll, controller.mode)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyDown(RemoteKey.Ok, 900, isRepeat = true))
        assertTrue(controller.onTick(1_500).isEmpty())
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Ok, 2_000))
        assertEquals(InputMode.Scroll, controller.mode)
    }

    @Test
    fun `hold OK cycles D-pad, pointer, scroll and back to D-pad`() {
        val c = dpadController()
        c.onKeyDown(RemoteKey.Ok, 0)
        c.onTick(500)
        c.onKeyUp(RemoteKey.Ok, 600)
        assertEquals(InputMode.Pointer, c.mode)
        c.onKeyDown(RemoteKey.Ok, 1_000)
        c.onTick(1_500)
        c.onKeyUp(RemoteKey.Ok, 1_600)
        assertEquals(InputMode.Scroll, c.mode)
        c.onKeyDown(RemoteKey.Ok, 2_000)
        c.onTick(2_500)
        c.onKeyUp(RemoteKey.Ok, 2_600)
        assertEquals(InputMode.DPad, c.mode)
    }

    @Test
    fun `exitScroll (Back) returns to pointer mode, and is a no-op elsewhere`() {
        assertTrue(controller.exitScroll().isEmpty())
        enterScrollMode()
        controller.onKeyDown(RemoteKey.Right, 1_000)
        assertEquals(listOf(DirectionsChanged(emptySet()), ModeChanged(InputMode.Pointer)), controller.exitScroll())
        assertEquals(InputMode.Pointer, controller.mode)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Right, 1_100))
    }

    @Test
    fun `media keys work in scroll mode`() {
        enterScrollMode()
        assertEquals(listOf(Media(MediaAction.TogglePlay)), controller.onKeyDown(RemoteKey.PlayPause, 1_000).commands)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.PlayPause, 1_050))
    }

    @Test
    fun `long OK does nothing in full-screen video modes`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Ok, 0) // toggles play in video control
        assertTrue(controller.onTick(600).isEmpty())
        assertEquals(InputMode.FullscreenVideo, controller.mode)
    }

    @Test
    fun `full screen starting while scrolling leaves scroll mode`() {
        enterScrollMode()
        controller.onKeyDown(RemoteKey.Down, 1_000)
        controller.enterFullscreen()
        assertEquals(InputMode.FullscreenVideo, controller.mode)
        assertTrue(controller.exitScroll().isEmpty())
    }

    // --- Full-screen video ---

    @Test
    fun `entering full screen switches to video control and hides the pointer`() {
        controller.onKeyDown(RemoteKey.Left, 0) // held in pointer mode
        val commands = controller.enterFullscreen()
        assertEquals(listOf(DirectionsChanged(emptySet()), PointerVisibility(false)), commands)
        assertEquals(InputMode.FullscreenVideo, controller.mode)
    }

    @Test
    fun `OK toggles play on key down and its up is swallowed`() {
        controller.enterFullscreen()
        val down = controller.onKeyDown(RemoteKey.Ok, 0)
        assertEquals(listOf(Media(MediaAction.TogglePlay)), down.commands)
        assertTrue(controller.onKeyDown(RemoteKey.Ok, 400, isRepeat = true).commands.isEmpty())
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Ok, 600))
        // No long press in video mode.
        assertNull(controller.nextDeadlineMs)
    }

    @Test
    fun `OK pressed in pointer mode and released in full screen does nothing`() {
        // The OK that clicked the site's full-screen button.
        controller.onKeyDown(RemoteKey.Ok, 0)
        controller.enterFullscreen()
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Ok, 100))
    }

    @Test
    fun `left and right seek by 10 seconds`() {
        controller.enterFullscreen()
        assertEquals(listOf(Media(MediaAction.SeekBy(-10))), controller.onKeyDown(RemoteKey.Left, 0).commands)
        controller.onKeyUp(RemoteKey.Left, 100)
        assertNull(controller.nextDeadlineMs)
        assertEquals(listOf(Media(MediaAction.SeekBy(10))), controller.onKeyDown(RemoteKey.Right, 200).commands)
    }

    @Test
    fun `held right repeats every interval and steps up to 30 s after 2 s`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Right, 0)
        // Auto-repeat DOWNs never seek; only ticks do.
        assertTrue(controller.onKeyDown(RemoteKey.Right, 50, isRepeat = true).commands.isEmpty())

        assertEquals(InputTuning.SEEK_REPEAT_DELAY_MS, controller.nextDeadlineMs)
        assertTrue(controller.onTick(InputTuning.SEEK_REPEAT_DELAY_MS - 1).isEmpty())

        var t = InputTuning.SEEK_REPEAT_DELAY_MS
        val steps = mutableListOf<Int>()
        while (t <= 3_000) {
            controller.onTick(t).forEach { steps += ((it as Media).action as MediaAction.SeekBy).seconds }
            t = controller.nextDeadlineMs!!
        }
        // 500, 900, 1300, 1700 ms -> 10 s; 2100, 2500, 2900 ms -> 30 s.
        assertEquals(listOf(10, 10, 10, 10, 30, 30, 30), steps)

        controller.onKeyUp(RemoteKey.Right, t)
        assertNull(controller.nextDeadlineMs)
        assertTrue(controller.onTick(t + 1_000).isEmpty())
    }

    @Test
    fun `a late tick seeks once, not in a burst`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Left, 0)
        val commands = controller.onTick(1_500) // three intervals late
        assertEquals(listOf(Media(MediaAction.SeekBy(-10))), commands)
        assertEquals(1_500 + InputTuning.SEEK_REPEAT_INTERVAL_MS, controller.nextDeadlineMs)
    }

    @Test
    fun `releasing the other direction does not stop a held seek`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Right, 0)
        controller.onKeyUp(RemoteKey.Left, 10)
        assertEquals(InputTuning.SEEK_REPEAT_DELAY_MS, controller.nextDeadlineMs)
    }

    @Test
    fun `up or down switches to the pointer, whose stray key up is ignored`() {
        controller.enterFullscreen()
        val down = controller.onKeyDown(RemoteKey.Down, 0)
        assertEquals(listOf(PointerVisibility(true)), down.commands)
        assertEquals(InputMode.FullscreenPointer, controller.mode)
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Down, 100))
    }

    @Test
    fun `pointer over the video moves and clicks like pointer mode`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Up, 0)
        controller.onKeyUp(RemoteKey.Up, 50)

        assertEquals(listOf(DirectionsChanged(setOf(Direction.Right))), controller.onKeyDown(RemoteKey.Right, 100).commands)
        controller.onKeyUp(RemoteKey.Right, 200)
        controller.onKeyDown(RemoteKey.Ok, 300)
        assertEquals(listOf(Click), controller.onKeyUp(RemoteKey.Ok, 400).commands)
    }

    @Test
    fun `long OK over the video neither clicks nor long-presses`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Up, 0)
        controller.onKeyDown(RemoteKey.Ok, 100)
        assertTrue(controller.onTick(600).isEmpty())
        assertTrue(controller.onKeyUp(RemoteKey.Ok, 900).commands.isEmpty())
    }

    @Test
    fun `back in pointer-over-video returns to video control`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Up, 0)
        controller.onKeyDown(RemoteKey.Left, 10) // moving when Back arrives

        val back = controller.fullscreenPointerBack()
        assertEquals(listOf(DirectionsChanged(emptySet()), PointerVisibility(false)), back)
        assertEquals(InputMode.FullscreenVideo, controller.mode)
    }

    @Test
    fun `fullscreenPointerBack is a no-op in video control (exiting is the caller's job)`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Right, 0)
        assertTrue(controller.fullscreenPointerBack().isEmpty())
        assertEquals(InputMode.FullscreenVideo, controller.mode)
    }

    @Test
    fun `exiting full screen returns to pointer mode and stops seeking`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Right, 0)
        controller.exitFullscreen()
        assertEquals(InputMode.Pointer, controller.mode)
        assertNull(controller.nextDeadlineMs)
        // The Right UP that follows is an orphan in pointer mode.
        assertEquals(KeyResult.ConsumedNoOp, controller.onKeyUp(RemoteKey.Right, 100))
    }

    @Test
    fun `exit full screen outside full screen is a no-op`() {
        assertTrue(controller.exitFullscreen().isEmpty())
        assertEquals(InputMode.Pointer, controller.mode)
    }

    @Test
    fun `switching mode releases held keys first`() {
        controller.onKeyDown(RemoteKey.Left, 0)
        val commands = controller.switchMode(InputMode.Scroll)
        assertEquals(listOf(DirectionsChanged(emptySet())), commands)
        assertEquals(InputMode.Scroll, controller.mode)
    }

    // --- D-pad base mode in full screen ---

    private fun dpadFullscreenController() =
        RemoteInputController(InputMode.DPad, longPressMs = 500).also { it.enterFullscreen() }

    @Test
    fun `dpad full screen - up and down wake the controls and keep video control`() {
        val dpad = dpadFullscreenController()
        // Presses further apart than the pointer window: each one only wakes the controls.
        val gap = InputTuning.WAKE_POINTER_WINDOW_MS + 1
        for ((i, key) in listOf(RemoteKey.Up, RemoteKey.Down).withIndex()) {
            val at = i * gap
            val down = dpad.onKeyDown(key, at)
            assertTrue(down.consumed)
            assertEquals(listOf(WakeControls), down.commands)
            assertEquals(InputMode.FullscreenVideo, dpad.mode)
            assertEquals(KeyResult.ConsumedNoOp, dpad.onKeyUp(key, at + 50))
        }
        assertEquals(KeyResult.ConsumedNoOp, dpad.onKeyDown(RemoteKey.Up, gap + 100, isRepeat = true))
    }

    @Test
    fun `dpad full screen - seek and toggle still work right after up`() {
        val dpad = dpadFullscreenController()
        dpad.onKeyDown(RemoteKey.Up, 0)
        dpad.onKeyUp(RemoteKey.Up, 50)
        assertEquals(listOf(Media(MediaAction.SeekBy(10))), dpad.onKeyDown(RemoteKey.Right, 100).commands)
        dpad.onKeyUp(RemoteKey.Right, 150)
        assertEquals(listOf(Media(MediaAction.TogglePlay)), dpad.onKeyDown(RemoteKey.Ok, 200).commands)
    }

    @Test
    fun `base mode at key time decides what up does in full screen`() {
        val dpad = dpadFullscreenController()
        dpad.setDPadMode(false)
        assertEquals(
            listOf(PointerVisibility(true)),
            dpad.onKeyDown(RemoteKey.Up, 0).commands,
        )
        assertEquals(InputMode.FullscreenPointer, dpad.mode)

        controller.enterFullscreen()
        controller.setDPadMode(true)
        assertEquals(listOf(WakeControls), controller.onKeyDown(RemoteKey.Up, 0).commands)
        assertEquals(InputMode.FullscreenVideo, controller.mode)
    }

    // --- The pointer fading out over a full-screen video ---

    @Test
    fun `pointer fading out returns the arrows to the video`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Up, 0)
        controller.onKeyUp(RemoteKey.Up, 50)
        assertEquals(InputMode.FullscreenPointer, controller.mode)

        controller.fullscreenPointerFaded()
        assertEquals(InputMode.FullscreenVideo, controller.mode)
        assertEquals(listOf(Media(MediaAction.SeekBy(-10))), controller.onKeyDown(RemoteKey.Left, 100).commands)
        controller.onKeyUp(RemoteKey.Left, 150)
        assertEquals(listOf(Media(MediaAction.TogglePlay)), controller.onKeyDown(RemoteKey.Ok, 200).commands)
    }

    @Test
    fun `pointer fading out also works after the menu switched the base mode`() {
        val dpad = dpadFullscreenController()
        dpad.setDPadMode(false)
        dpad.onKeyDown(RemoteKey.Up, 0)
        dpad.onKeyUp(RemoteKey.Up, 50)
        dpad.fullscreenPointerFaded()
        assertEquals(InputMode.FullscreenVideo, dpad.mode)
        assertEquals(listOf(Media(MediaAction.SeekBy(10))), dpad.onKeyDown(RemoteKey.Right, 100).commands)
    }

    @Test
    fun `pointer fading out is a no-op outside the full-screen pointer`() {
        for (mode in listOf(InputMode.Pointer, InputMode.DPad, InputMode.Scroll)) {
            val c = RemoteInputController(mode)
            assertTrue(c.fullscreenPointerFaded().isEmpty())
            assertEquals(mode, c.mode)
        }
        controller.enterFullscreen()
        assertTrue(controller.fullscreenPointerFaded().isEmpty())
        assertEquals(InputMode.FullscreenVideo, controller.mode)
    }

    @Test
    fun `pointer fading out is ignored while an arrow or OK is held`() {
        controller.enterFullscreen()
        controller.onKeyDown(RemoteKey.Up, 0)
        controller.onKeyUp(RemoteKey.Up, 50)
        controller.onKeyDown(RemoteKey.Right, 100)
        assertTrue(controller.fullscreenPointerFaded().isEmpty())
        assertEquals(InputMode.FullscreenPointer, controller.mode)
        controller.onKeyUp(RemoteKey.Right, 150)

        controller.onKeyDown(RemoteKey.Ok, 200)
        assertTrue(controller.fullscreenPointerFaded().isEmpty())
        assertEquals(InputMode.FullscreenPointer, controller.mode)
    }

    // --- D-pad video control: a second Up/Down shows the pointer ---

    @Test
    fun `dpad full screen - a second up or down while the controls show brings the pointer`() {
        for (second in listOf(RemoteKey.Up, RemoteKey.Down)) {
            val dpad = dpadFullscreenController()
            assertEquals(listOf(WakeControls), dpad.onKeyDown(RemoteKey.Up, 0).commands)
            dpad.onKeyUp(RemoteKey.Up, 50)
            val again = dpad.onKeyDown(second, InputTuning.WAKE_POINTER_WINDOW_MS)
            assertEquals(listOf(PointerVisibility(true)), again.commands)
            assertEquals(InputMode.FullscreenPointer, dpad.mode)
            // Its UP arrives in FullscreenPointer without a DOWN and moves nothing.
            assertEquals(KeyResult.ConsumedNoOp, dpad.onKeyUp(second, InputTuning.WAKE_POINTER_WINDOW_MS + 50))
        }
    }

    @Test
    fun `dpad full screen - after the pointer fades the next up only wakes again`() {
        val dpad = dpadFullscreenController()
        dpad.onKeyDown(RemoteKey.Up, 0)
        dpad.onKeyUp(RemoteKey.Up, 50)
        dpad.onKeyDown(RemoteKey.Down, 500)
        dpad.onKeyUp(RemoteKey.Down, 550)
        assertEquals(InputMode.FullscreenPointer, dpad.mode)

        dpad.fullscreenPointerFaded()
        assertEquals(InputMode.FullscreenVideo, dpad.mode)
        assertEquals(listOf(WakeControls), dpad.onKeyDown(RemoteKey.Up, 1_000).commands)
        assertEquals(InputMode.FullscreenVideo, dpad.mode)
    }

    @Test
    fun `dpad full screen - back from the pointer returns to video control and a new wake window`() {
        val dpad = dpadFullscreenController()
        dpad.onKeyDown(RemoteKey.Up, 0)
        dpad.onKeyDown(RemoteKey.Up, 100)
        assertEquals(InputMode.FullscreenPointer, dpad.mode)
        assertEquals(listOf(PointerVisibility(false)), dpad.fullscreenPointerBack())
        assertEquals(listOf(WakeControls), dpad.onKeyDown(RemoteKey.Down, 200).commands)
    }

    // --- Page-filling player (D-pad mode, no real full screen) ---

    @Test
    fun `page player - dpad mode gives the remote to the video like full screen`() {
        val dpad = dpadController()
        assertEquals(listOf(PointerVisibility(false)), dpad.enterPagePlayer())
        assertTrue(dpad.isPagePlayer)
        assertEquals(InputMode.FullscreenVideo, dpad.mode)
        // OK plays/pauses on UP here: holding it must be able to switch to the pointer.
        assertEquals(KeyResult.ConsumedNoOp, dpad.onKeyDown(RemoteKey.Ok, 0))
        assertEquals(listOf(Media(MediaAction.TogglePlay)), dpad.onKeyUp(RemoteKey.Ok, 50).commands)
        assertEquals(listOf(Media(MediaAction.SeekBy(10))), dpad.onKeyDown(RemoteKey.Right, 100).commands)
        dpad.onKeyUp(RemoteKey.Right, 150)
        assertEquals(listOf(WakeControls), dpad.onKeyDown(RemoteKey.Up, 200).commands)
        dpad.onKeyUp(RemoteKey.Up, 250)
        assertEquals(listOf(PointerVisibility(true)), dpad.onKeyDown(RemoteKey.Down, 300).commands)
        assertEquals(InputMode.FullscreenPointer, dpad.mode)
        assertTrue(dpad.isPagePlayer)
    }

    @Test
    fun `isKeyHeld - true while OK or an arrow is down, in every mode`() {
        val dpad = dpadController()
        assertFalse(dpad.isKeyHeld)
        dpad.onKeyDown(RemoteKey.Ok, 0)
        assertTrue(dpad.isKeyHeld)
        dpad.onKeyUp(RemoteKey.Ok, 50)
        assertFalse(dpad.isKeyHeld)
        dpad.onKeyDown(RemoteKey.Down, 100)
        assertTrue(dpad.isKeyHeld)
        dpad.onKeyUp(RemoteKey.Down, 150)
        assertFalse(dpad.isKeyHeld)
        dpad.enterPagePlayer()
        dpad.onKeyDown(RemoteKey.Ok, 200)
        assertTrue(dpad.isKeyHeld)
        dpad.onKeyUp(RemoteKey.Ok, 250)
        assertFalse(dpad.isKeyHeld)
        dpad.onKeyDown(RemoteKey.Right, 260) // a held seek
        assertTrue(dpad.isKeyHeld)
        dpad.onKeyUp(RemoteKey.Right, 270)
        assertFalse(dpad.isKeyHeld)
        controller.onKeyDown(RemoteKey.Left, 300) // Pointer mode
        assertTrue(controller.isKeyHeld)
        controller.onKeyUp(RemoteKey.Left, 350)
        assertFalse(controller.isKeyHeld)
    }

    @Test
    fun `page player - only entered from dpad mode`() {
        assertTrue(controller.enterPagePlayer().isEmpty()) // Pointer mode
        assertEquals(InputMode.Pointer, controller.mode)
        val dpad = dpadFullscreenController() // real full screen already
        assertTrue(dpad.enterPagePlayer().isEmpty())
        assertFalse(dpad.isPagePlayer)
    }

    @Test
    fun `page player - exit returns to dpad, also from the pointer`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        dpad.onKeyDown(RemoteKey.Up, 0)
        dpad.onKeyDown(RemoteKey.Up, 100)
        assertEquals(InputMode.FullscreenPointer, dpad.mode)
        dpad.exitPagePlayer()
        assertEquals(InputMode.DPad, dpad.mode)
        assertFalse(dpad.isPagePlayer)
        assertTrue(dpad.exitPagePlayer().isEmpty())
    }

    @Test
    fun `page player - back dismisses it and it stays dismissed until allowed again`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        assertEquals(emptyList<InputCommand>(), dpad.dismissPagePlayer())
        assertEquals(InputMode.DPad, dpad.mode)
        assertFalse(dpad.isPagePlayer)
        assertTrue(dpad.pagePlayerDismissed)
        // The next video report must not put the user back into video control.
        assertTrue(dpad.enterPagePlayer().isEmpty())
        assertEquals(InputMode.DPad, dpad.mode)

        dpad.allowPagePlayer()
        assertFalse(dpad.pagePlayerDismissed)
        assertEquals(listOf(PointerVisibility(false)), dpad.enterPagePlayer())
        assertTrue(dpad.isPagePlayer)
    }

    @Test
    fun `page player - dismiss is a no-op outside it`() {
        val dpad = dpadController()
        assertTrue(dpad.dismissPagePlayer().isEmpty())
        assertFalse(dpad.pagePlayerDismissed)
        val fullscreen = dpadFullscreenController()
        assertTrue(fullscreen.dismissPagePlayer().isEmpty())
        assertEquals(InputMode.FullscreenVideo, fullscreen.mode)
    }

    @Test
    fun `page player - real full screen ending does not end it, and real full screen takes over`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        assertTrue(dpad.exitFullscreen().isEmpty())
        assertEquals(InputMode.FullscreenVideo, dpad.mode)

        dpad.enterFullscreen()
        assertFalse(dpad.isPagePlayer)
        dpad.exitFullscreen()
        assertEquals(InputMode.DPad, dpad.mode)
    }

    @Test
    fun `page player - turning dpad mode off ends it and switches to the pointer`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        assertEquals(listOf(ModeChanged(InputMode.Pointer)), dpad.setDPadMode(false))
        assertEquals(InputMode.Pointer, dpad.mode)
        assertFalse(dpad.isPagePlayer)
    }

    @Test
    fun `page player - hold OK switches to the pointer like in dpad mode`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        dpad.onKeyDown(RemoteKey.Ok, 0)
        assertEquals(listOf(PointerModeChosen, ModeChanged(InputMode.Pointer)), dpad.onTick(500))
        assertEquals(InputMode.Pointer, dpad.mode)
        assertFalse(dpad.isPagePlayer)
        // The UP of the same press arrives in pointer mode and does nothing.
        assertTrue(dpad.onKeyUp(RemoteKey.Ok, 700).commands.isEmpty())
        // The pointer is now the base mode: full screen returns to it.
        dpad.enterFullscreen()
        dpad.exitFullscreen()
        assertEquals(InputMode.Pointer, dpad.mode)
    }

    @Test
    fun `page player - a late OK up with a long timestamp switches to the pointer`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        dpad.onKeyDown(RemoteKey.Ok, 0)
        assertEquals(listOf(PointerModeChosen, ModeChanged(InputMode.Pointer)), dpad.onKeyUp(RemoteKey.Ok, 600).commands)
        assertFalse(dpad.isPagePlayer)
    }

    @Test
    fun `page player - hold OK on the player's buttons switches to the pointer`() {
        val dpad = dpadController()
        dpad.enterPagePlayer()
        dpad.onKeyDown(RemoteKey.Up, 0)
        dpad.onKeyUp(RemoteKey.Up, 50)
        dpad.enterPlayerRing()
        assertEquals(InputMode.PlayerRing, dpad.mode)
        dpad.onKeyDown(RemoteKey.Ok, 100)
        assertEquals(listOf(PointerModeChosen, ModeChanged(InputMode.Pointer)), dpad.onTick(600))
        assertEquals(InputMode.Pointer, dpad.mode)
        assertFalse(dpad.isPagePlayer)
    }

    @Test
    fun `real full screen - OK still plays and pauses on key down`() {
        val dpad = dpadFullscreenController()
        assertEquals(listOf(Media(MediaAction.TogglePlay)), dpad.onKeyDown(RemoteKey.Ok, 0).commands)
        assertNull(dpad.nextDeadlineMs)
        assertEquals(KeyResult.ConsumedNoOp, dpad.onKeyUp(RemoteKey.Ok, 900))
    }

    @Test
    fun `page player - a dismissal given at creation is kept`() {
        val dpad = RemoteInputController(InputMode.DPad, longPressMs = 500, pagePlayerDismissed = true)
        assertTrue(dpad.enterPagePlayer().isEmpty())
        dpad.allowPagePlayer()
        assertEquals(listOf(PointerVisibility(false)), dpad.enterPagePlayer())
    }

    // --- The ring on the player's buttons (D-pad base, video control) ---

    private fun playerRingController() = dpadFullscreenController().also {
        it.onKeyDown(RemoteKey.Up, 0)
        it.onKeyUp(RemoteKey.Up, 50)
        it.enterPlayerRing()
    }

    @Test
    fun `player ring - arrows move the ring and OK presses on key up`() {
        val ring = playerRingController()
        assertEquals(InputMode.PlayerRing, ring.mode)
        assertEquals(listOf(SpatialMove(Direction.Right, false)), ring.onKeyDown(RemoteKey.Right, 100).commands)
        ring.onKeyUp(RemoteKey.Right, 150)
        assertEquals(listOf(SpatialMove(Direction.Up, false)), ring.onKeyDown(RemoteKey.Up, 200).commands)
        ring.onKeyUp(RemoteKey.Up, 250)
        assertEquals(KeyResult.ConsumedNoOp, ring.onKeyDown(RemoteKey.Ok, 300))
        assertEquals(listOf(SpatialActivate), ring.onKeyUp(RemoteKey.Ok, 350).commands)
    }

    @Test
    fun `player ring - a long OK still presses and never switches to the pointer`() {
        val ring = playerRingController()
        ring.onKeyDown(RemoteKey.Ok, 100)
        assertTrue(ring.onTick(700).isEmpty())
        assertEquals(listOf(SpatialActivate), ring.onKeyUp(RemoteKey.Ok, 900).commands)
        assertEquals(InputMode.PlayerRing, ring.mode)
    }

    @Test
    fun `player ring - back and idle return to video control`() {
        val ring = playerRingController()
        assertTrue(ring.fullscreenPointerBack().isEmpty())
        assertEquals(InputMode.FullscreenVideo, ring.mode)
        assertEquals(listOf(Media(MediaAction.SeekBy(10))), ring.onKeyDown(RemoteKey.Right, 100).commands)
        ring.onKeyUp(RemoteKey.Right, 150)

        ring.onKeyDown(RemoteKey.Down, 10_000)
        ring.onKeyUp(RemoteKey.Down, 10_050)
        ring.enterPlayerRing()
        ring.playerRingIdle()
        assertEquals(InputMode.FullscreenVideo, ring.mode)
        assertEquals(listOf(Media(MediaAction.TogglePlay)), ring.onKeyDown(RemoteKey.Ok, 10_100).commands)
    }

    @Test
    fun `player ring - idle is ignored while a key is held`() {
        val ring = playerRingController()
        ring.onKeyDown(RemoteKey.Left, 100)
        assertTrue(ring.playerRingIdle().isEmpty())
        assertEquals(InputMode.PlayerRing, ring.mode)
        ring.onKeyUp(RemoteKey.Left, 150)
        ring.onKeyDown(RemoteKey.Ok, 200)
        assertTrue(ring.playerRingIdle().isEmpty())
    }

    @Test
    fun `player ring - only entered from D-pad video control`() {
        assertTrue(controller.enterPlayerRing().isEmpty()) // Pointer mode
        controller.enterFullscreen() // Pointer base
        assertTrue(controller.enterPlayerRing().isEmpty())
        assertTrue(dpadController().enterPlayerRing().isEmpty()) // D-pad, no video
    }

    @Test
    fun `player ring - leaving full screen or the page player ends it`() {
        val ring = playerRingController()
        ring.exitFullscreen()
        assertEquals(InputMode.DPad, ring.mode)

        val page = dpadController()
        page.enterPagePlayer()
        page.onKeyDown(RemoteKey.Up, 0)
        page.enterPlayerRing()
        assertEquals(InputMode.PlayerRing, page.mode)
        page.exitPagePlayer()
        assertEquals(InputMode.DPad, page.mode)
    }

    @Test
    fun `player ring counts as video control`() {
        assertTrue(InputMode.PlayerRing.isFullscreen)
    }
}
