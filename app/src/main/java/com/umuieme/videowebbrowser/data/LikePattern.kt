package com.umuieme.videowebbrowser.data

/** Builds SQL LIKE patterns from text the user typed. Pure Kotlin. */
object LikePattern {

    /** The escape character; the DAO queries declare it with `ESCAPE '\'`. */
    private const val ESCAPE = '\\'

    /**
     * `%query%`, with the LIKE wildcards in [query] (`%`, `_`) and the escape character itself
     * escaped, so they only match themselves.
     */
    fun contains(query: String): String {
        val escaped = buildString {
            for (char in query) {
                if (char == '%' || char == '_' || char == ESCAPE) append(ESCAPE)
                append(char)
            }
        }
        return "%$escaped%"
    }
}
