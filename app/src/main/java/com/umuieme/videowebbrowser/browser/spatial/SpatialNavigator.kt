package com.umuieme.videowebbrowser.browser.spatial

import com.umuieme.videowebbrowser.input.Direction
import com.umuieme.videowebbrowser.input.InputTuning
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** What one arrow press should do, decided from a [SpatialSnapshot]. */
sealed interface SpatialDecision {
    /** Highlight candidate [index] without it counting as a move (the first press, nothing highlighted yet). */
    data class Show(val index: Int) : SpatialDecision

    /** Move the highlight to candidate [index]; [reveal] asks the page to scroll it into view. */
    data class Move(val index: Int, val reveal: Boolean) : SpatialDecision

    /** Nothing to jump to: scroll at [point] in the pressed direction. */
    data class Scroll(val point: ScrollPoint) : SpatialDecision

    /** Nothing to jump to and nothing to scroll. */
    data object Stay : SpatialDecision
}

/**
 * Picks the next highlighted item using the W3C CSS Spatial Navigation rules. Pure Kotlin: the
 * page script only measures, every decision is made here so it can be unit-tested on the JVM.
 */
object SpatialNavigator {

    /**
     * @param anchor where the highlight, or the pointer, last was; used when nothing is highlighted.
     */
    fun decide(snapshot: SpatialSnapshot, direction: Direction, anchor: ViewportPoint): SpatialDecision {
        val current = snapshot.current ?: return showNearest(snapshot, anchor)
        val index = pickInsider(current, snapshot.candidates, direction)
            ?: pickInNextRow(current, snapshot.candidates, direction)
            ?: pickBeyondEdge(current, snapshot.candidates, direction)
        if (index == null) return scrollOrStay(snapshot)
        return SpatialDecision.Move(index, needsReveal(snapshot.candidates[index], snapshot.vw, snapshot.vh))
    }

    /**
     * Where OK should tap the highlighted [rect]: the centre of its visible part, as fractions of
     * the [vw] x [vh] viewport. Null when too little of it is on screen to tap (OK then only shows
     * the ring).
     */
    fun activationPoint(rect: SpatialRect, vw: Float, vh: Float): ViewportPoint? {
        val visible = rect.visiblePart(vw, vh) ?: return null
        if (visible.width < InputTuning.SPATIAL_MIN_VISIBLE_PX || visible.height < InputTuning.SPATIAL_MIN_VISIBLE_PX) {
            return null
        }
        return ViewportPoint(visible.centreX / vw, visible.centreY / vh)
    }

    /** First press: the item nearest the anchor; top-most, then left-most, on equal distance. */
    private fun showNearest(snapshot: SpatialSnapshot, anchor: ViewportPoint): SpatialDecision {
        val x = anchor.fx * snapshot.vw
        val y = anchor.fy * snapshot.vh
        var best = -1
        var bestDistance = Float.MAX_VALUE
        snapshot.candidates.forEachIndexed { i, rect ->
            val distance = distanceToPoint(rect, x, y)
            val better = best < 0 || distance < bestDistance ||
                (distance == bestDistance && isBefore(rect, snapshot.candidates[best]))
            if (better) {
                best = i
                bestDistance = distance
            }
        }
        return if (best >= 0) SpatialDecision.Show(best) else scrollOrStay(snapshot)
    }

    private fun scrollOrStay(snapshot: SpatialSnapshot): SpatialDecision =
        snapshot.scroll?.let { SpatialDecision.Scroll(it) } ?: SpatialDecision.Stay

    /** 0 when the point is inside the rect. */
    private fun distanceToPoint(rect: SpatialRect, x: Float, y: Float): Float {
        val dx = max(max(rect.l - x, x - rect.r), 0f)
        val dy = max(max(rect.t - y, y - rect.b), 0f)
        return sqrt(dx * dx + dy * dy)
    }

    private fun isBefore(a: SpatialRect, b: SpatialRect): Boolean = a.t < b.t || (a.t == b.t && a.l < b.l)

    /**
     * Rule 1: items overlapping the current one that start in its far half in the pressed
     * direction (a button at the bottom of a card, pressing Down from the card). The one whose
     * edge is nearest wins; ties go to document order.
     *
     * "Far half" rather than "anywhere past the near edge": a search field's clear button sits in
     * the middle of the field's height, so Down from the field goes to the next row and Right
     * reaches the button.
     */
    private fun pickInsider(current: SpatialRect, candidates: List<SpatialRect>, direction: Direction): Int? {
        var best: Int? = null
        var bestAdvance = Float.MAX_VALUE
        candidates.forEachIndexed { i, rect ->
            if (current.overlapArea(rect) <= 0f) return@forEachIndexed
            val inFarHalf = when (direction) {
                Direction.Down -> rect.t > current.centreY
                Direction.Up -> rect.b < current.centreY
                Direction.Right -> rect.l > current.centreX
                Direction.Left -> rect.r < current.centreX
            }
            if (!inFarHalf) return@forEachIndexed
            val advance = when (direction) {
                Direction.Down -> rect.t - current.t
                Direction.Up -> current.b - rect.b
                Direction.Right -> rect.l - current.l
                Direction.Left -> current.r - rect.r
            }
            if (advance > 0f && advance < bestAdvance) {
                best = i
                bestAdvance = advance
            }
        }
        return best
    }

