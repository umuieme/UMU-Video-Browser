package com.umuieme.videowebbrowser.data.sites

/** When a newly received icon replaces the stored one. Pure Kotlin. */
object FaviconRules {

    /**
     * True when there is no stored icon, or the new one is at least as wide. So a 16 px icon never
     * replaces a 192 px one, but a changed icon of the same size does.
     */
    fun shouldReplace(newWidth: Int, storedWidth: Int?): Boolean =
        newWidth > 0 && (storedWidth == null || newWidth >= storedWidth)
}
