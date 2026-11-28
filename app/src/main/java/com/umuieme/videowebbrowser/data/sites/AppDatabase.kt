package com.umuieme.videowebbrowser.data.sites

import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.RoomDatabase

/**
 * The app's SQLite database. Version 1 held only the sites table; version 2 adds the nullable
 * `navigationMode` column. The schema is exported to `app/schemas/` on every build.
 *
 * An auto-migration is a schema change Room can apply by itself: it compares the exported
 * `1.json` and `2.json` at build time and generates the `ALTER TABLE` statements. Adding a
 * nullable column is such a change, so existing rows are kept with the new column null.
 */
@Database(
    entities = [Site::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
}
