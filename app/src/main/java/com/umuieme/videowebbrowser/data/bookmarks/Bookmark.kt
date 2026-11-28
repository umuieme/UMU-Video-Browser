package com.umuieme.videowebbrowser.data.bookmarks

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * A page the user saved. A row of the `bookmarks` table.
 *
 * @property id generated key; 0 while the bookmark is not stored yet.
 * @property url the page address. Unique: a page is bookmarked at most once.
 * @property title the page title at the time, or the URL when the page had none.
 * @property createdAt epoch milliseconds when it was added. Indexed: the list is newest first.
 */
@Entity(
    tableName = "bookmarks",
    indices = [Index(value = ["url"], unique = true), Index(value = ["createdAt"])],
)
data class Bookmark(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val createdAt: Long,
)
