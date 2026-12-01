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
        assertEquals(NavigationMode.Pointer, NavigationMode.effective(NavigationMode.Pointer, NavigationMode.DPad))
        assertEquals(NavigationMode.DPad, NavigationMode.effective(NavigationMode.DPad, NavigationMode.Pointer))
        assertEquals(NavigationMode.DPad, NavigationMode.effective(NavigationMode.DPad, NavigationMode.DPad))
        assertEquals(NavigationMode.Pointer, NavigationMode.effective(NavigationMode.Pointer, NavigationMode.Pointer))
    }

    @Test
    fun `a site without a mode follows the default`() {
        assertEquals(NavigationMode.DPad, NavigationMode.effective(null, NavigationMode.DPad))
        assertEquals(NavigationMode.Pointer, NavigationMode.effective(null, NavigationMode.Pointer))
    }
}
