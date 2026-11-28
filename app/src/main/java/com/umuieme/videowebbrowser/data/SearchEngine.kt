package com.umuieme.videowebbrowser.data

import java.net.URLEncoder

/**
 * The search engine the address bar uses for text that isn't a web address. Pure Kotlin.
 *
 * The list and the templates are fixed on purpose: every template is a plain `https://` URL, so
 * no setting can ever make the address bar load a `javascript:` or other scheme.
 *
 * @param label the name shown in Settings and in "Search DuckDuckGo for ...".
 * @param template the results page URL; `%s` is replaced by the URL-encoded query.
 */
enum class SearchEngine(val label: String, val template: String) {
    Google("Google", "https://www.google.com/search?q=%s"),
    DuckDuckGo("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    Bing("Bing", "https://www.bing.com/search?q=%s"),
    Brave("Brave Search", "https://search.brave.com/search?q=%s");

    /** The results page URL for [query]: spaces become `+`, other special characters `%XX`. */
    fun searchUrl(query: String): String =
        template.replace("%s", URLEncoder.encode(query.trim(), Charsets.UTF_8.name()))

    companion object {
        /** Used until the user chooses one, including on installs that predate the setting. */
        val DEFAULT = DuckDuckGo

        /** Parses a stored name; null or an unknown value reads as [DEFAULT]. */
        fun fromStored(value: String?): SearchEngine = entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}
