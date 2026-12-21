package com.umuieme.videowebbrowser.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {

    private fun version(text: String) = checkNotNull(AppVersion.parse(text))

    @Test
    fun `reads tags and version names`() {
        assertEquals(AppVersion(1, 2, 3), AppVersion.parse("v1.2.3"))
        assertEquals(AppVersion(1, 2, 3), AppVersion.parse("1.2.3"))
        assertEquals(AppVersion(0, 1, 0), AppVersion.parse("0.1.0-debug"))
        assertEquals(AppVersion(0, 0, 0), AppVersion.parse("0.0.0-ci.42"))
    }

    @Test
    fun `anything else is not a version`() {
        listOf("", "nightly", "1.2", "1.2.3.4", "v1.2.x", "99999999999.0.0").forEach { assertNull(it, AppVersion.parse(it)) }
    }

    @Test
    fun `compares by number, not by text`() {
        assertTrue(version("1.10.0") > version("1.9.9"))
        assertTrue(version("2.0.0") > version("1.99.99"))
        assertTrue(version("1.0.1") > version("1.0.0"))
        assertEquals(0, version("v1.0.0").compareTo(version("1.0.0")))
    }
}
