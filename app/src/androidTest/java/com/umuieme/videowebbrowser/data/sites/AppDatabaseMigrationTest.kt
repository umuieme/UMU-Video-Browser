package com.umuieme.videowebbrowser.data.sites

import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Room's auto-migration from version 1 (no `navigationMode` column) to version 2, on a real file.
 *
 * The version 1 file is built by hand from the statements in the committed `1.json` (table, unique
 * index, Room's identity table, `user_version` 1). Then the real [AppDatabase] opens it: Room runs
 * the generated 1 -> 2 auto-migration and validates the result against the version 2 schema, so a
 * wrong migration fails here as an exception on first access.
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
}
