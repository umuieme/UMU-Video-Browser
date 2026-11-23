package com.umuieme.videowebbrowser.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomLevelsTest {

    @Test
    fun `next and previous walk through the levels`() {
        assertEquals(110, ZoomLevels.next(100))
        assertEquals(125, ZoomLevels.next(110))
        assertEquals(90, ZoomLevels.previous(100))
        assertEquals(67, ZoomLevels.previous(75))
    }

    @Test
    fun `next and previous stay at the ends`() {
        assertEquals(200, ZoomLevels.next(200))
        assertEquals(50, ZoomLevels.previous(50))
    }

    @Test
    fun `snap keeps known levels and picks the nearest otherwise`() {
        assertEquals(100, ZoomLevels.snap(100))
        assertEquals(50, ZoomLevels.snap(33))
        assertEquals(100, ZoomLevels.snap(101))
        assertEquals(200, ZoomLevels.snap(999))
        assertEquals(50, ZoomLevels.snap(-5))
        assertEquals(50, ZoomLevels.snap(0))
    }

    @Test
    fun `zoom in and out availability follows the ends`() {
        assertFalse(ZoomLevels.canZoomOut(50))
        assertTrue(ZoomLevels.canZoomIn(50))
        assertFalse(ZoomLevels.canZoomIn(200))
        assertTrue(ZoomLevels.canZoomOut(200))
        assertTrue(ZoomLevels.canZoomIn(100) && ZoomLevels.canZoomOut(100))
    }
}
