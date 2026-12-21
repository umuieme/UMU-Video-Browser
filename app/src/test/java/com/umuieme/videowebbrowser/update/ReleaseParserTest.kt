package com.umuieme.videowebbrowser.update

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ReleaseParserTest {

    private fun asset(name: String, url: String = "https://example.test/$name", digest: String? = "\"sha256:ABCD\"") =
        """{"name":"$name","browser_download_url":"$url","size":1234,"digest":$digest}"""

    private fun release(
        tag: String = "v1.2.0",
        assets: List<String> = listOf(asset("App-1.2.0.aab"), asset("App-1.2.0.apk.sha256"), asset("App-1.2.0.apk")),
        body: String? = "\"Notes\"",
        extra: String = "",
    ) = """{"tag_name":"$tag","body":$body,"assets":[${assets.joinToString(",")}]$extra}"""

    @Test
    fun `picks the apk among the release files`() {
        assertEquals(
            AppUpdate(AppVersion(1, 2, 0), "Notes", "https://example.test/App-1.2.0.apk", 1234, "abcd"),
            ReleaseParser.parse(release()),
        )
    }

    @Test
    fun `missing digest and notes are allowed`() {
        val update = checkNotNull(ReleaseParser.parse(release(assets = listOf(asset("a.apk", digest = null)), body = null)))
        assertNull(update.sha256)
        assertEquals("", update.notes)
    }

    @Test
    fun `releases that can't be offered are skipped`() {
        assertNull(ReleaseParser.parse(release(assets = listOf(asset("App.aab")))))
        assertNull(ReleaseParser.parse(release(tag = "nightly")))
        assertNull(ReleaseParser.parse(release(extra = ""","prerelease":true""")))
        assertNull(ReleaseParser.parse(release(extra = ""","draft":true""")))
        assertNull(ReleaseParser.parse(release(assets = listOf(asset("a.apk", url = "http://example.test/a.apk")))))
    }

    @Test
    fun `something that isn't a release throws`() {
        assertThrows(JSONException::class.java) { ReleaseParser.parse("<html>") }
        assertThrows(JSONException::class.java) { ReleaseParser.parse("{}") }
    }

    @Test
    fun `generated notes become plain text`() {
        val markdown = """
            ## What's Changed
            * feat: in-app updates by @someone in https://github.com/o/r/pull/8
            * fix: keep held keys by @some-one in https://github.com/o/r/pull/7

            **Full Changelog**: https://github.com/o/r/compare/v1.0.0...v1.1.0
        """.trimIndent()
        assertEquals("• feat: in-app updates\n• fix: keep held keys", ReleaseParser.plainNotes(markdown))
    }
}
