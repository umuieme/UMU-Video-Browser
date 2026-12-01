package com.umuieme.videowebbrowser.data.history

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * One page the user has visited. A row of the `history` table; there is one row per URL, not one
 * per visit.
 *
 * @property id generated key; 0 while the entry is not stored yet.
 * @property url the page address (http or https). Unique.
 * @property title the page title, or null until the page reports one (it arrives after the URL).
 * @property lastVisitedAt epoch milliseconds of the latest visit. Indexed: the list is newest first.
 * @property visitCount how many times the page was visited, used to rank address suggestions.
 */
@Entity(
    tableName = "history",
    indices = [Index(value = ["url"], unique = true), Index(value = ["lastVisitedAt"])],
)
data class HistoryEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String? = null,
    val lastVisitedAt: Long,
    val visitCount: Int = 1,
)
