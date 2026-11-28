package com.umuieme.videowebbrowser.data.bookmarks

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BookmarksRepositoryTest {

    private val dao = FakeBookmarkDao()
    private var now = 100L
    private val repository = BookmarksRepository(dao) { now++ }

    @Test
    fun `toggle adds, removes and adds again`() = runBlocking {
        assertTrue(repository.toggle("https://a.com/x", "A"))
        assertEquals(1, dao.rows.size)
        assertFalse(repository.toggle("https://a.com/x", "A"))
        assertTrue(dao.rows.isEmpty())
        assertTrue(repository.toggle("https://a.com/x", "A"))
        assertEquals("A", dao.rows.single().title)
    }

    @Test
    fun `a missing or blank title falls back to the url`() = runBlocking {
        repository.toggle("https://a.com/1", null)
        repository.toggle("https://a.com/2", "  ")
        assertEquals(listOf("https://a.com/2", "https://a.com/1"), repository.bookmarks.first().map { it.title })
    }

    @Test
    fun `bookmarks are listed newest first`() = runBlocking {
        repository.toggle("https://a.com/old", "Old")
        repository.toggle("https://a.com/new", "New")
        assertEquals(listOf("New", "Old"), repository.bookmarks.first().map { it.title })
    }

    @Test
    fun `remove deletes by id`() = runBlocking {
        repository.toggle("https://a.com/1", "One")
        repository.toggle("https://a.com/2", "Two")
        repository.remove(dao.rows.first().id)
        assertEquals(listOf("One"), dao.rows.map { it.title })
    }

    @Test
    fun `search matches the title`() = runBlocking {
        repository.toggle("https://a.com/1", "Cat video")
        repository.toggle("https://a.com/2", "Dog video")
        assertEquals(listOf("Cat video"), repository.search("cat", 10).map { it.title })
    }

    @Test
    fun `toggle uses the clock for the creation time`() = runBlocking {
        repository.toggle("https://a.com/1", "One")
        assertEquals(100L, dao.rows.single().createdAt)
    }
}