    /**
     * Rule 2, Up and Down only: the next row straight above or below, read like a TV list.
     *
     * Among items past the far edge that share some of the current item's columns, take the
     * nearest one and every item in the same row as it (vertical spans overlapping by at least
     * half the smaller height, so a row with slightly uneven tops is still one row). In that row
     * the item whose shared part starts furthest left wins: under a narrow item that is the one
     * directly below; under a wide one (a search field, a header) it is the left-most item, the
     * start of the row. Remaining ties go to document order.
     *
     * Null when nothing shares a column; [pickBeyondEdge] then scores diagonal items.
     */
    private fun pickInNextRow(current: SpatialRect, candidates: List<SpatialRect>, direction: Direction): Int? {
        if (direction != Direction.Up && direction != Direction.Down) return null
        val down = direction == Direction.Down
        val columnShare = candidates.indices.filter { i ->
            val rect = candidates[i]
            isBeyondEdge(current, rect, direction) && min(current.r, rect.r) - max(current.l, rect.l) > 0f
        }
        if (columnShare.isEmpty()) return null
        val gap = { rect: SpatialRect -> if (down) rect.t - current.b else current.t - rect.b }
        val nearest = candidates[columnShare.minWith(compareBy<Int> { gap(candidates[it]) }.thenBy { it })]
        return columnShare
            .filter { i -> sameRow(nearest, candidates[i]) }
            .minWith(
                compareBy<Int> { max(candidates[it].l, current.l) - current.l }
                    .thenBy { candidates[it].l }
                    .thenBy { it },
            )
    }

    private fun sameRow(a: SpatialRect, b: SpatialRect): Boolean {
        val shared = min(a.b, b.b) - max(a.t, b.t)
        return shared >= Css.SAME_ROW_SHARE * min(a.height, b.height)
    }

    /** Rule 3: items entirely past the current one's far edge, lowest [score] wins, ties to document order. */
    private fun pickBeyondEdge(current: SpatialRect, candidates: List<SpatialRect>, direction: Direction): Int? {
        var best: Int? = null
        var bestScore = Float.MAX_VALUE
        candidates.forEachIndexed { i, rect ->
            if (!isBeyondEdge(current, rect, direction)) return@forEachIndexed
            val score = score(current, rect, direction)
            if (score < bestScore) {
                best = i
                bestScore = score
            }
        }
        return best
    }

    private fun isBeyondEdge(current: SpatialRect, rect: SpatialRect, direction: Direction): Boolean =
        when (direction) {
            Direction.Down -> rect.t >= current.b - Css.EDGE_TOLERANCE_PX
            Direction.Up -> rect.b <= current.t + Css.EDGE_TOLERANCE_PX
            Direction.Right -> rect.l >= current.r - Css.EDGE_TOLERANCE_PX
            Direction.Left -> rect.r <= current.l + Css.EDGE_TOLERANCE_PX
        }

    /** `euclidean + displacement - alignment - sqrt(overlapArea)`, see [Css]. */
    private fun score(current: SpatialRect, rect: SpatialRect, direction: Direction): Float {
        val horizontalMove = direction == Direction.Left || direction == Direction.Right
        val gapX = max(max(rect.l - current.r, current.l - rect.r), 0f)
        val gapY = max(max(rect.t - current.b, current.t - rect.b), 0f)
        val euclidean = sqrt(gapX * gapX + gapY * gapY)

        val orthogonalGap = if (horizontalMove) gapY else gapX
        val orthogonalBias = if (horizontalMove) current.height / 2f else current.width / 2f
        val weight = if (horizontalMove) Css.ORTHOGONAL_WEIGHT_HORIZONTAL else Css.ORTHOGONAL_WEIGHT_VERTICAL
        val displacement = (orthogonalGap + orthogonalBias) * weight

        val projectedOverlap = if (horizontalMove) {
            min(current.b, rect.b) - max(current.t, rect.t)
        } else {
            min(current.r, rect.r) - max(current.l, rect.l)
        }
        val currentSize = if (horizontalMove) current.height else current.width
        val alignment = if (currentSize > 0f) {
            Css.ALIGNMENT_WEIGHT * max(projectedOverlap, 0f) / currentSize
        } else {
            0f
        }
        return euclidean + displacement - alignment - sqrt(current.overlapArea(rect))
    }

    /** True if [rect] isn't fully inside the viewport inset by the reveal margin on every side. */
    private fun needsReveal(rect: SpatialRect, vw: Float, vh: Float): Boolean {
        val marginX = vw * InputTuning.SPATIAL_REVEAL_MARGIN_FRACTION
        val marginY = vh * InputTuning.SPATIAL_REVEAL_MARGIN_FRACTION
        return rect.l < marginX || rect.t < marginY || rect.r > vw - marginX || rect.b > vh - marginY
    }

    /**
     * Constants of the candidate scoring in CSS Spatial Navigation Level 1, section 8.4
     * ("Finding the best candidate", https://drafts.csswg.org/css-nav-1/#select-the-best-candidate).
     */
    private object Css {
        /** Items overlapping the current one's far edge by up to this much still count as beyond it. */
        const val EDGE_TOLERANCE_PX = 1f

        /** Sideways drift is penalised 30x for Left/Right: a row stays a row. */
        const val ORTHOGONAL_WEIGHT_HORIZONTAL = 30f

        /** And 2x for Up/Down: columns are looser than rows. */
        const val ORTHOGONAL_WEIGHT_VERTICAL = 2f

        /** Bonus for lining up with the current item, scaled by the shared share of its size. */
        const val ALIGNMENT_WEIGHT = 5f

        /**
         * Not from the spec: two items are in one row for Up/Down when their vertical spans share
         * at least this fraction of the smaller height.
         */
        const val SAME_ROW_SHARE = 0.5f
    }
}
