package com.umuieme.videowebbrowser.update

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException

/** Where updates come from. An interface so tests need no network. */
interface UpdateSource {

    /** The newest published release, or null if there is none to offer. Throws [IOException] if it can't tell. */
    suspend fun latest(): AppUpdate?

    /**
     * Downloads the APK of [update] and returns the verified file. A complete earlier download of
     * the same release is reused.
     *
     * @param onProgress called with 0 to 100, once per change.
     * @throws IOException on a network error, or if the file doesn't match what GitHub announced.
     */
    suspend fun download(update: AppUpdate, onProgress: (Int) -> Unit): File

    /** Deletes a downloaded APK, if there is one. */
    suspend fun clear()
}

/**
 * [UpdateSource] for the GitHub releases of [repo] (`owner/name`). HttpURLConnection is part of
 * the platform, which is enough for one small request and one download.
 *
 * @param directory a folder in the cache, shared with the installer (see res/xml/update_paths.xml).
 */
class GitHubUpdateSource(
    private val repo: String,
    private val directory: File,
    private val open: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
) : UpdateSource {

    override suspend fun latest(): AppUpdate? = withContext(Dispatchers.IO) {
        connect("https://api.github.com/repos/$repo/releases/latest") { connection ->
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> try {
                    ReleaseParser.parse(connection.inputStream.bufferedReader().use { it.readText() })
                } catch (e: JSONException) {
                    throw IOException("Unreadable release", e)
                }
                // The repository has no published release yet.
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw IOException("HTTP $code")
            }
        }
    }

    override suspend fun download(update: AppUpdate, onProgress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val apk = File(directory, APK_NAME)
        if (apk.length() == update.sizeBytes && update.sha256 != null && sha256(apk) == update.sha256) return@withContext apk

        clearFiles()
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Can't create $directory")
        val partial = File(directory, PARTIAL_NAME)
        try {
            connect(update.apkUrl) { connection ->
                if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}")
                writeVerified(connection, partial, update, onProgress)
            }
            // Renamed only once verified, so APK_NAME is never a half-written file.
            if (!partial.renameTo(apk)) throw IOException("Can't rename $partial")
        } finally {
            partial.delete()
        }
        apk
    }

    override suspend fun clear() = withContext(Dispatchers.IO) { clearFiles() }

    private fun clearFiles() {
        File(directory, APK_NAME).delete()
        File(directory, PARTIAL_NAME).delete()
    }

    private suspend fun writeVerified(
        connection: HttpURLConnection,
        target: File,
        update: AppUpdate,
        onProgress: (Int) -> Unit,
    ) {
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        var lastPercent = -1
        connection.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    // Blocking reads don't notice cancellation by themselves.
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    written += count
                    if (written > update.sizeBytes) throw IOException("Larger than announced")
                    output.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    val percent = (written * 100 / update.sizeBytes).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        onProgress(percent)
                    }
                }
            }
        }
        if (written != update.sizeBytes) throw IOException("Got $written of ${update.sizeBytes} bytes")
        if (update.sha256 != null && digest.digest().toHex() != update.sha256) throw IOException("Checksum mismatch")
    }

    private inline fun <T> connect(url: String, use: (HttpURLConnection) -> T): T {
        val connection = open(url)
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // GitHub requires a User-Agent; the platform's default would name the TV model.
            connection.setRequestProperty("User-Agent", "UmuVideoBrowser")
            return use(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    internal companion object {
        const val APK_NAME = "update.apk"
        const val PARTIAL_NAME = "update.part"
        private const val TIMEOUT_MS = 15_000
        private const val BUFFER_BYTES = 64 * 1024
    }
}
