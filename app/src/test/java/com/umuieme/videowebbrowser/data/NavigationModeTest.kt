package com.umuieme.videowebbrowser.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavigationModeTest {

    @Test
    fun `fromStored reads known names and nothing else`() {
        assertEquals(NavigationMode.Pointer, NavigationMode.fromStored("Pointer"))
        assertEquals(NavigationMode.DPad, NavigationMode.fromStored("DPad"))
        assertNull(NavigationMode.fromStored(null))
        assertNull(NavigationMode.fromStored("garbage"))
    }

    @Test
    fun `a site's own mode wins over the default`() {
        assertEquals(NavigationMode.Pointer, NavigationMode.effective(NavigationMode.Pointer, defaultDPad = true))
        assertEquals(NavigationMode.DPad, NavigationMode.effective(NavigationMode.DPad, defaultDPad = false))
    }

    @Test
    fun `a site without a mode follows the default`() {
        assertEquals(NavigationMode.DPad, NavigationMode.effective(null, defaultDPad = true))
        assertEquals(NavigationMode.Pointer, NavigationMode.effective(null, defaultDPad = false))
    }
}
