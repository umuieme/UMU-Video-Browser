package com.umuieme.videowebbrowser.data.sites

import android.graphics.Bitmap
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** In-memory [SiteDao] for JVM tests. Mimics Room: ids count up, a duplicate url is rejected. */
class FakeSiteDao : SiteDao {
    private val table = MutableStateFlow<List<Site>>(emptyList())
    private var nextId = 1L

    val rows: List<Site> get() = table.value.sortedWith(compareBy({ it.position }, { it.id }))

    override fun observeAll(): Flow<List<Site>> = table.map { list -> list.sortedWith(compareBy({ it.position }, { it.id })) }

    override suspend fun get(id: Long): Site? = table.value.firstOrNull { it.id == id }

    override suspend fun maxPosition(): Int = table.value.maxOfOrNull { it.position } ?: -1

    override suspend fun insert(site: Site): Long {
        check(table.value.none { it.url == site.url }) { "UNIQUE constraint failed: sites.url" }
        val id = nextId++
        table.value = table.value + site.copy(id = id)
        return id
    }

    override suspend fun update(site: Site) = change(site.id) { site }

    override suspend fun delete(id: Long) {
        table.value = table.value.filterNot { it.id == id }
    }

    override suspend fun updateLastUrl(id: Long, lastUrl: String?) = change(id) { it.copy(lastUrl = lastUrl) }

    override suspend fun updateLastOpened(id: Long, openedAt: Long) = change(id) { it.copy(lastOpenedAt = openedAt) }

    override suspend fun updateFavicon(id: Long, updatedAt: Long?, sizePx: Int?) =
        change(id) { it.copy(faviconUpdatedAt = updatedAt, faviconSizePx = sizePx) }

    override suspend fun updateNavigationMode(id: Long, mode: String?) = change(id) { it.copy(navigationMode = mode) }

    override suspend fun updatePosition(id: Long, position: Int) = change(id) { it.copy(position = position) }

    private fun change(id: Long, transform: (Site) -> Site) {
        table.value = table.value.map { if (it.id == id) transform(it) else it }
    }
}

/** [FaviconStore] that only records what was asked of it (no file is written). */
class FakeFaviconStore : FaviconStore {
    val deleted = mutableListOf<Long>()
    val saved = mutableListOf<Long>()
    override fun file(siteId: Long) = File("favicons/$siteId.png")
    override suspend fun save(siteId: Long, icon: Bitmap): Boolean {
        saved += siteId
        return true
    }
    override suspend fun delete(siteId: Long) {
        deleted += siteId
    }
}
