package com.umuieme.videowebbrowser.data

import java.net.URLEncoder

/**
 * The search engine the address bar uses for text that isn't a web address. Pure Kotlin.
 *
 * Fixed to Google until Milestone 11 turns the engine into a setting; the [template] parameter
 * is already there so that change doesn't touch the callers.
 */
object SearchEngine {

    /** `%s` is replaced by the URL-encoded query. */
    const val DEFAULT_TEMPLATE = "https://www.google.com/search?q=%s"

    /** The results page URL for [query]: spaces become `+`, other special characters `%XX`. */
    fun searchUrl(query: String, template: String = DEFAULT_TEMPLATE): String =
        template.replace("%s", URLEncoder.encode(query.trim(), Charsets.UTF_8.name()))
}
