package com.umuieme.videowebbrowser.browser.address

import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.history.HistoryEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class SuggestionRankerTest {

    private fun history(url: String, title: String? = null, visits: Int = 1, time: Long = 1) =
        HistoryEntry(url = url, title = title, lastVisitedAt = time, visitCount = visits)

    private fun bookmark(url: String, title: String = url, time: Long = 1) =
        Bookmark(url = url, title = title, createdAt = time)

    private fun urls(suggestions: List<Suggestion>) = suggestions.map { it.url }

    @Test
    fun `a host that starts with the query beats a title match`() {
        val result = SuggestionRanker.rank(
            "cat",
            history = listOf(history("https://video.example/1", "Cat video"), history("https://cats.example/")),
            bookmarks = emptyList(),
        )
        assertEquals(listOf("https://cats.example/", "https://video.example/1"), urls(result))
    }

    @Test
    fun `a title word match beats a url contains match beats a title contains match`() {
        val result = SuggestionRanker.rank(
            "cat",
            history = listOf(
                history("https://a.example/x", "Concatenate things"),
                history("https://a.example/bobcat"),
                history("https://a.example/y", "The cat sat"),
            ),
            bookmarks = emptyList(),
        )
        assertEquals(
            listOf("https://a.example/y", "https://a.example/bobcat", "https://a.example/x"),
            urls(result),
        )
    }

    @Test
    fun `a bookmark beats history at an equal score`() {
        val result = SuggestionRanker.rank(
            "cat",
            history = listOf(history("https://h.example/1", "Cat one", visits = 9)),
            bookmarks = listOf(bookmark("https://b.example/1", "Cat two")),
        )
        assertEquals(listOf("https://b.example/1", "https://h.example/1"), urls(result))
    }

    @Test
    fun `a page in both lists shows once as a bookmark`() {
        val result = SuggestionRanker.rank(
            "cat",
            history = listOf(history("https://x.example/cat", "Cat")),
            bookmarks = listOf(bookmark("https://x.example/cat", "Cat")),
        )
        assertEquals(listOf(Suggestion("https://x.example/cat", "Cat", isBookmark = true)), result)
    }

    @Test
    fun `scheme and www are ignored`() {
        val result = SuggestionRanker.rank(
            "www.exa",
            history = listOf(history("https://www.example.com/")),
            bookmarks = emptyList(),
        )
        assertEquals(emptyList<Suggestion>(), result)
        assertEquals(
            listOf("https://www.example.com/"),
            urls(SuggestionRanker.rank("exa", listOf(history("https://www.example.com/")), emptyList())),
        )
        assertEquals(
            emptyList<Suggestion>(),
            SuggestionRanker.rank("https", listOf(history("https://www.example.com/")), emptyList()),
        )
    }

    @Test
    fun `more visits then newer rank first at an equal score`() {
        val result = SuggestionRanker.rank(
            "ex",
            history = listOf(
                history("https://ex.com/a", visits = 1, time = 9),
                history("https://ex.com/b", visits = 5, time = 1),
                history("https://ex.com/c", visits = 1, time = 10),
            ),
            bookmarks = emptyList(),
        )
        assertEquals(listOf("https://ex.com/b", "https://ex.com/c", "https://ex.com/a"), urls(result))
    }

    @Test
    fun `a blank query gives bookmarks then recent history`() {
        val result = SuggestionRanker.rank(
            "  ",
            history = listOf(history("https://h.example/new"), history("https://h.example/old")),
            bookmarks = listOf(bookmark("https://b.example/1"), bookmark("https://b.example/2")),
        )
        assertEquals(
            listOf("https://b.example/1", "https://b.example/2", "https://h.example/new", "https://h.example/old"),
            urls(result),
        )
    }

    @Test
    fun `the limit is respected`() {
        val many = (1..20).map { history("https://ex.com/$it") }
        assertEquals(SUGGESTION_LIMIT, SuggestionRanker.rank("ex", many, emptyList()).size)
        assertEquals(3, SuggestionRanker.rank("", many, emptyList(), limit = 3).size)
    }

    @Test
    fun `matching is case insensitive`() {
        val result = SuggestionRanker.rank(
            "CAT",
            history = listOf(history("https://x.example/", "A Cat Video")),
            bookmarks = emptyList(),
        )
        assertEquals(listOf("https://x.example/"), urls(result))
    }

    @Test
    fun `nothing matching gives nothing`() {
        assertEquals(emptyList<Suggestion>(), SuggestionRanker.rank("zzz", listOf(history("https://a.com")), emptyList()))
    }
}
