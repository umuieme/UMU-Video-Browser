package com.umuieme.videowebbrowser.data.sites

import androidx.room3.Database
import androidx.room3.RoomDatabase

/**
 * The app's SQLite database. Version 1 holds only the sites table. The schema is exported to
 * `app/schemas/` on every build, so a future version bump can be checked against it.
 */
@Database(entities = [Site::class], version = 1, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
}
