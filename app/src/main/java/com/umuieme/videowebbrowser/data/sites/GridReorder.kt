package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.input.RemoteKey

/** Moving one tile around the home grid with the arrow keys. Pure Kotlin. */
object GridReorder {

    /**
     * Moves the item at [index] one step in [direction] on a grid with [columns] columns.
     * Left and Right move one place and stop at the ends. Up moves one row up (nothing in the
     * first row). Down moves one row down, or to the last place when the row below is shorter
     * (nothing in the last row). Other keys change nothing.
     *
     * @return the new order and the item's new index.
     */
    fun move(order: List<Long>, index: Int, direction: RemoteKey, columns: Int): Pair<List<Long>, Int> {
        val last = order.lastIndex
        val target = when (direction) {
            RemoteKey.Left -> index - 1
            RemoteKey.Right -> index + 1
            RemoteKey.Up -> index - columns
            RemoteKey.Down -> if (index / columns < last / columns) minOf(index + columns, last) else index
            else -> index
        }
        if (index !in 0..last || target !in 0..last || target == index) return order to index
        val moved = order.toMutableList()
        moved.add(target, moved.removeAt(index))
        return moved to target
    }
}
