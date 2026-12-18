package com.umuieme.videowebbrowser.browser

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Installs click-shield.js, which hides invisible ad click catchers, in every frame of one
 * WebView while "Block ads" is on. A document-start script, so it is in place before the page's
 * own scripts; there is no `evaluateJavascript`, so a change applies from the next page load,
 * like the ad list. Without document-start script support the shield is simply off.
 *
 * One instance per WebView. Main thread only.
 */
class ClickShield(private val pageScripts: PageScripts) {

    private var scriptHandler: ScriptHandler? = null

    /** Idempotent: installs the script when [enabled] and not yet installed, removes it when disabled. */
    fun setEnabled(webView: WebView, enabled: Boolean) {
        if (!enabled) {
            release()
            return
        }
        if (scriptHandler != null || !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        scriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, pageScripts.clickShield, setOf("*"))
    }

    /** Drops the script handler. */
    fun release() {
        scriptHandler?.remove()
        scriptHandler = null
    }
}
