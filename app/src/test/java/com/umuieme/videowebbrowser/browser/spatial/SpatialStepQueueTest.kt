package com.umuieme.videowebbrowser.browser.spatial

import com.umuieme.videowebbrowser.input.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpatialStepQueueTest {

    private val queue = SpatialStepQueue(repeatIntervalMs = 100)

    @Test
    fun `an idle offer starts at once`() {
        assertEquals(Direction.Down, queue.offer(Direction.Down, isRepeat = false, nowMs = 0)?.direction)
    }

    @Test
    fun `an offer while a step is in flight waits, and the newest replaces the older`() {
        val first = queue.offer(Direction.Down, false, 0)!!
        assertNull(queue.offer(Direction.Left, false, 10))
        assertNull(queue.offer(Direction.Right, false, 20))
        val next = queue.onStepFinished(first.id, 30)
        assertEquals(Direction.Right, next?.direction)
        assertNull(queue.onStepFinished(next!!.id, 40))
    }

    @Test
    fun `fast repeats are dropped, slow ones accepted, first presses never`() {
        val first = queue.offer(Direction.Down, false, 0)!!
        queue.onStepFinished(first.id, 10)
        assertNull(queue.offer(Direction.Down, isRepeat = true, nowMs = 50))
        assertTrue(queue.offer(Direction.Down, isRepeat = true, nowMs = 120) != null)
        val pressed = SpatialStepQueue(repeatIntervalMs = 100)
        val a = pressed.offer(Direction.Up, false, 0)!!
        pressed.onStepFinished(a.id, 1)
        assertTrue(pressed.offer(Direction.Left, false, 2) != null)
    }

    @Test
    fun `a timed-out step frees the queue and a late finish is ignored`() {
        val first = queue.offer(Direction.Down, false, 0)!!
        queue.offer(Direction.Up, false, 10)
        val next = queue.onTimeout(first.id, 400)
        assertEquals(Direction.Up, next?.direction)
        assertFalse(queue.isInFlight(first.id))
        assertNull(queue.onStepFinished(first.id, 410))
        assertTrue(queue.isInFlight(next!!.id))
    }

    @Test
    fun `a late answer is still the latest until a newer step starts or the queue is cleared`() {
        val slow = queue.offer(Direction.Down, false, 0)!!
        assertNull(queue.onTimeout(slow.id, 400))
        assertTrue("nothing newer started: its late answer still counts", queue.isLatest(slow.id))
        val newer = queue.offer(Direction.Down, false, 500)!!
        assertFalse(queue.isLatest(slow.id))
        assertTrue(queue.isLatest(newer.id))
        queue.clear()
        assertFalse(queue.isLatest(newer.id))
    }
}
