package com.umuieme.videowebbrowser.update

import org.json.JSONException
import org.json.JSONObject

/**
 * A published release that can be downloaded.
 *
 * @param notes the release notes as plain text, possibly empty.
 * @param sizeBytes the APK's exact size, as GitHub reports it.
 * @param sha256 the APK's checksum in lower-case hex, or null if GitHub reported none.
 */
data class AppUpdate(
    val version: AppVersion,
    val notes: String,
    val apkUrl: String,
    val sizeBytes: Long,
    val sha256: String?,
)

/** Reads GitHub's "latest release" JSON. Pure, so the rules are unit-tested without a network. */
object ReleaseParser {

    private const val DIGEST_PREFIX = "sha256:"
    private val AUTHOR_SUFFIX = Regex("""\s+by @\S+ in https?://\S+$""")
    private val BULLET = Regex("""^[*-]\s+""")

    /**
     * The release, or null if it can't be offered: a draft or pre-release, a tag that isn't a
     * version, or no APK attached.
     *
     * @throws JSONException if [json] isn't a release at all.
     */
    fun parse(json: String): AppUpdate? {
        val release = JSONObject(json)
        val version = AppVersion.parse(release.getString("tag_name")) ?: return null
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
        val assets = release.getJSONArray("assets")
        val apk = (0 until assets.length()).map(assets::getJSONObject)
            .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
        val url = apk.getString("browser_download_url")
        if (!url.startsWith("https://")) return null
        return AppUpdate(
            version = version,
            // isNull first: optString turns a JSON null into the text "null".
            notes = if (release.isNull("body")) "" else plainNotes(release.getString("body")),
            apkUrl = url,
            sizeBytes = apk.getLong("size"),
            sha256 = apk.optString("digest").takeIf { it.startsWith(DIGEST_PREFIX) }
                ?.removePrefix(DIGEST_PREFIX)?.lowercase(),
        )
    }

    /**
     * GitHub's generated notes are Markdown with links and author names, which a TV can't follow.
     * Keeps the text of each change and drops headings, the "Full Changelog" line and "by @x in URL".
     */
    internal fun plainNotes(markdown: String): String = markdown.lines()
        .map { it.trim() }
        .filterNot { it.isEmpty() || it.startsWith("#") || it.startsWith("**Full Changelog**") || it.startsWith("<!--") }
        .joinToString("\n") { it.replace(AUTHOR_SUFFIX, "").replace(BULLET, "• ") }
}
