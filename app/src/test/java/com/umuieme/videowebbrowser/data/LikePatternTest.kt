package com.umuieme.videowebbrowser.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LikePatternTest {

    @Test
    fun `plain text is wrapped in wildcards`() {
        assertEquals("%cats%", LikePattern.contains("cats"))
    }

    @Test
    fun `wildcards and the escape character are escaped`() {
        assertEquals("%50\\%\\_off\\\\%", LikePattern.contains("50%_off\\"))
    }

    @Test
    fun `an empty query matches everything`() {
        assertEquals("%%", LikePattern.contains(""))
    }
}
