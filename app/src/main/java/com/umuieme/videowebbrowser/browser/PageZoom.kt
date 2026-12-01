package com.umuieme.videowebbrowser.browser

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Keeps one WebView's page zoom applied (see zoom.js). Two parts:
 * - a document-start script, so every *new* document is zoomed before its first paint (no flash
 *   at 100 %), replaced on each change and not installed at all at 100 %;
 * - `evaluateJavascript` for the page that is showing now, so a change is instant.
 *
 * If the installed WebView has no document-start scripts, zoom is re-applied from
 * [onPageFinished] instead (a brief flash at 100 % on each page, but still zoomed).
 *
 * One instance per WebView. Main thread only.
 */
class PageZoom(private val pageScripts: PageScripts) {

    private var scriptHandler: ScriptHandler? = null
    private var percent = DEFAULT_PERCENT
    private var webView: WebView? = null

    /** Applies [percent] to the current page and to every page loaded afterwards. */
    fun apply(webView: WebView, percent: Int) {
        this.webView = webView
        this.percent = percent
        scriptHandler?.remove()
        scriptHandler = null
        val script = pageScripts.zoom(percent)
        if (percent != DEFAULT_PERCENT && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            scriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
        }
        webView.evaluateJavascript(script, null)
    }

    /** Fallback only: re-applies zoom on a page the document-start script couldn't cover. */
    fun onPageFinished() {
        val view = webView ?: return
        if (percent != DEFAULT_PERCENT && !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            view.evaluateJavascript(pageScripts.zoom(percent), null)
        }
    }

    /** Drops the script handler and the WebView reference. */
    fun release() {
        scriptHandler?.remove()
        scriptHandler = null
        webView = null
    }

    private companion object {
        const val DEFAULT_PERCENT = 100
    }
}
