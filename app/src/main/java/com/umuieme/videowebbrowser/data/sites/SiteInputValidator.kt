package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.browser.UrlError
import com.umuieme.videowebbrowser.browser.UrlNormalizer
import com.umuieme.videowebbrowser.browser.UrlResult

/** Why a site's name and address can't be saved. The UI maps each case to a message. */
enum class SiteInputError { BLANK, INVALID, UNSUPPORTED_SCHEME, DUPLICATE }

sealed interface SiteInputResult {
    /** Ready to store: the trimmed (or default) [name] and the normalised [url]. */
    data class Valid(val name: String, val url: String) : SiteInputResult
    data class Invalid(val error: SiteInputError) : SiteInputResult
}

/**
 * Checks what the user typed in the site editor or onboarding. Pure Kotlin: it wraps
 * [UrlNormalizer], adds the "already in your sites" rule and fills in the default name.
 */
object SiteInputValidator {

    /**
     * @param existing every stored site.
     * @param editingId the site being edited, so saving it with its own address is fine; null when adding.
     */
    fun validate(name: String, url: String, existing: List<Site>, editingId: Long? = null): SiteInputResult {
        val normalized = when (val result = UrlNormalizer.normalize(url)) {
            is UrlResult.Valid -> result.url
            is UrlResult.Invalid -> return SiteInputResult.Invalid(result.error.toSiteError())
        }
        val duplicate = existing.any { it.id != editingId && it.url.sameAddressAs(normalized) }
        if (duplicate) return SiteInputResult.Invalid(SiteInputError.DUPLICATE)
        return SiteInputResult.Valid(name.trim().ifEmpty { SiteLabels.defaultName(normalized) }, normalized)
    }

    // "https://example.com" and "https://example.com/" are the same site.
    private fun String.sameAddressAs(other: String) = trimEnd('/') == other.trimEnd('/')

    private fun UrlError.toSiteError() = when (this) {
        UrlError.BLANK -> SiteInputError.BLANK
        UrlError.INVALID -> SiteInputError.INVALID
        UrlError.UNSUPPORTED_SCHEME -> SiteInputError.UNSUPPORTED_SCHEME
    }
}
