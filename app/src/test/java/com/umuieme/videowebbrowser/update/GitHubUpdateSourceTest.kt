package com.umuieme.videowebbrowser.update

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GitHubUpdateSourceTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(200_000) { (it % 251).toByte() }
    private val sha256 = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private val update = AppUpdate(AppVersion(1, 2, 0), "", "https://example.test/a.apk", content.size.toLong(), sha256)

    private val requests = mutableListOf<String>()
    private var status = 200
    private var response = content
    private lateinit var directory: File
    private lateinit var source: GitHubUpdateSource

    private inner class FakeConnection(url: String) : HttpURLConnection(URL(url)) {
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getInputStream(): InputStream = ByteArrayInputStream(response)
    }

    @Before
    fun setUp() {
        directory = File(folder.root, "updates")
        source = GitHubUpdateSource("owner/repo", directory) { requests += it; FakeConnection(it) }
    }

    private fun download(update: AppUpdate = this.update, onProgress: (Int) -> Unit = {}) =
        runBlocking { source.download(update, onProgress) }

    private fun assertNothingKept() = assertEquals(emptyList<String>(), directory.list().orEmpty().toList())

    @Test
    fun `asks for the latest release of the repository`() = runBlocking {
        response = """{"tag_name":"v1.2.0","assets":[{"name":"a.apk","browser_download_url":"https://example.test/a.apk","size":1}]}"""
            .toByteArray()
        assertEquals(AppVersion(1, 2, 0), source.latest()?.version)
        assertEquals(listOf("https://api.github.com/repos/owner/repo/releases/latest"), requests)
    }

    @Test
    fun `no release yet is not an error, everything else is`() {
        status = 404
        assertNull(runBlocking { source.latest() })
        status = 403 // GitHub's rate limit
        assertThrows(IOException::class.java) { runBlocking { source.latest() } }
        status = 200
        response = "<html>sign in to the hotel wifi</html>".toByteArray()
        assertThrows(IOException::class.java) { runBlocking { source.latest() } }
    }

    @Test
    fun `downloads, verifies and reports progress up to 100`() {
        val progress = mutableListOf<Int>()
        val apk = download { progress += it }
        assertArrayEquals(content, apk.readBytes())
        assertEquals(100, progress.last())
        assertEquals(progress.distinct().sorted(), progress)
    }

    @Test
    fun `a finished download is reused`() {
        val first = download()
        assertEquals(first, download())
        assertEquals(1, requests.size)
    }

    @Test
    fun `a damaged earlier download is fetched again`() {
        download().writeBytes(ByteArray(content.size))
        assertArrayEquals(content, download().readBytes())
        assertEquals(2, requests.size)
    }

    @Test
    fun `a wrong checksum is refused and deleted`() {
        response = content.copyOf().also { it[5] = 99 }
        assertThrows(IOException::class.java) { download() }
        assertNothingKept()
    }

    @Test
    fun `a wrong size is refused and deleted, with or without a checksum`() {
        listOf(content.copyOf(1000), content + 1).forEach {
            response = it
            assertThrows(IOException::class.java) { download(update.copy(sha256 = null)) }
            assertNothingKept()
        }
    }

    @Test
    fun `an http error is refused`() {
        status = 500
        assertThrows(IOException::class.java) { download() }
        assertNothingKept()
    }

    @Test
    fun `clear deletes the download`() {
        assertTrue(download().exists())
        runBlocking { source.clear() }
        assertNothingKept()
    }
}
