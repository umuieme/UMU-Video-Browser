package com.umuieme.videowebbrowser.data.bookmarks

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow

/** Queries for the `bookmarks` table. An interface, so JVM tests can use an in-memory fake. */
@Dao
interface BookmarkDao {

    /** All bookmarks, newest first; emits again after every change. */
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<Bookmark>>

    @Query("SELECT * FROM bookmarks WHERE url = :url")
    suspend fun get(url: String): Bookmark?

    /** Adds [bookmark]; a bookmark with the same URL already stored makes this do nothing. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(bookmark: Bookmark)

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    /** The newest [limit] bookmarks, once. */
    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<Bookmark>

    /** Bookmarks whose URL or title matches the LIKE [pattern] (see LikePattern), newest first. */
    @Query(
        "SELECT * FROM bookmarks WHERE url LIKE :pattern ESCAPE '\\' OR title LIKE :pattern ESCAPE '\\' " +
            "ORDER BY createdAt DESC, id DESC LIMIT :limit",
    )
    suspend fun search(pattern: String, limit: Int): List<Bookmark>

    /**
     * Removes the bookmark for [bookmark]'s URL if there is one, otherwise adds [bookmark], all or
     * nothing. Returns true when the page is bookmarked afterwards.
     */
    @Transaction
    suspend fun toggle(bookmark: Bookmark): Boolean {
        if (get(bookmark.url) != null) {
            deleteByUrl(bookmark.url)
            return false
        }
        insert(bookmark)
        return true
    }
}
