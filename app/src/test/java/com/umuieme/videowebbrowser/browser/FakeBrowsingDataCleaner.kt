package com.umuieme.videowebbrowser.browser

/** [BrowsingDataCleaner] that counts calls and can be told to fail, like a missing WebView provider. */
class FakeBrowsingDataCleaner : BrowsingDataCleaner {
    var cookieClears = 0
        private set
    var cacheClears = 0
        private set

    /** When set, every call throws it instead of counting. */
    var failure: Exception? = null

    override suspend fun clearCookiesAndSiteData() {
        failure?.let { throw it }
        cookieClears++
    }

    override suspend fun clearCache() {
        failure?.let { throw it }
        cacheClears++
    }
}
