package com.umuieme.videowebbrowser.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Clears the data WebView keeps. Both calls throw if the system WebView provider is missing or
 * updating; the caller reports that as a failure instead of crashing.
 */
interface BrowsingDataCleaner {

    /** Removes all cookies, localStorage, IndexedDB and service-worker storage. */
    suspend fun clearCookiesAndSiteData()

    /** Removes the HTTP cache shared by all WebViews of the app. */
    suspend fun clearCache()
}

/**
 * The real cleaner. WebView APIs are main-thread only, so both calls switch to
 * [Dispatchers.Main].
 */
class WebViewDataCleaner(private val appContext: Context) : BrowsingDataCleaner {

    override suspend fun clearCookiesAndSiteData() = withContext(Dispatchers.Main) {
        val cookies = CookieManager.getInstance()
        suspendCancellableCoroutine { continuation ->
            cookies.removeAllCookies { continuation.resume(Unit) }
        }
        cookies.flush()
        WebStorage.getInstance().deleteAllData()
    }

    /**
     * The HTTP cache is shared by every WebView of the app but only reachable through an
     * instance, and over Home there is none, so a throwaway one is created and destroyed.
     */
    override suspend fun clearCache() = withContext(Dispatchers.Main) {
        val webView = WebView(appContext)
        try {
            webView.clearCache(true)
        } finally {
            webView.destroy()
        }
    }
}
