package com.umuieme.videowebbrowser.browser.address

import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.history.HistoryEntry

/** The most suggestions the address bar shows; more would push the list off a TV screen. */
const val SUGGESTION_LIMIT = 8

/** A page offered while typing in the address bar. */
data class Suggestion(val url: String, val title: String?, val isBookmark: Boolean)

/** Orders bookmarks and history for the address bar's suggestions. Pure Kotlin. */
object SuggestionRanker {

    // Lower is better. Spelled out so the order reads as the rule.
    private const val HOST_STARTS_WITH = 0
    private const val TITLE_WORD_STARTS_WITH = 1
    private const val URL_CONTAINS = 2
    private const val TITLE_CONTAINS = 3

    private class Candidate(val suggestion: Suggestion, val visitCount: Int, val time: Long)

    private class Scored(val candidate: Candidate, val score: Int)

    /**
     * Matching is case-insensitive, on the URL without its scheme and `www.`, and on the title.
     * Order: better match first, then bookmarks before history, then more visits, then newer.
     * A page in both lists shows once, as a bookmark. A blank [query] gives the bookmarks, then the
     * history, in the order given (both newest first).
     *
     * @param history entries to consider, e.g. what the DAO found for the query.
     * @param bookmarks bookmarks to consider.
     */
    fun rank(
        query: String,
        history: List<HistoryEntry>,
        bookmarks: List<Bookmark>,
        limit: Int = SUGGESTION_LIMIT,
    ): List<Suggestion> {
        val needle = query.trim().lowercase()
        val bookmarkUrls = bookmarks.mapTo(HashSet()) { it.url }
        val candidates = bookmarks.map { Candidate(Suggestion(it.url, it.title, true), 0, it.createdAt) } +
            history.filter { it.url !in bookmarkUrls }
                .map { Candidate(Suggestion(it.url, it.title, false), it.visitCount, it.lastVisitedAt) }

        if (needle.isEmpty()) return candidates.take(limit).map { it.suggestion }

        return candidates
            .mapNotNull { candidate -> score(needle, candidate.suggestion)?.let { Scored(candidate, it) } }
            .sortedWith(
                compareBy<Scored> { it.score }
                    .thenByDescending { it.candidate.suggestion.isBookmark }
                    .thenByDescending { it.candidate.visitCount }
                    .thenByDescending { it.candidate.time },
            )
            .take(limit)
            .map { it.candidate.suggestion }
    }

    private fun score(needle: String, suggestion: Suggestion): Int? {
        val address = displayAddress(suggestion.url).lowercase()
        val title = suggestion.title?.lowercase().orEmpty()
        return when {
            address.startsWith(needle) -> HOST_STARTS_WITH
            title.split(NON_WORD).any { it.startsWith(needle) } -> TITLE_WORD_STARTS_WITH
            needle in address -> URL_CONTAINS
            needle in title -> TITLE_CONTAINS
            else -> null
        }
    }

    private val NON_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** [url] without its scheme and a leading `www.`, e.g. `example.com/watch`. */
    fun displayAddress(url: String): String =
        url.substringAfter("://").removePrefix("www.")
}
