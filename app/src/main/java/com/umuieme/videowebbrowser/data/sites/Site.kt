package com.umuieme.videowebbrowser.data.sites

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey

/**
 * One site on the home grid. A row of the `sites` table.
 *
 * @property id generated key; 0 while the site is not stored yet.
 * @property name label under the tile.
 * @property url normalised start URL (see UrlNormalizer). Unique: the same site can't be added twice.
 * @property lastUrl the page the user was last on inside this site, or null if none was saved yet.
 *   Opening the site resumes here.
 * @property position order on the grid, ascending.
 * @property faviconUpdatedAt when the stored icon was written, or null for "no icon" (the tile then
 *   shows a letter). It doubles as a cache key, so a new icon makes the tile redraw.
 * @property faviconSizePx width of the stored icon, used to keep the larger of two icons.
 * @property createdAt epoch milliseconds when the site was added.
 * @property lastOpenedAt epoch milliseconds of the last time it was opened, or null if never.
 * @property navigationMode `"Pointer"` or `"DPad"`: how the remote was last used on this site, or
 *   null = the default from Settings. Stored as text and mapped in Kotlin (see NavigationMode), so
 *   an unknown value can never crash.
 */
@Entity(tableName = "sites", indices = [Index(value = ["url"], unique = true)])
data class Site(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val lastUrl: String? = null,
    val position: Int,
    val faviconUpdatedAt: Long? = null,
    val faviconSizePx: Int? = null,
    val createdAt: Long,
    val lastOpenedAt: Long? = null,
    val navigationMode: String? = null,
)
