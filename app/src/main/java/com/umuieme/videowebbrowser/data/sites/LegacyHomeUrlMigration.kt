package com.umuieme.videowebbrowser.data.sites

import com.umuieme.videowebbrowser.data.SettingsRepository
import kotlinx.coroutines.flow.first

/**
 * Legacy: builds before the sites list kept one site in the `home_url` setting. This turns it
 * into the first site and skips onboarding for that user. Runs at every start and does nothing
 * once the key is gone.
 *
 * Order matters for crash safety: the insert is idempotent (it skips a URL that is already
 * stored) and comes first, then one DataStore write marks onboarding done and removes the key.
 * A crash in between only repeats a no-op insert on the next start.
 */
class LegacyHomeUrlMigration(
    private val settings: SettingsRepository,
    private val sites: SitesRepository,
) {

    suspend fun run() {
        val legacyUrl = settings.legacyHomeUrl.first() ?: return
        sites.addIfAbsent(SiteLabels.defaultName(legacyUrl), legacyUrl)
        settings.clearLegacyHomeUrlAndFinishOnboarding()
    }
}
