package com.umuieme.videowebbrowser.data.bookmarks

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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The real generated [BookmarkDao] against an in-memory database (a fresh one per test). */
class BookmarkDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: BookmarkDao

    @Before
    fun open() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
        dao = db.bookmarkDao()
    }

    @After
    fun close() {
        db.close()
    }

    private fun bookmark(url: String, title: String, createdAt: Long) =
        Bookmark(url = url, title = title, createdAt = createdAt)

    @Test
    fun insertAndGet() = runBlocking {
        dao.insert(bookmark("https://a.com/x", "A", 1))
        assertEquals("A", dao.get("https://a.com/x")?.title)
        assertNull(dao.get("https://a.com/none"))
    }

    @Test
    fun aDuplicateUrlIsIgnored() = runBlocking {
        dao.insert(bookmark("https://a.com/x", "First", 1))
        dao.insert(bookmark("https://a.com/x", "Second", 2))

        val all = dao.observeAll().first()
        assertEquals(listOf("First"), all.map { it.title })
    }

    @Test
    fun observeAllIsNewestFirst() = runBlocking {
        dao.insert(bookmark("https://a.com/old", "Old", 1))
        dao.insert(bookmark("https://a.com/new", "New", 3))
        dao.insert(bookmark("https://a.com/mid", "Mid", 2))

        assertEquals(listOf("New", "Mid", "Old"), dao.observeAll().first().map { it.title })
    }

    @Test
    fun deleteByUrlAndById() = runBlocking {
        dao.insert(bookmark("https://a.com/1", "One", 1))
        dao.insert(bookmark("https://a.com/2", "Two", 2))
        dao.insert(bookmark("https://a.com/3", "Three", 3))

        dao.deleteByUrl("https://a.com/1")
        dao.delete(dao.get("https://a.com/2")!!.id)

        assertEquals(listOf("Three"), dao.observeAll().first().map { it.title })
    }

    @Test
    fun searchMatchesUrlAndTitleNewestFirst() = runBlocking {
        dao.insert(bookmark("https://cats.example/", "Home", 1))
        dao.insert(bookmark("https://b.example/", "Funny cats", 2))
        dao.insert(bookmark("https://c.example/", "Dogs", 3))

        assertEquals(
            listOf("Funny cats", "Home"),
            dao.search(LikePattern.contains("cats"), 10).map { it.title },
        )
        assertTrue(dao.search(LikePattern.contains("zebra"), 10).isEmpty())
    }

    @Test
    fun toggleAddsThenRemoves() = runBlocking {
        assertTrue(dao.toggle(bookmark("https://a.com/x", "A", 1)))
        assertEquals(listOf("A"), dao.observeAll().first().map { it.title })
        assertFalse(dao.toggle(bookmark("https://a.com/x", "A", 2)))
        assertTrue(dao.observeAll().first().isEmpty())
    }
}
