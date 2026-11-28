package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.browser.policy.DomainUtils
import com.umuieme.videowebbrowser.browser.policy.UrlParts

/**
 * How a site is labelled on its tile: a default name, the letter for the letter tile and which
 * palette colour to use. Pure Kotlin, unit-tested on the JVM.
 */
object SiteLabels {

    /** The host without a leading `www.`, e.g. `example.com`; the URL itself if it has no host. */
    fun defaultName(url: String): String =
        UrlParts.parse(url)?.host?.removePrefix("www.")?.takeIf { it.isNotEmpty() } ?: url.trim()

    /**
     * The upper-cased first letter or digit of [name], or of the default name when [name] is
     * blank. `?` when there is none.
     */
    fun letter(name: String, url: String): String {
        val source = name.ifBlank { defaultName(url) }
        val first = source.firstOrNull { it.isLetterOrDigit() } ?: return "?"
        return first.uppercaseChar().toString()
    }

    /**
     * A stable index in `0 until paletteSize` for the site at [url]. Hashed from the registrable
     * domain with FNV-1a, written out here instead of `String.hashCode`, so the colour of a site
     * never changes between app versions and `www.example.com` and `example.com` share one.
     */
    fun tileColorIndex(url: String, paletteSize: Int): Int {
        require(paletteSize > 0) { "paletteSize must be positive" }
        val key = DomainUtils.registrableDomain(UrlParts.parse(url)?.host) ?: url.trim().lowercase()
        var hash = FNV_OFFSET_BASIS
        for (byte in key.encodeToByteArray()) {
            hash = (hash xor (byte.toInt() and 0xFF).toUInt()) * FNV_PRIME
        }
        return (hash % paletteSize.toUInt()).toInt()
    }

    private const val FNV_OFFSET_BASIS = 2166136261u
    private const val FNV_PRIME = 16777619u
}
