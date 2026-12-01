package com.umuieme.videowebbrowser.data.sites

/** When a newly received icon replaces the stored one. Pure Kotlin. */
object FaviconRules {

    /**
     * True when the icon is not empty and there is no stored icon, or it is wider, or it is the
     * same width and no icon was saved yet during this visit ([savedThisVisit]).
     *
     * So a 16 px icon never replaces a 192 px one, a changed icon of the same size still updates
     * (once per visit), and the same icon reported by every page load isn't written again.
     */
    fun shouldReplace(newWidth: Int, storedWidth: Int?, savedThisVisit: Boolean): Boolean = when {
        newWidth <= 0 -> false
        storedWidth == null -> true
        else -> newWidth > storedWidth || (newWidth == storedWidth && !savedThisVisit)
    }
}
