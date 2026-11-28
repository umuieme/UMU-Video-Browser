package com.umuieme.videowebbrowser.data.bookmarks

import com.umuieme.videowebbrowser.data.history.likeMatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [BookmarkDao] for JVM tests. Mimics Room: ids count up, a duplicate url is ignored. */
class FakeBookmarkDao : BookmarkDao {
    private val table = MutableStateFlow<List<Bookmark>>(emptyList())
    private var nextId = 1L

    /** Number of [search] calls, so tests can check that browsing never queries. */
    var searchCalls = 0
        private set

    val rows: List<Bookmark> get() = newestFirst(table.value)

    override fun observeAll(): Flow<List<Bookmark>> = table.map(::newestFirst)

    override suspend fun get(url: String): Bookmark? = table.value.firstOrNull { it.url == url }

    override suspend fun insert(bookmark: Bookmark) {
        if (table.value.any { it.url == bookmark.url }) return
        table.value = table.value + bookmark.copy(id = nextId++)
    }

    override suspend fun deleteByUrl(url: String) {
        table.value = table.value.filterNot { it.url == url }
    }

    override suspend fun delete(id: Long) {
        table.value = table.value.filterNot { it.id == id }
    }

    override suspend fun recent(limit: Int): List<Bookmark> = newestFirst(table.value).take(limit)

    override suspend fun search(pattern: String, limit: Int): List<Bookmark> {
        searchCalls++
        val matcher = likeMatcher(pattern)
        return newestFirst(table.value).filter { matcher.matches(it.url) || matcher.matches(it.title) }.take(limit)
    }

    private fun newestFirst(list: List<Bookmark>) =
        list.sortedWith(compareByDescending<Bookmark> { it.createdAt }.thenByDescending { it.id })
}
