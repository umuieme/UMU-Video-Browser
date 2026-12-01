package com.umuieme.videowebbrowser.data.sites

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.scale
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Where site icons are kept on disk. An interface so JVM tests can fake the file system. */
interface FaviconStore {

    /** The file holding the icon of [siteId]; it exists only once an icon has been saved. */
    fun file(siteId: Long): File

    /** Stores [icon] for [siteId]. Returns false if it couldn't be written. */
    suspend fun save(siteId: Long, icon: Bitmap): Boolean

    /** Removes the icon of [siteId], if any. */
    suspend fun delete(siteId: Long)
}

/**
 * Keeps icons as PNG files in `filesDir/favicons/<siteId>.png`, scaled down to at most
 * [MAX_SIZE_PX] so a tile never decodes a huge bitmap. File work runs on the IO dispatcher.
 * No image library: tiles decode the file with BitmapFactory.
 */
class FileFaviconStore(context: Context) : FaviconStore {

    private val directory = File(context.applicationContext.filesDir, "favicons")

    override fun file(siteId: Long) = File(directory, "$siteId.png")

    override suspend fun save(siteId: Long, icon: Bitmap): Boolean = withContext(Dispatchers.IO) {
        if (!directory.exists() && !directory.mkdirs()) return@withContext false
        val target = file(siteId)
        // Written to a temp file and renamed, so a tile never decodes a half-written icon.
        val temp = File(directory, "$siteId.png.tmp")
        val saved = try {
            val compressed = temp.outputStream().use { out -> icon.scaledDown().compress(Bitmap.CompressFormat.PNG, 100, out) }
            compressed && temp.renameTo(target)
        } catch (_: IOException) {
            false
        }
        if (!saved) temp.delete()
        saved
    }

    override suspend fun delete(siteId: Long) {
        withContext(Dispatchers.IO) { file(siteId).delete() }
    }

    private fun Bitmap.scaledDown(): Bitmap {
        val longest = maxOf(width, height)
        if (longest <= MAX_SIZE_PX) return this
        val ratio = MAX_SIZE_PX.toFloat() / longest
        return scale(maxOf(1, (width * ratio).toInt()), maxOf(1, (height * ratio).toInt()))
    }

    private companion object {
        const val MAX_SIZE_PX = 128
    }
}
