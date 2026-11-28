package com.umuieme.videowebbrowser.data.history

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRepositoryTest {

    private val dao = FakeHistoryDao()
    private var now = 100L
    private fun repository(maxEntries: Int = HISTORY_MAX_ENTRIES) = HistoryRepository(dao, { now }, maxEntries)

    @Test
    fun `visiting twice keeps one row with count 2 and the newer time`() = runBlocking {
        val repository = repository()
        repository.recordVisit("https://a.com/x", null)
        now = 200
        repository.recordVisit("https://a.com/x", null)

        val row = dao.rows.single()
        assertEquals(2, row.visitCount)
        assertEquals(200L, row.lastVisitedAt)
    }

    @Test
    fun `pages that are not http are ignored`() = runBlocking {
        val repository = repository()
        repository.recordVisit("about:blank", null)
        repository.recordVisit("data:text/html,hi", null)
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `a title update changes the title and not the count`() = runBlocking {
        val repository = repository()
        repository.recordVisit("https://a.com/x", null)
        repository.updateTitle("https://a.com/x", "A page")

        val row = dao.rows.single()
        assertEquals("A page", row.title)
        assertEquals(1, row.visitCount)
    }

    @Test
    fun `a title for an unknown page is dropped`() = runBlocking {
        repository().updateTitle("https://a.com/unknown", "A page")
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `the url as a title is ignored`() = runBlocking {
        val repository = repository()
        repository.recordVisit("https://a.com/x", null)
        repository.updateTitle("https://a.com/x", "https://a.com/x")
        assertNull(dao.rows.single().title)
    }

    @Test
    fun `a known title is stored with the visit and kept by a later visit`() = runBlocking {
        val repository = repository()
        repository.recordVisit("https://a.com/x", "Known")
        repository.recordVisit("https://a.com/x", null)
        assertEquals("Known", dao.rows.single().title)
    }

    @Test
    fun `only the newest rows survive the limit`() = runBlocking {
        val repository = repository(maxEntries = 2)
        listOf("one", "two", "three").forEachIndexed { index, name ->
            now = 100L + index
            repository.recordVisit("https://a.com/$name", null)
        }
        assertEquals(listOf("https://a.com/three", "https://a.com/two"), repository.recent.first().map { it.url })
    }

    @Test
    fun `remove deletes one row and clear deletes all`() = runBlocking {
        val repository = repository()
        repository.recordVisit("https://a.com/1", null)
        repository.recordVisit("https://a.com/2", null)
        repository.remove(dao.rows.first().id)
        assertEquals(1, dao.rows.size)
        repository.clear()
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun `search matches wildcards literally`() = runBlocking {
        val repository = repository()
        repository.recordVisit("https://a.com/50%25", "Half price")
        repository.recordVisit("https://a.com/500", "Number")
        assertEquals(listOf("https://a.com/50%25"), repository.search("50%", 10).map { it.url })
    }
}
