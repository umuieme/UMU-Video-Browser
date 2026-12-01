package com.umuieme.videowebbrowser.data.history

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import com.umuieme.videowebbrowser.data.LikePattern
import com.umuieme.videowebbrowser.data.sites.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The real generated [HistoryDao] against an in-memory database (a fresh one per test). */
class HistoryDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: HistoryDao

    @Before
    fun open() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
        dao = db.historyDao()
    }

    @After
    fun close() {
        db.close()
    }

    private suspend fun visit(url: String, now: Long, title: String? = null) = dao.upsertVisit(url, title, now)

    @Test
    fun upsertVisitInsertsThenBumpsCountAndTime() = runBlocking {
        visit("https://a.com/x", now = 10)
        val first = dao.get("https://a.com/x")!!
        assertEquals(1, first.visitCount)
        assertEquals(10L, first.lastVisitedAt)

        visit("https://a.com/x", now = 20)

        val second = dao.get("https://a.com/x")!!
        assertEquals(first.id, second.id)
        assertEquals(2, second.visitCount)
        assertEquals(20L, second.lastVisitedAt)
    }

    @Test
    fun updateTitleChangesOnlyThatRow() = runBlocking {
        visit("https://a.com/1", now = 1)
        visit("https://a.com/2", now = 2)

        dao.updateTitle("https://a.com/1", "One")

        assertEquals("One", dao.get("https://a.com/1")?.title)
        assertNull(dao.get("https://a.com/2")?.title)
        assertEquals(1, dao.get("https://a.com/1")?.visitCount)
    }

    @Test
    fun updateTitleForUnknownUrlDoesNothing() = runBlocking {
        dao.updateTitle("https://a.com/none", "Title")
        assertTrue(dao.recent(10).isEmpty())
    }

    @Test
    fun duplicateUrlInsertIsRejected() = runBlocking {
        dao.insert(HistoryEntry(url = "https://a.com", lastVisitedAt = 1))
        try {
            dao.insert(HistoryEntry(url = "https://a.com", lastVisitedAt = 2))
            fail("expected a unique constraint failure")
        } catch (_: Exception) {
            // Expected: the url column is unique.
        }
    }

    @Test
    fun observeRecentIsNewestFirstAndLimited() = runBlocking {
        visit("https://a.com/old", now = 1)
        visit("https://a.com/new", now = 3)
        visit("https://a.com/mid", now = 2)

        assertEquals(
            listOf("https://a.com/new", "https://a.com/mid", "https://a.com/old"),
            dao.observeRecent(10).first().map { it.url },
        )
        assertEquals(listOf("https://a.com/new"), dao.observeRecent(1).first().map { it.url })
    }

    @Test
    fun searchMatchesUrlAndTitle() = runBlocking {
        visit("https://cats.example/", now = 1)
        visit("https://b.example/watch", now = 2, title = "Funny CATS")
        visit("https://c.example/", now = 3, title = "Dogs")

        val found = dao.search(LikePattern.contains("cats"), 10)

        assertEquals(listOf("https://b.example/watch", "https://cats.example/"), found.map { it.url })
    }

    @Test
    fun searchTreatsPercentAndUnderscoreLiterally() = runBlocking {
        visit("https://a.com/50%_off", now = 1)
        visit("https://a.com/500xoff", now = 2)

        assertEquals(
            listOf("https://a.com/50%_off"),
            dao.search(LikePattern.contains("50%_off"), 10).map { it.url },
        )
    }

    @Test
    fun pruneKeepsTheNewest() = runBlocking {
        visit("https://a.com/1", now = 1)
        visit("https://a.com/2", now = 2)
        visit("https://a.com/3", now = 3)

        dao.prune(2)

        assertEquals(listOf("https://a.com/3", "https://a.com/2"), dao.recent(10).map { it.url })
    }

    @Test
    fun deleteAndClear() = runBlocking {
        visit("https://a.com/1", now = 1)
        visit("https://a.com/2", now = 2)
        dao.delete(dao.get("https://a.com/1")!!.id)
        assertEquals(listOf("https://a.com/2"), dao.recent(10).map { it.url })

        dao.clear()

        assertTrue(dao.recent(10).isEmpty())
    }
}
