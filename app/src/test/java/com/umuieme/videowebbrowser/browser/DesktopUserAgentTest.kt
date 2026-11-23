package com.umuieme.videowebbrowser.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopUserAgentTest {

    private val tvUa = "Mozilla/5.0 (Linux; Android 12; Smart TV Build/STT1.220903.001; wv) " +
        "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.6778.135 Safari/537.36"
    private val phoneUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"
    private val noChromeUa = "Mozilla/5.0 (Linux; Android 12; Smart TV) AppleWebKit/537.36 (KHTML, like Gecko)"

    private fun assertDesktop(ua: String, major: String) {
        assertTrue(ua.contains("X11; Linux x86_64"))
        assertTrue(ua.contains("Chrome/$major.0.0.0"))
        for (leftover in listOf("Android", "wv", "Mobile", "Version/4.0")) {
            assertFalse("still contains $leftover: $ua", ua.contains(leftover))
        }
    }

    @Test
    fun `TV user agent becomes desktop Chrome`() = assertDesktop(DesktopUserAgent.from(tvUa), "131")

    @Test
    fun `phone user agent becomes desktop Chrome`() = assertDesktop(DesktopUserAgent.from(phoneUa), "131")

    @Test
    fun `missing Chrome token falls back to a fixed major version`() =
        assertDesktop(DesktopUserAgent.from(noChromeUa), "120")

    @Test
    fun `desktop mode off means the WebView default`() {
        assertNull(DesktopUserAgent.forSettings(false, tvUa))
        assertDesktop(DesktopUserAgent.forSettings(true, tvUa)!!, "131")
    }
}
