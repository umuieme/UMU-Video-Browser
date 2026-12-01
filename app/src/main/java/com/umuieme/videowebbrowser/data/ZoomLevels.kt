package com.umuieme.videowebbrowser.data

import kotlin.math.abs

/** The fixed page zoom steps (Chrome's), as percentages. Pure, so it can be unit-tested. */
object ZoomLevels {
    val LEVELS: List<Int> = listOf(50, 67, 75, 80, 90, 100, 110, 125, 150, 175, 200)
    const val DEFAULT = 100

    /** The next larger level, or [percent] itself (snapped) at the top. */
    fun next(percent: Int): Int {
        val snapped = snap(percent)
        return LEVELS.getOrElse(LEVELS.indexOf(snapped) + 1) { snapped }
    }

    /** The next smaller level, or [percent] itself (snapped) at the bottom. */
    fun previous(percent: Int): Int {
        val snapped = snap(percent)
        return LEVELS.getOrElse(LEVELS.indexOf(snapped) - 1) { snapped }
    }

    /** The level nearest to [percent]; out-of-range values land on the nearest end. */
    fun snap(percent: Int): Int = LEVELS.minBy { abs(it - percent) }

    fun canZoomIn(percent: Int): Boolean = snap(percent) < LEVELS.last()

    fun canZoomOut(percent: Int): Boolean = snap(percent) > LEVELS.first()
}
