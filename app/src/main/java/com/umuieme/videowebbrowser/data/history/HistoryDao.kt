package com.umuieme.videowebbrowser.data.history

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

/**
 * Queries for the `history` table. An interface, so JVM tests can use an in-memory fake (see
 * [HistoryRepository]).
 */
@Dao
interface HistoryDao {

    @Query("SELECT * FROM history WHERE url = :url")
    suspend fun get(url: String): HistoryEntry?

    /** Inserts [entry] and returns its new id. Throws if its URL is already stored. */
    @Insert
    suspend fun insert(entry: HistoryEntry): Long

    @Update
    suspend fun update(entry: HistoryEntry)

    /** Sets the title of the row for [url], if there is one. Never touches the visit count. */
    @Query("UPDATE history SET title = :title WHERE url = :url")
    suspend fun updateTitle(url: String, title: String)

    /** The newest [limit] entries, most recent first; emits again after every change. */
    @Query("SELECT * FROM history ORDER BY lastVisitedAt DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<HistoryEntry>>

    /** The newest [limit] entries, once. */
    @Query("SELECT * FROM history ORDER BY lastVisitedAt DESC, id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<HistoryEntry>

    /** Entries whose URL or title matches the LIKE [pattern] (see LikePattern), newest first. */
    @Query(
        "SELECT * FROM history WHERE url LIKE :pattern ESCAPE '\\' OR title LIKE :pattern ESCAPE '\\' " +
            "ORDER BY lastVisitedAt DESC, id DESC LIMIT :limit",
    )
    suspend fun search(pattern: String, limit: Int): List<HistoryEntry>

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM history")
    suspend fun clear()

    /** Deletes everything except the newest [keep] entries. */
    @Query("DELETE FROM history WHERE id NOT IN (SELECT id FROM history ORDER BY lastVisitedAt DESC, id DESC LIMIT :keep)")
    suspend fun prune(keep: Int)

    /**
     * Records a visit to [url] at [now]: a new row with count 1, or the existing row with a newer
     * time and the count plus one. A non-null [title] replaces the stored one.
     */
    @Transaction
    suspend fun upsertVisit(url: String, title: String?, now: Long) {
        val existing = get(url)
        if (existing == null) {
            insert(HistoryEntry(url = url, title = title, lastVisitedAt = now))
        } else {
            update(
                existing.copy(
                    title = title ?: existing.title,
                    lastVisitedAt = now,
                    visitCount = existing.visitCount + 1,
                ),
            )
        }
    }
}
