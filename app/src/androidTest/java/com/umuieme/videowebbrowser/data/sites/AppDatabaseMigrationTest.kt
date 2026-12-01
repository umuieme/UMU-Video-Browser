package com.umuieme.videowebbrowser.data.sites

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import com.umuieme.videowebbrowser.data.bookmarks.Bookmark
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Room's auto-migrations (1 -> 2, 2 -> 3 and the chained 1 -> 3), on real files.
 *
 * An old file is built by hand from the statements in the committed schema JSON (tables, unique
 * index, Room's identity table with the hash from that file, `user_version`). Then the real
 * [AppDatabase] opens it: Room runs the generated auto-migrations and validates the result against
 * the current schema, so a wrong migration fails here as an exception on first access.
 *
 * Room's own MigrationTestHelper (room3-testing) isn't used: its schema reader needs a newer
 * kotlinx-serialization than the one the app's other libraries pin, and a test-only dependency
 * can't override that pin.
 */
class AppDatabaseMigrationTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "migration-test.db")

    @Before
    fun deleteOldFiles() = deleteDatabaseFiles()

    @After
    fun cleanUp() = deleteDatabaseFiles()

    private fun deleteDatabaseFiles() {
        listOf("", "-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
    }

    /** Version 1 as exported in schemas/.../1.json, with the given rows. */
    private fun createVersion1(vararg rowSql: String) {
        val connection = AndroidSQLiteDriver().open(file.path)
        try {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `sites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `url` TEXT NOT NULL, `lastUrl` TEXT, `position` INTEGER NOT NULL, " +
                    "`faviconUpdatedAt` INTEGER, `faviconSizePx` INTEGER, `createdAt` INTEGER NOT NULL, " +
                    "`lastOpenedAt` INTEGER)",
            )
            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sites_url` ON `sites` (`url`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, 'a58ea133b0943365661fa63e8a277a10')",
            )
            rowSql.forEach { connection.execSQL(it) }
            connection.execSQL("PRAGMA user_version = 1")
        } finally {
            connection.close()
        }
    }

    /** Version 2 as exported in schemas/.../2.json (version 1 plus `navigationMode`), with the given rows. */
    private fun createVersion2(vararg rowSql: String) {
        val connection = AndroidSQLiteDriver().open(file.path)
        try {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `sites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, `url` TEXT NOT NULL, `lastUrl` TEXT, `position` INTEGER NOT NULL, " +
                    "`faviconUpdatedAt` INTEGER, `faviconSizePx` INTEGER, `createdAt` INTEGER NOT NULL, " +
                    "`lastOpenedAt` INTEGER, `navigationMode` TEXT)",
            )
            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_sites_url` ON `sites` (`url`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            connection.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) " +
                    "VALUES(42, '15e01a5d4bb6e88d3925f3ce709c91d2')",
            )
            rowSql.forEach { connection.execSQL(it) }
            connection.execSQL("PRAGMA user_version = 2")
        } finally {
            connection.close()
        }
    }

    private fun openMigrated(): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, file.path)
            .setDriver(AndroidSQLiteDriver())
            .build()

    @Test
    fun migrationFromOneToTwoKeepsRowsAndLeavesNavigationModeNull() = runBlocking {
        createVersion1(
            "INSERT INTO sites (name, url, lastUrl, position, createdAt) " +
                "VALUES ('Old site', 'https://old.example', 'https://old.example/deep', 3, 42)",
            "INSERT INTO sites (name, url, position, createdAt) VALUES ('Second', 'https://two.example', 4, 43)",
        )
        val db = openMigrated()
        try {
            val dao = db.siteDao()
            val old = dao.get(1)!!
            assertEquals("Old site", old.name)
            assertEquals("https://old.example", old.url)
            assertEquals("https://old.example/deep", old.lastUrl)
            assertEquals(3, old.position)
            assertEquals(42L, old.createdAt)
            assertNull("navigationMode must be null after migration", old.navigationMode)
            assertNull(dao.get(2)!!.navigationMode)
            assertEquals(4, dao.maxPosition())
        } finally {
            db.close()
        }
    }

    @Test
    fun migratedDatabaseAcceptsAModeWrite() = runBlocking {
        createVersion1("INSERT INTO sites (name, url, position, createdAt) VALUES ('A', 'https://a.example', 0, 1)")
        val db = openMigrated()
        try {
            db.siteDao().updateNavigationMode(1, "DPad")
            assertEquals("DPad", db.siteDao().get(1)?.navigationMode)
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationFromTwoToThreeKeepsSitesAndAddsEmptyHistoryAndBookmarks() = runBlocking {
        createVersion2(
            "INSERT INTO sites (name, url, lastUrl, position, createdAt, navigationMode) " +
                "VALUES ('Site', 'https://site.example', 'https://site.example/deep', 1, 42, 'DPad')",
        )
        val db = openMigrated()
        try {
            val site = db.siteDao().get(1)!!
            assertEquals("Site", site.name)
            assertEquals("https://site.example/deep", site.lastUrl)
            assertEquals("DPad", site.navigationMode)

            assertTrue(db.historyDao().recent(10).isEmpty())
            assertTrue(db.bookmarkDao().observeAll().first().isEmpty())

            db.historyDao().upsertVisit("https://site.example/deep", "Title", 7)
            db.bookmarkDao().insert(Bookmark(url = "https://site.example/deep", title = "Title", createdAt = 8))
            assertEquals(1, db.historyDao().recent(10).size)
            assertEquals(1, db.bookmarkDao().observeAll().first().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationFromOneToThreeKeepsRowsThroughBothSteps() = runBlocking {
        createVersion1(
            "INSERT INTO sites (name, url, lastUrl, position, createdAt) " +
                "VALUES ('Old site', 'https://old.example', 'https://old.example/deep', 3, 42)",
        )
        val db = openMigrated()
        try {
            val old = db.siteDao().get(1)!!
            assertEquals("Old site", old.name)
            assertEquals("https://old.example/deep", old.lastUrl)
            assertNull(old.navigationMode)

            db.historyDao().upsertVisit("https://old.example/deep", null, 1)
            assertEquals(1, db.historyDao().recent(10).size)
            assertTrue(db.bookmarkDao().observeAll().first().isEmpty())
        } finally {
            db.close()
        }
    }
}
