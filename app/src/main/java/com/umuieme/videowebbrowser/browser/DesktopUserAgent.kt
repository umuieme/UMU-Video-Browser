package com.umuieme.videowebbrowser.browser

/**
 * Builds the "Desktop site" user agent: desktop Chrome on Linux. Linux x86_64 is the closest truth
 * for this WebView's software Widevine (L3, like desktop Linux Chrome), so DRM sites don't expect
 * hardware-backed playback. The real Chrome major version is kept so feature detection stays honest.
 */
object DesktopUserAgent {

    private const val FALLBACK_CHROME_MAJOR = "120"
    private val chromeMajor = Regex("""Chrome/(\d+)""")

    /**
     * Turns the WebView's default user agent into a desktop one. Drops `Android`, the device
     * model, `; wv`, `Version/4.0` and `Mobile`, which is what sites look at to serve a mobile or
     * TV layout.
     */
    fun from(defaultUa: String): String {
        val major = chromeMajor.find(defaultUa)?.groupValues?.get(1) ?: FALLBACK_CHROME_MAJOR
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$major.0.0.0 Safari/537.36"
    }

    /** The user agent to set, or null for the WebView default when [desktopMode] is off. */
    fun forSettings(desktopMode: Boolean, defaultUa: String): String? =
        if (desktopMode) from(defaultUa) else null
}
