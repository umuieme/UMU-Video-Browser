package com.umuieme.videowebbrowser.data.sites

import android.graphics.Bitmap
import com.umuieme.videowebbrowser.data.NavigationMode
import kotlinx.coroutines.CancellationException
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

    /**
     * Adds a site at the end of the grid and returns it with its new id, or null when [url] is
     * already stored. [url] must be normalised.
     *
     * The unique index is the last line of defence against two quick saves racing past the
     * validator. The driver's constraint exception has no stable public type, so any failure
     * counts as "duplicate" only if the URL is stored afterwards; otherwise it is rethrown.
     */
    suspend fun add(name: String, url: String): Site? {
        val site = Site(name = name, url = url, position = dao.maxPosition() + 1, createdAt = clock())
        return try {
            site.copy(id = dao.insert(site))
        } catch (e: Exception) {
            if (e is CancellationException || sites.first().none { it.url == url }) throw e
            null
        }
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
     * Stores [icon] for the site if [FaviconRules] says it should replace the saved one; returns
     * true when it was written. [savedThisVisit] is whether an icon was already written during
     * the current visit. The tile redraws because `faviconUpdatedAt` changes.
     */
    suspend fun saveFavicon(id: Long, icon: Bitmap, savedThisVisit: Boolean): Boolean =
        saveFavicon(id, icon.width, savedThisVisit) { faviconStore.save(id, icon) }

    /** The decision and bookkeeping of [saveFavicon], with the icon reduced to its width so JVM tests need no Bitmap. */
    internal suspend fun saveFavicon(id: Long, widthPx: Int, savedThisVisit: Boolean, write: suspend () -> Boolean): Boolean {
        val site = dao.get(id) ?: return false
        if (!FaviconRules.shouldReplace(widthPx, site.faviconSizePx, savedThisVisit)) return false
        if (!write()) return false
        dao.updateFavicon(id, clock(), widthPx)
        return true
    }
}
