package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.data.NavigationMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SitesRepositoryTest {

    private val dao = FakeSiteDao()
    private val store = FakeFaviconStore()
    private var now = 1_000L
    private val repository = SitesRepository(dao, store) { now }

    private suspend fun SitesRepository.addSite(name: String, url: String): Site = checkNotNull(add(name, url))

    @Test
    fun `positions count up from zero`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        val b = repository.addSite("B", "https://b.com")
        val c = repository.addSite("C", "https://c.com")
        assertEquals(listOf(0, 1, 2), listOf(a, b, c).map { it.position })
        assertEquals(listOf("A", "B", "C"), repository.sites.first().map { it.name })
    }

    @Test
    fun `add returns the stored id and created time`() = runTest {
        now = 5_000
        val a = repository.addSite("A", "https://a.com")
        assertTrue(a.id > 0)
        assertEquals(5_000L, repository.site(a.id)?.createdAt)
    }

    @Test
    fun `position after a delete continues from the highest`() = runTest {
        repository.addSite("A", "https://a.com")
        val b = repository.addSite("B", "https://b.com")
        repository.delete(b.id)
        assertEquals(1, repository.addSite("C", "https://c.com").position)
    }

    @Test
    fun `setNavigationMode stores the mode name and touches nothing else`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        repository.setNavigationMode(a.id, NavigationMode.DPad)
        assertEquals(a.copy(navigationMode = "DPad"), repository.site(a.id))
        repository.setNavigationMode(a.id, NavigationMode.Pointer)
        assertEquals(a.copy(navigationMode = "Pointer"), repository.site(a.id))
    }

    @Test
    fun `add of a stored url returns null without a second row`() = runTest {
        repository.addSite("A", "https://a.com")
        assertNull(repository.add("Again", "https://a.com"))
        assertEquals(1, repository.sites.first().size)
    }

    @Test
    fun `a favicon of the same width is written once per visit`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        var writes = 0
        val write: suspend () -> Boolean = { writes++; true }

        assertTrue(repository.saveFavicon(a.id, 64, savedThisVisit = false, write))
        assertEquals(false, repository.saveFavicon(a.id, 64, savedThisVisit = true, write))
        assertEquals(1, writes)
        assertEquals(64, repository.site(a.id)?.faviconSizePx)

        // A new visit may write it again.
        assertTrue(repository.saveFavicon(a.id, 64, savedThisVisit = false, write))
        assertEquals(2, writes)
    }

    @Test
    fun `a failed favicon write leaves the row unchanged`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        assertEquals(false, repository.saveFavicon(a.id, 64, savedThisVisit = false) { false })
        assertNull(repository.site(a.id)?.faviconUpdatedAt)
    }

    @Test
    fun `addIfAbsent skips a stored url`() = runTest {
        repository.addSite("A", "https://a.com")
        repository.addIfAbsent("A again", "https://a.com")
        repository.addIfAbsent("B", "https://b.com")
        assertEquals(listOf("A", "B"), repository.sites.first().map { it.name })
    }

    @Test
    fun `edit with a new url clears last page and icon`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        repository.rememberPage(a.id, "https://a.com/deep")
        dao.updateFavicon(a.id, 10L, 64)

        repository.update(a.id, "A2", "https://a2.com")

        val site = repository.site(a.id)!!
        assertEquals("A2", site.name)
        assertEquals("https://a2.com", site.url)
        assertNull(site.lastUrl)
        assertNull(site.faviconUpdatedAt)
        assertNull(site.faviconSizePx)
        assertEquals(listOf(a.id), store.deleted)
    }

    @Test
    fun `edit with the same url keeps last page and icon`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        repository.rememberPage(a.id, "https://a.com/deep")
        dao.updateFavicon(a.id, 10L, 64)

        repository.update(a.id, "Renamed", "https://a.com")

        val site = repository.site(a.id)!!
        assertEquals("Renamed", site.name)
        assertEquals("https://a.com/deep", site.lastUrl)
        assertEquals(10L, site.faviconUpdatedAt)
        assertEquals(64, site.faviconSizePx)
        assertTrue(store.deleted.isEmpty())
    }

    @Test
    fun `editing a missing site does nothing`() = runTest {
        repository.update(99, "X", "https://x.com")
        assertTrue(repository.sites.first().isEmpty())
    }

    @Test
    fun `delete removes the row and the icon`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        repository.delete(a.id)
        assertTrue(repository.sites.first().isEmpty())
        assertEquals(listOf(a.id), store.deleted)
    }

    @Test
    fun `rememberPage writes the last url`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        repository.rememberPage(a.id, "https://a.com/x")
        assertEquals("https://a.com/x", repository.site(a.id)?.lastUrl)
    }

    @Test
    fun `markOpened writes the clock`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        now = 9_000
        repository.markOpened(a.id)
        assertEquals(9_000L, repository.site(a.id)?.lastOpenedAt)
    }

    @Test
    fun `reorder rewrites positions`() = runTest {
        val a = repository.addSite("A", "https://a.com")
        val b = repository.addSite("B", "https://b.com")
        val c = repository.addSite("C", "https://c.com")
        repository.reorder(listOf(c.id, a.id, b.id))
        assertEquals(listOf("C", "A", "B"), repository.sites.first().map { it.name })
        assertEquals(listOf(0, 1, 2), repository.sites.first().map { it.position })
    }
}
