package com.umuieme.videowebbrowser.data.history

import com.umuieme.videowebbrowser.data.LikePattern
import kotlinx.coroutines.flow.Flow

/** How many history rows are kept: the table can't grow without limit on a TV with little storage. */
const val HISTORY_MAX_ENTRIES = 2000

/**
 * The pages the user has visited: recording visits and titles, listing, searching, removing.
 * Takes the DAO interface and a clock so JVM tests can fake both.
 *
 * @param maxEntries how many of the newest rows survive pruning; a parameter for tests only.
 */
class HistoryRepository(
    private val dao: HistoryDao,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = HISTORY_MAX_ENTRIES,
) {

    /** The newest entries, most recent first. */
    val recent: Flow<List<HistoryEntry>> = dao.observeRecent(maxEntries)

    /**
     * Records a visit to [url], unless [HistoryPolicy] rejects it, then drops the oldest rows
     * beyond the limit. A visit to a stored URL bumps its time and count instead of adding a row.
     *
     * @param title the title when it is already known for this page, else null (it can arrive later
     *   through [updateTitle]).
     */
    suspend fun recordVisit(url: String, title: String?) {
        if (!HistoryPolicy.shouldRecord(url)) return
        dao.upsertVisit(url, HistoryPolicy.usableTitle(title, url), clock())
        dao.prune(maxEntries)
    }

    /** Stores the title of [url]'s row. Ignores useless titles and URLs that aren't stored. */
    suspend fun updateTitle(url: String, title: String) {
        val usable = HistoryPolicy.usableTitle(title, url) ?: return
        dao.updateTitle(url, usable)
    }

    /** The newest [limit] entries, once. */
    suspend fun latest(limit: Int): List<HistoryEntry> = dao.recent(limit)

    /** Entries whose URL or title contains [query] (wildcards in it match literally), newest first. */
    suspend fun search(query: String, limit: Int): List<HistoryEntry> =
        dao.search(LikePattern.contains(query.trim()), limit)

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clear()
}
