package com.umuieme.videowebbrowser.data.sites

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.Update
import kotlinx.coroutines.flow.Flow

/**
 * Queries for the `sites` table. Room generates the implementation at compile time.
 * An interface (not the generated class) is what [SitesRepository] depends on, so JVM tests can
 * use an in-memory fake.
 */
@Dao
interface SiteDao {

    /** All sites in grid order; emits again after every change to the table. */
    @Query("SELECT * FROM sites ORDER BY position, id")
    fun observeAll(): Flow<List<Site>>

    @Query("SELECT * FROM sites WHERE id = :id")
    suspend fun get(id: Long): Site?

    @Query("SELECT COALESCE(MAX(position), -1) FROM sites")
    suspend fun maxPosition(): Int

    /** Inserts [site] and returns its new id. Throws if its URL is already stored. */
    @Insert
    suspend fun insert(site: Site): Long

    @Update
    suspend fun update(site: Site)

    @Query("DELETE FROM sites WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE sites SET lastUrl = :lastUrl WHERE id = :id")
    suspend fun updateLastUrl(id: Long, lastUrl: String?)

    @Query("UPDATE sites SET lastOpenedAt = :openedAt WHERE id = :id")
    suspend fun updateLastOpened(id: Long, openedAt: Long)

    @Query("UPDATE sites SET faviconUpdatedAt = :updatedAt, faviconSizePx = :sizePx WHERE id = :id")
    suspend fun updateFavicon(id: Long, updatedAt: Long?, sizePx: Int?)

    /** Stores how the remote works on this site: `"Pointer"`, `"DPad"`, or null for the default. */
    @Query("UPDATE sites SET navigationMode = :mode WHERE id = :id")
    suspend fun updateNavigationMode(id: Long, mode: String?)

    @Query("UPDATE sites SET position = :position WHERE id = :id")
    suspend fun updatePosition(id: Long, position: Int)

    /** Gives the sites in [ids] positions 0, 1, 2... in that order, all or nothing. */
    @Transaction
    suspend fun reorder(ids: List<Long>) {
        ids.forEachIndexed { index, id -> updatePosition(id, index) }
    }
}
