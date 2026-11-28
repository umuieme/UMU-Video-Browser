package com.umuieme.videowebbrowser.browser.spatial

import com.umuieme.videowebbrowser.input.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpatialNavigatorTest {

    private val anchor = ViewportPoint(0f, 0f)

    private fun rect(l: Float, t: Float, w: Float, h: Float) = SpatialRect(l, t, l + w, t + h)

    private fun snapshot(
        current: SpatialRect?,
        candidates: List<SpatialRect>,
        scroll: ScrollPoint? = null,
    ) = SpatialSnapshot(1000f, 1000f, SpatialSnapshot.Scope.Page, current, candidates, scroll)

    /** 3x3 grid of 100x100 cells, 50 apart: index = row * 3 + column, minus the current cell. */
    private fun grid(currentIndex: Int): Pair<SpatialSnapshot, List<Int>> {
        val cells = (0 until 9).map { rect(100f + (it % 3) * 150f, 100f + (it / 3) * 150f, 100f, 100f) }
        val others = (0 until 9).filter { it != currentIndex }
        return snapshot(cells[currentIndex], others.map { cells[it] }) to others
    }

    private fun gridMove(from: Int, direction: Direction): Int? {
        val (snapshot, others) = grid(from)
        val decision = SpatialNavigator.decide(snapshot, direction, anchor)
        return (decision as? SpatialDecision.Move)?.let { others[it.index] }
    }

    @Test
    fun `from the centre each direction picks the adjacent cell`() {
        assertEquals(1, gridMove(4, Direction.Up))
        assertEquals(7, gridMove(4, Direction.Down))
        assertEquals(3, gridMove(4, Direction.Left))
        assertEquals(5, gridMove(4, Direction.Right))
    }

    @Test
    fun `from a corner the outward directions have nowhere to go`() {
        assertNull(gridMove(0, Direction.Up))
        assertNull(gridMove(0, Direction.Left))
        val (snapshot, _) = grid(0)
        assertEquals(SpatialDecision.Stay, SpatialNavigator.decide(snapshot, Direction.Up, anchor))
        val point = ViewportPoint(0.5f, 0.5f)
        assertEquals(
            SpatialDecision.Scroll(point),
            SpatialNavigator.decide(snapshot.copy(scroll = point), Direction.Up, anchor),
        )
    }

    @Test
    fun `down prefers the item directly below over a nearer diagonal one`() {
        val current = rect(0f, 0f, 100f, 50f)
        val below = rect(0f, 80f, 100f, 50f)
        val diagonal = rect(110f, 55f, 100f, 50f)
        val decision = SpatialNavigator.decide(snapshot(current, listOf(diagonal, below)), Direction.Down, anchor)
        assertEquals(1, (decision as SpatialDecision.Move).index)
    }

    @Test
    fun `right in a row of uneven items picks the vertically overlapping one`() {
        val current = rect(0f, 100f, 100f, 100f)
        val tallButHigher = rect(120f, 0f, 100f, 90f)
        val overlapping = rect(140f, 120f, 100f, 40f)
        val decision = SpatialNavigator.decide(snapshot(current, listOf(tallButHigher, overlapping)), Direction.Right, anchor)
        assertEquals(1, (decision as SpatialDecision.Move).index)
    }

    @Test
    fun `a button inside a card is reached by down from the card`() {
        val card = rect(0f, 0f, 400f, 300f)
        val button = rect(300f, 220f, 80f, 40f)
        val nextCard = rect(0f, 320f, 400f, 300f)
        val decision = SpatialNavigator.decide(snapshot(card, listOf(nextCard, button)), Direction.Down, anchor)
        assertEquals(1, (decision as SpatialDecision.Move).index)
    }

    @Test
    fun `equal scores go to document order`() {
        val current = rect(100f, 0f, 100f, 100f)
        val a = rect(100f, 200f, 100f, 100f)
        val b = rect(100f, 200f, 100f, 100f)
        val decision = SpatialNavigator.decide(snapshot(current, listOf(a, b)), Direction.Down, anchor)
        assertEquals(0, (decision as SpatialDecision.Move).index)
    }

    @Test
    fun `without a highlight the item nearest the anchor is shown`() {
        val a = rect(0f, 0f, 100f, 100f)
        val b = rect(500f, 500f, 100f, 100f)
        assertEquals(
            SpatialDecision.Show(1),
            SpatialNavigator.decide(snapshot(null, listOf(a, b)), Direction.Down, ViewportPoint(0.55f, 0.55f)),
        )
        // In empty space: the closest one.
        assertEquals(
            SpatialDecision.Show(0),
            SpatialNavigator.decide(snapshot(null, listOf(a, b)), Direction.Down, ViewportPoint(0.2f, 0.1f)),
        )
    }

    @Test
    fun `equal distance from the anchor goes to the top-most then left-most`() {
        val topRight = rect(200f, 0f, 100f, 100f)
        val bottomLeft = rect(0f, 200f, 100f, 100f)
        val topLeft = rect(0f, 0f, 100f, 100f)
        val anchorAt = ViewportPoint(0.15f, 0.15f) // inside topLeft only
        assertEquals(
            SpatialDecision.Show(2),
            SpatialNavigator.decide(snapshot(null, listOf(topRight, bottomLeft, topLeft)), Direction.Down, anchorAt),
        )
        val between = ViewportPoint(0.1f, 0.15f)
        val tie = listOf(bottomLeft, rect(0f, 0f, 100f, 100f))
        assertEquals(SpatialDecision.Show(1), SpatialNavigator.decide(snapshot(null, tie), Direction.Down, between))
    }

    @Test
    fun `no highlight and no candidates scrolls or stays`() {
        assertEquals(SpatialDecision.Stay, SpatialNavigator.decide(snapshot(null, emptyList()), Direction.Down, anchor))
        val point = ViewportPoint(0.5f, 0.5f)
        assertEquals(
            SpatialDecision.Scroll(point),
            SpatialNavigator.decide(snapshot(null, emptyList(), point), Direction.Down, anchor),
        )
    }

    @Test
    fun `reveal is set for items near or past the viewport edge only`() {
        val current = rect(100f, 100f, 100f, 100f)
        val cutOff = rect(100f, 950f, 100f, 100f)
        val inMargin = rect(100f, 880f, 100f, 100f)
        val inside = rect(100f, 400f, 100f, 100f)
        fun reveal(target: SpatialRect) =
            (SpatialNavigator.decide(snapshot(current, listOf(target)), Direction.Down, anchor) as SpatialDecision.Move).reveal
        assertEquals(true, reveal(cutOff))
        assertEquals(true, reveal(inMargin))
        assertEquals(false, reveal(inside))
    }

    @Test
    fun `activation point is the centre of the visible part`() {
        assertEquals(ViewportPoint(0.5f, 0.5f), SpatialNavigator.activationPoint(rect(400f, 400f, 200f, 200f), 1000f, 1000f))
        assertEquals(ViewportPoint(0.5f, 0.95f), SpatialNavigator.activationPoint(rect(400f, 900f, 200f, 200f), 1000f, 1000f))
        assertNull(SpatialNavigator.activationPoint(rect(400f, 1200f, 200f, 200f), 1000f, 1000f))
        assertNull(SpatialNavigator.activationPoint(rect(400f, 998f, 200f, 200f), 1000f, 1000f))
    }
}
