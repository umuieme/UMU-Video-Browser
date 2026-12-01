package com.umuieme.videowebbrowser.data.sites

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The real generated DAO against an in-memory database (a fresh one per test). */
class SiteDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: SiteDao

    @Before
    fun open() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .setDriver(AndroidSQLiteDriver())
            .build()
        dao = db.siteDao()
    }

    @After
    fun close() {
        db.close()
    }

    private fun site(name: String, url: String, position: Int) =
        Site(name = name, url = url, position = position, createdAt = 1L)

    @Test
    fun insertAndObserveOrderedByPosition() = runBlocking {
        dao.insert(site("C", "https://c.com", 2))
        dao.insert(site("A", "https://a.com", 0))
        dao.insert(site("B", "https://b.com", 1))
        assertEquals(listOf("A", "B", "C"), dao.observeAll().first().map { it.name })
    }

    @Test
    fun equalPositionsFallBackToId() = runBlocking {
        val first = dao.insert(site("first", "https://1.com", 0))
        val second = dao.insert(site("second", "https://2.com", 0))
        assertEquals(listOf(first, second), dao.observeAll().first().map { it.id })
    }

    @Test
    fun insertReturnsIdAndGetFindsIt() = runBlocking {
        val id = dao.insert(site("A", "https://a.com", 0))
        assertTrue(id > 0)
        assertEquals("A", dao.get(id)?.name)
        assertNull(dao.get(id + 100))
    }

    @Test
    fun duplicateUrlIsRejected() = runBlocking {
        dao.insert(site("A", "https://a.com", 0))
        try {
            dao.insert(site("Again", "https://a.com", 1))
            fail("a second site with the same url must be rejected")
        } catch (expected: SQLiteException) {
            // Constraint violation from the unique index on url. Room 3 reports it with the SQLite
            // driver's exception type; SitesRepository.add treats any failure as a duplicate only
            // after checking that the url is stored, so it doesn't depend on this type.
            assertTrue(expected.message.orEmpty().contains("UNIQUE"))
        }
        assertEquals(1, dao.observeAll().first().size)
    }

    @Test
    fun maxPositionIsMinusOneWhenEmpty() = runBlocking {
        assertEquals(-1, dao.maxPosition())
        dao.insert(site("A", "https://a.com", 4))
        assertEquals(4, dao.maxPosition())
    }

    @Test
    fun reorderRewritesPositions() = runBlocking {
        val a = dao.insert(site("A", "https://a.com", 0))
        val b = dao.insert(site("B", "https://b.com", 1))
        val c = dao.insert(site("C", "https://c.com", 2))

        dao.reorder(listOf(c, a, b))

        val list = dao.observeAll().first()
        assertEquals(listOf("C", "A", "B"), list.map { it.name })
        assertEquals(listOf(0, 1, 2), list.map { it.position })
    }

    @Test
    fun updateLastUrlAndLastOpened() = runBlocking {
        val id = dao.insert(site("A", "https://a.com", 0))
        dao.updateLastUrl(id, "https://a.com/deep")
        dao.updateLastOpened(id, 77L)
        val saved = dao.get(id)!!
        assertEquals("https://a.com/deep", saved.lastUrl)
        assertEquals(77L, saved.lastOpenedAt)

        dao.updateLastUrl(id, null)
        assertNull(dao.get(id)?.lastUrl)
    }

    @Test
    fun updateFaviconStoresTimeAndSize() = runBlocking {
        val id = dao.insert(site("A", "https://a.com", 0))
        dao.updateFavicon(id, 5L, 64)
        assertEquals(5L, dao.get(id)?.faviconUpdatedAt)
        assertEquals(64, dao.get(id)?.faviconSizePx)
    }

    @Test
    fun updateNavigationModeRoundTrip() = runBlocking {
        val id = dao.insert(site("A", "https://a.com", 0))
        assertNull(dao.get(id)?.navigationMode)

        dao.updateNavigationMode(id, "DPad")
        assertEquals("DPad", dao.get(id)?.navigationMode)
        assertEquals("A", dao.get(id)?.name)

        dao.updateNavigationMode(id, "Pointer")
        assertEquals("Pointer", dao.get(id)?.navigationMode)

        dao.updateNavigationMode(id, null)
        assertNull(dao.get(id)?.navigationMode)
    }

    @Test
    fun updateNavigationModeOnlyTouchesThatSite() = runBlocking {
        val a = dao.insert(site("A", "https://a.com", 0))
        val b = dao.insert(site("B", "https://b.com", 1))
        dao.updateNavigationMode(a, "DPad")
        assertEquals("DPad", dao.get(a)?.navigationMode)
        assertNull(dao.get(b)?.navigationMode)
    }

    @Test
    fun updateReplacesTheRow() = runBlocking {
        val id = dao.insert(site("A", "https://a.com", 0))
        dao.update(dao.get(id)!!.copy(name = "Renamed"))
        assertEquals("Renamed", dao.get(id)?.name)
    }

    @Test
    fun deleteRemovesOnlyThatSite() = runBlocking {
        val a = dao.insert(site("A", "https://a.com", 0))
        dao.insert(site("B", "https://b.com", 1))
        dao.delete(a)
        assertEquals(listOf("B"), dao.observeAll().first().map { it.name })
    }
}
