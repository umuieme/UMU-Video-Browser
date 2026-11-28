package com.umuieme.videowebbrowser.data.bookmarks

import com.umuieme.videowebbrowser.data.LikePattern
import kotlinx.coroutines.flow.Flow

/**
 * The pages the user saved. Takes the DAO interface and a clock so JVM tests can fake both.
 */
class BookmarksRepository(
    private val dao: BookmarkDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** All bookmarks, newest first. */
    val bookmarks: Flow<List<Bookmark>> = dao.observeAll()

    /**
     * Bookmarks [url] if it isn't yet, otherwise removes its bookmark. Returns true when the page
     * is bookmarked afterwards. A missing or blank [title] is replaced by the URL.
     */
    suspend fun toggle(url: String, title: String?): Boolean =
        dao.toggle(Bookmark(url = url, title = title?.trim().orEmpty().ifEmpty { url }, createdAt = clock()))

    suspend fun remove(id: Long) = dao.delete(id)

    /** The newest [limit] bookmarks, once. */
    suspend fun latest(limit: Int): List<Bookmark> = dao.recent(limit)

    /** Bookmarks whose URL or title contains [query] (wildcards in it match literally), newest first. */
    suspend fun search(query: String, limit: Int): List<Bookmark> =
        dao.search(LikePattern.contains(query.trim()), limit)
}
