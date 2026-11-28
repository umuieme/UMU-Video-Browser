package com.umuieme.videowebbrowser.browser

import android.annotation.SuppressLint
import android.webkit.WebSettings
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * Glue for the "Force dark websites" setting.
 *
 * With targetSdk 33 or higher the old `setForceDark` does nothing; WebView instead darkens pages
 * that have no dark style of their own when algorithmic darkening is allowed. That only takes
 * effect while the app theme is marked dark (`android:isLightTheme="false"` in themes.xml), and
 * WebView reports the same attribute to pages as `prefers-color-scheme`. So every page is told
 * that dark is preferred, and this setting only adds darkening for pages that ignore it.
 *
 * See https://developer.android.com/develop/ui/views/theming/darktheme#web-content
 */
object WebDarkening {

    /**
     * True when the installed WebView can darken pages. Depends on the WebView version, not the
     * Android version. A missing or updating WebView provider counts as unsupported.
     */
    fun isSupported(): Boolean =
        runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) }.getOrDefault(false)

    /** Allows or forbids darkening for [settings]; does nothing where [isSupported] is false. */
    // Lint can't see that isSupported() is the feature check.
    @SuppressLint("RequiresFeature")
    fun apply(settings: WebSettings, enabled: Boolean) {
        if (isSupported()) WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, enabled)
    }
}
