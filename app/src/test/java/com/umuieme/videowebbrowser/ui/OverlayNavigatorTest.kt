package com.umuieme.videowebbrowser.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayNavigatorTest {

    @Test
    fun `hold Back toggles the menu`() {
        assertEquals(AppOverlay.Menu, OverlayNavigator.onHoldBack(AppOverlay.None))
        assertEquals(AppOverlay.None, OverlayNavigator.onHoldBack(AppOverlay.Menu))
    }

    @Test
    fun `hold Back twice returns to no overlay`() {
        val once = OverlayNavigator.onHoldBack(AppOverlay.None)
        assertEquals(AppOverlay.None, OverlayNavigator.onHoldBack(once))
    }

    @Test
    fun `hold Back in Settings goes to the menu`() {
        assertEquals(AppOverlay.Menu, OverlayNavigator.onHoldBack(AppOverlay.Settings))
    }

    @Test
    fun `short Back closes one level`() {
        assertEquals(AppOverlay.Menu, OverlayNavigator.onBack(AppOverlay.Settings))
        assertEquals(AppOverlay.None, OverlayNavigator.onBack(AppOverlay.Menu))
    }

    @Test
    fun `Back with no overlay stays at none`() {
        assertEquals(AppOverlay.None, OverlayNavigator.onBack(AppOverlay.None))
    }

    @Test
    fun `open settings`() {
        assertEquals(AppOverlay.Settings, OverlayNavigator.openSettings())
    }
}
