package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.input.RemoteKey
import org.junit.Assert.assertEquals
import org.junit.Test

class GridReorderTest {

    // 7 items on 3 columns:  0 1 2 / 3 4 5 / 6  (the last row is partial)
    private val order = listOf(10L, 11, 12, 13, 14, 15, 16)

    private fun move(index: Int, key: RemoteKey, list: List<Long> = order, columns: Int = 3) =
        GridReorder.move(list, index, key, columns)

    @Test
    fun `right moves one place`() {
        assertEquals(listOf(11L, 10, 12, 13, 14, 15, 16) to 1, move(0, RemoteKey.Right))
    }

    @Test
    fun `right at the end does nothing`() {
        assertEquals(order to 6, move(6, RemoteKey.Right))
    }

    @Test
    fun `left moves one place`() {
        assertEquals(listOf(10L, 12, 11, 13, 14, 15, 16) to 1, move(2, RemoteKey.Left))
    }

    @Test
    fun `left at the start does nothing`() {
        assertEquals(order to 0, move(0, RemoteKey.Left))
    }

    @Test
    fun `up moves one row up`() {
        assertEquals(listOf(10L, 14, 11, 12, 13, 15, 16) to 1, move(4, RemoteKey.Up))
    }

    @Test
    fun `up in the first row does nothing`() {
        assertEquals(order to 2, move(2, RemoteKey.Up))
    }

    @Test
    fun `down moves one row down`() {
        assertEquals(listOf(10L, 12, 13, 14, 11, 15, 16) to 4, move(1, RemoteKey.Down))
    }

    @Test
    fun `down into a shorter last row goes to the last place`() {
        // index 5 is in row 1; the row below only has index 6.
        assertEquals(listOf(10L, 11, 12, 13, 14, 16, 15) to 6, move(5, RemoteKey.Down))
    }

    @Test
    fun `down in the last row does nothing`() {
        assertEquals(order to 6, move(6, RemoteKey.Down))
    }

    @Test
    fun `down from the row above a partial row lands on the last item when the column is missing`() {
        // 5 items on 3 columns: 0 1 2 / 3 4. Index 2 down -> last index 4.
        val five = listOf(1L, 2, 3, 4, 5)
        assertEquals(listOf(1L, 2, 4, 5, 3) to 4, move(2, RemoteKey.Down, five))
    }

    @Test
    fun `single item never moves`() {
        val one = listOf(1L)
        for (key in listOf(RemoteKey.Left, RemoteKey.Right, RemoteKey.Up, RemoteKey.Down)) {
            assertEquals(one to 0, move(0, key, one))
        }
    }

    @Test
    fun `empty list is left alone`() {
        assertEquals(emptyList<Long>() to 0, move(0, RemoteKey.Right, emptyList()))
    }

    @Test
    fun `other keys change nothing`() {
        assertEquals(order to 3, move(3, RemoteKey.Ok))
    }

    @Test
    fun `input list is not mutated`() {
        val copy = order.toList()
        move(0, RemoteKey.Right)
        assertEquals(copy, order)
    }
}
