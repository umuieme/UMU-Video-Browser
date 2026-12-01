package com.umuieme.videowebbrowser.data.sites

import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.RoomDatabase
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import com.umuieme.videowebbrowser.data.bookmarks.BookmarkDao
import com.umuieme.videowebbrowser.data.history.HistoryDao
import com.umuieme.videowebbrowser.data.history.HistoryEntry

/**
 * The app's SQLite database. Version 1 held only the sites table; version 2 added the nullable
 * `navigationMode` column; version 3 adds the `history` and `bookmarks` tables. The schema is
 * exported to `app/schemas/` on every build.
 *
 * An auto-migration is a schema change Room can apply by itself: it compares the exported
 * schema files (`1.json`, `2.json`, `3.json`) at build time and generates the `ALTER TABLE` and
 * `CREATE TABLE` statements. Adding a nullable column or a new table is such a change, so
 * existing rows are kept.
 *
 * This class stays in `data/sites/` although it now holds more than sites: Room names the schema
 * folder after the class's full name, so moving it would hide the old schema files from the
 * migrations.
 */
@Database(
    entities = [Site::class, HistoryEntry::class, Bookmark::class],
    version = 3,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
    abstract fun historyDao(): HistoryDao
    abstract fun bookmarkDao(): BookmarkDao
}
