package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.browser.UrlNormalizer
import com.umuieme.videowebbrowser.browser.UrlResult
import com.umuieme.videowebbrowser.data.NavigationMode
import com.umuieme.videowebbrowser.data.SettingsRepository
import kotlinx.coroutines.flow.first

/** One line of dev-sites.txt. [name] null = the default name; [mode] null = the default mode. */
data class DevSite(val name: String?, val url: String, val mode: NavigationMode?)

/**
 * Debug builds only: the sites from the untracked `dev-sites.txt` (copied into
 * `BuildConfig.DEV_SITES` by Gradle), so a fresh install, for example after the UI tests
 * uninstalled the app, starts on Home with the sites already there instead of onboarding.
 *
 * Runs at every start, like [LegacyHomeUrlMigration]. A site whose address is already stored is
 * left alone, so names, modes and the order you changed in the app stay. A dev site you delete
 * in the app comes back at the next start: remove it from the file for good.
 */
class DevSitesSeeder(
    private val fileText: String,
    private val settings: SettingsRepository,
    private val sites: SitesRepository,
) {

    suspend fun run() {
        val wanted = parse(fileText).mapNotNull { site ->
            (UrlNormalizer.normalize(site.url) as? UrlResult.Valid)?.let { site.copy(url = it.url) }
        }
        if (wanted.isEmpty()) return
        for (site in wanted) {
            if (sites.sites.first().any { it.url == site.url }) continue
            val added = sites.add(site.name ?: SiteLabels.defaultName(site.url), site.url) ?: continue
            site.mode?.let { sites.setNavigationMode(added.id, it) }
        }
        // There are sites now, so there's nothing for onboarding to set up.
        if (!settings.onboardingDone.first()) settings.setOnboardingDone(true)
    }

    companion object {
        /**
         * Parses the file: one site per line as `url`, `name | url` or `name | url | dpad`
         * (or `pointer`). Blank lines and lines starting with `#` are skipped, and so are lines
         * whose mode is misspelt, so a typo can't silently pick the wrong mode.
         */
        fun parse(text: String): List<DevSite> = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { line ->
                val parts = line.split('|').map { it.trim() }
                when (parts.size) {
                    1 -> DevSite(name = null, url = parts[0], mode = null)
                    2 -> DevSite(name = parts[0].ifEmpty { null }, url = parts[1], mode = null)
                    3 -> {
                        val mode = parseMode(parts[2]) ?: return@mapNotNull null
                        DevSite(name = parts[0].ifEmpty { null }, url = parts[1], mode = mode)
                    }
                    else -> null
                }
            }
            .filter { it.url.isNotEmpty() }
            .toList()

        private fun parseMode(value: String): NavigationMode? = when (value.lowercase()) {
            "dpad", "d-pad" -> NavigationMode.DPad
            "pointer" -> NavigationMode.Pointer
            else -> null
        }
    }
}
