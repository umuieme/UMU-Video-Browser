package com.umuieme.videowebbrowser.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Top-level property delegate: creates at most one DataStore per process for the file
 * "settings.preferences_pb". Two DataStore instances on the same file would throw, which is
 * why this lives at file level rather than inside the class.
 */
internal val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * App settings backed by DataStore Preferences. Reads are exposed as Flows so the UI updates
 * automatically when a value changes; writes are suspend functions that run off the main thread.
 *
 * Takes the [DataStore] (not a Context) so tests can use a store in a temporary file.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    // An unreadable file means "no settings", which sends the user back to onboarding instead of
    // crashing. Any other exception is a bug and is rethrown.
    private val prefs: Flow<Preferences> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

    /** True once first-run onboarding has been completed (or skipped by the old-install migration). */
    val onboardingDone: Flow<Boolean> = prefs
        .map { prefs -> prefs[Keys.ONBOARDING_DONE] ?: false }
        .distinctUntilChanged()

    /** The colour scheme the app UI uses; [ThemeMode.Dark] until the user chooses. */
    val themeMode: Flow<ThemeMode> = prefs
        .map { prefs -> ThemeMode.fromStored(prefs[Keys.THEME_MODE]) }
        .distinctUntilChanged()

    /**
     * The single site that versions before the sites list saved as `home_url`. Exists only for
     * [com.umuieme.videowebbrowser.data.sites.LegacyHomeUrlMigration]; null on new installs and
     * once the migration has run.
     */
    val legacyHomeUrl: Flow<String?> = prefs
        .map { prefs -> prefs[Keys.LEGACY_HOME_URL] }
        .distinctUntilChanged()

    /**
     * Registrable domains the user chose "Always allow" for (see DomainUtils). Navigations to
     * them never ask, and the ad blocker never blocks them.
     */
    val allowedDomains: Flow<Set<String>> = prefs
        .map { prefs -> prefs[Keys.ALLOWED_DOMAINS].orEmpty() }
        .distinctUntilChanged()

    /** All browsing options together; a stored zoom that isn't a known level is snapped. */
    val browserSettings: Flow<BrowserSettings> = prefs
        .map { prefs ->
            BrowserSettings(
                desktopMode = prefs[Keys.DESKTOP_MODE] ?: false,
                // The key keeps its old Boolean form so installs from before the setting became a choice keep it.
                defaultNavigationMode = if (prefs[Keys.DPAD_MODE] == true) NavigationMode.DPad else NavigationMode.Pointer,
                zoomPercent = ZoomLevels.snap(prefs[Keys.PAGE_ZOOM_PERCENT] ?: ZoomLevels.DEFAULT),
                searchEngine = SearchEngine.fromStored(prefs[Keys.SEARCH_ENGINE]),
                forceDark = prefs[Keys.FORCE_DARK] ?: false,
                adBlocking = prefs[Keys.AD_BLOCKING] ?: true,
                autoUpdateCheck = prefs[Keys.AUTO_UPDATE_CHECK] ?: true,
            )
        }
        .distinctUntilChanged()

    /** When the last successful update check ran (epoch milliseconds), 0 if never. */
    val lastUpdateCheck: Flow<Long> = prefs
        .map { prefs -> prefs[Keys.LAST_UPDATE_CHECK] ?: 0L }
        .distinctUntilChanged()

    /**
     * Migration only: marks onboarding done and removes the legacy `home_url` in one atomic
     * write, so the two can never disagree after a crash.
     */
    suspend fun clearLegacyHomeUrlAndFinishOnboarding() {
        dataStore.edit { prefs ->
            prefs[Keys.ONBOARDING_DONE] = true
            prefs.remove(Keys.LEGACY_HOME_URL)
        }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[Keys.THEME_MODE] = mode.name }
    }

    /** Writes the legacy key the way an old build did, so migration tests can start from it. */
    internal suspend fun writeLegacyHomeUrl(url: String) {
        dataStore.edit { prefs -> prefs[Keys.LEGACY_HOME_URL] = url }
    }

    /** Adds a registrable domain to the allowlist. edit() is atomic, so concurrent adds don't lose entries. */
    suspend fun addAllowedDomain(domain: String) {
        dataStore.edit { prefs -> prefs[Keys.ALLOWED_DOMAINS] = prefs[Keys.ALLOWED_DOMAINS].orEmpty() + domain }
    }

    /** Removes a domain from the allowlist; used by the Settings screen. */
    suspend fun removeAllowedDomain(domain: String) {
        dataStore.edit { prefs -> prefs[Keys.ALLOWED_DOMAINS] = prefs[Keys.ALLOWED_DOMAINS].orEmpty() - domain }
    }

    suspend fun setDesktopMode(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.DESKTOP_MODE] = enabled }
    }

    suspend fun setDefaultNavigationMode(mode: NavigationMode) {
        dataStore.edit { prefs -> prefs[Keys.DPAD_MODE] = mode == NavigationMode.DPad }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        dataStore.edit { prefs -> prefs[Keys.SEARCH_ENGINE] = engine.name }
    }

    suspend fun setForceDark(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.FORCE_DARK] = enabled }
    }

    suspend fun setAdBlocking(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.AD_BLOCKING] = enabled }
    }

    suspend fun setAutoUpdateCheck(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[Keys.AUTO_UPDATE_CHECK] = enabled }
    }

    suspend fun setLastUpdateCheck(timeMs: Long) {
        dataStore.edit { prefs -> prefs[Keys.LAST_UPDATE_CHECK] = timeMs }
    }

    /**
     * Replaces the stored zoom with [step] of it, read and written in one DataStore edit, so two
     * quick presses each move a step (reading the UI state could see the old value twice).
     */
    suspend fun updateZoomPercent(step: (Int) -> Int) {
        dataStore.edit { prefs ->
            val current = ZoomLevels.snap(prefs[Keys.PAGE_ZOOM_PERCENT] ?: ZoomLevels.DEFAULT)
            prefs[Keys.PAGE_ZOOM_PERCENT] = ZoomLevels.snap(step(current))
        }
    }

    /** Stores [percent] snapped to the nearest [ZoomLevels] step. */
    suspend fun setZoomPercent(percent: Int) {
        dataStore.edit { prefs -> prefs[Keys.PAGE_ZOOM_PERCENT] = ZoomLevels.snap(percent) }
    }

    private object Keys {
        val LEGACY_HOME_URL = stringPreferencesKey("home_url")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ALLOWED_DOMAINS = stringSetPreferencesKey("allowed_domains")
        val DESKTOP_MODE = booleanPreferencesKey("desktop_mode")
        val DPAD_MODE = booleanPreferencesKey("dpad_mode")
        val PAGE_ZOOM_PERCENT = intPreferencesKey("page_zoom_percent")
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val FORCE_DARK = booleanPreferencesKey("force_dark")
        val AD_BLOCKING = booleanPreferencesKey("ad_blocking")
        val AUTO_UPDATE_CHECK = booleanPreferencesKey("auto_update_check")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
    }
}
