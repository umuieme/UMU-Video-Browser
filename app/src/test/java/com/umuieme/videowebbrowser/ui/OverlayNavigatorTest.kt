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

    private val screens = listOf(AppOverlay.Settings, AppOverlay.AddressBar, AppOverlay.Bookmarks, AppOverlay.History)

    @Test
    fun `short Back from every screen goes to the menu`() {
        screens.forEach { assertEquals(it.name, AppOverlay.Menu, OverlayNavigator.onBack(it)) }
    }

    @Test
    fun `hold Back from every screen goes to the menu`() {
        screens.forEach { assertEquals(it.name, AppOverlay.Menu, OverlayNavigator.onHoldBack(it)) }
    }

    @Test
    fun `the menu opens every screen`() {
        screens.forEach { assertEquals(it, OverlayNavigator.open(it)) }
    }

    @Test
    fun `the update screen closes to Settings, or to the menu on hold Back`() {
        assertEquals(AppOverlay.Settings, OverlayNavigator.onBack(AppOverlay.Update))
        assertEquals(AppOverlay.Menu, OverlayNavigator.onHoldBack(AppOverlay.Update))
    }
}
