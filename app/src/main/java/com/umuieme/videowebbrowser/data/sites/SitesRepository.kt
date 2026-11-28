package com.umuieme.videowebbrowser.data.sites

import android.graphics.Bitmap
import com.umuieme.videowebbrowser.data.NavigationMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/**
 * The list of sites the user keeps: adding, editing, ordering, deleting, remembering the last
 * page and the icon. Wraps the DAO and the icon files so the ViewModel deals with one object.
 * Takes the DAO interface and [FaviconStore], and a clock, so JVM tests can fake all three.
 */
class SitesRepository(
    private val dao: SiteDao,
    private val faviconStore: FaviconStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** All sites in grid order. */
    val sites: Flow<List<Site>> = dao.observeAll()

    suspend fun site(id: Long): Site? = dao.get(id)

    /** Adds a site at the end of the grid and returns it with its new id. [url] must be normalised. */
    suspend fun add(name: String, url: String): Site {
        val site = Site(name = name, url = url, position = dao.maxPosition() + 1, createdAt = clock())
        return site.copy(id = dao.insert(site))
    }

    /** Adds the site unless [url] is already stored (used by the migration). */
    suspend fun addIfAbsent(name: String, url: String) {
        if (sites.first().none { it.url == url }) add(name, url)
    }

    /**
     * Changes a site's name and address. A new address starts fresh: the resume page and the icon
     * belonged to the old one, so both are dropped.
     */
    suspend fun update(id: Long, name: String, url: String) {
        val site = dao.get(id) ?: return
        if (url == site.url) {
            dao.update(site.copy(name = name))
            return
        }
        dao.update(site.copy(name = name, url = url, lastUrl = null, faviconUpdatedAt = null, faviconSizePx = null))
        faviconStore.delete(id)
    }

    suspend fun delete(id: Long) {
        dao.delete(id)
        faviconStore.delete(id)
    }

    /** Stores the grid order: [ids] get positions 0, 1, 2... in one transaction. */
    suspend fun reorder(ids: List<Long>) = dao.reorder(ids)

    suspend fun rememberPage(id: Long, url: String) = dao.updateLastUrl(id, url)

    /** Remembers how the remote works on this site. */
    suspend fun setNavigationMode(id: Long, mode: NavigationMode) = dao.updateNavigationMode(id, mode.name)

    suspend fun markOpened(id: Long) = dao.updateLastOpened(id, clock())

    /**
     * Stores [icon] for the site unless the saved one is larger (see [FaviconRules]). The tile
     * redraws because `faviconUpdatedAt` changes.
     */
    suspend fun saveFavicon(id: Long, icon: Bitmap) {
        val site = dao.get(id) ?: return
        val width = icon.width
        if (!FaviconRules.shouldReplace(width, site.faviconSizePx)) return
        if (faviconStore.save(id, icon)) dao.updateFavicon(id, clock(), width)
    }
}
