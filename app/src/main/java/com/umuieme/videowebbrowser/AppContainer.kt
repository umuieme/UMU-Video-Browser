package com.umuieme.videowebbrowser

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.umuieme.videowebbrowser.browser.BrowsingDataCleaner
import com.umuieme.videowebbrowser.browser.PageScripts
import com.umuieme.videowebbrowser.browser.WebDarkening
import com.umuieme.videowebbrowser.browser.WebViewDataCleaner
import com.umuieme.videowebbrowser.browser.policy.AdBlocker
import com.umuieme.videowebbrowser.browser.policy.AdBlockerHolder
import com.umuieme.videowebbrowser.data.SettingsRepository
import com.umuieme.videowebbrowser.data.bookmarks.BookmarkDao
import com.umuieme.videowebbrowser.data.bookmarks.BookmarksRepository
import com.umuieme.videowebbrowser.data.history.HistoryDao
import com.umuieme.videowebbrowser.data.history.HistoryRepository
import com.umuieme.videowebbrowser.data.settingsDataStore
import com.umuieme.videowebbrowser.data.sites.AppDatabase
import com.umuieme.videowebbrowser.data.sites.DevSitesSeeder
import com.umuieme.videowebbrowser.data.sites.FaviconStore
import com.umuieme.videowebbrowser.data.sites.FileFaviconStore
import com.umuieme.videowebbrowser.data.sites.LegacyHomeUrlMigration
import com.umuieme.videowebbrowser.data.sites.SitesRepository
import com.umuieme.videowebbrowser.data.sites.SiteDao
import com.umuieme.videowebbrowser.update.AppUpdater
import com.umuieme.videowebbrowser.update.AppVersion
import com.umuieme.videowebbrowser.update.GitHubUpdateSource
import com.umuieme.videowebbrowser.update.SystemUpdateInstaller
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Manual dependency injection: the one place that knows how to build app-wide objects.
 * Created once by [VideoWebBrowserApp]; anything that needs a dependency asks the container
 * instead of constructing it, so every caller shares the same instance.
 */
class AppContainer(private val context: Context) {

    /**
     * Lives as long as the process. SupervisorJob: one failed child (e.g. a broken asset) doesn't
     * cancel the others. Never cancelled, because the Application is never destroyed.
     */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settingsRepository: SettingsRepository by lazy { SettingsRepository(context.applicationContext.settingsDataStore) }

    /**
     * The app database (sites, history, bookmarks). Room 3 needs an explicit SQLite driver; [AndroidSQLiteDriver] uses the
     * platform's SQLite. Built on first use, and Room opens the file lazily on the first query.
     */
    val database: AppDatabase by lazy {
        Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "vwb.db")
            .setDriver(AndroidSQLiteDriver())
            .build()
    }

    val siteDao: SiteDao get() = database.siteDao()

    val historyDao: HistoryDao get() = database.historyDao()

    val bookmarkDao: BookmarkDao get() = database.bookmarkDao()

    val faviconStore: FaviconStore by lazy { FileFaviconStore(context) }

    val sitesRepository: SitesRepository by lazy { SitesRepository(siteDao, faviconStore) }

    val historyRepository: HistoryRepository by lazy { HistoryRepository(historyDao) }

    val bookmarksRepository: BookmarksRepository by lazy { BookmarksRepository(bookmarkDao) }

    /** Turns a pre-sites `home_url` into the first site; run once at startup. */
    val legacyHomeUrlMigration: LegacyHomeUrlMigration by lazy {
        LegacyHomeUrlMigration(settingsRepository, sitesRepository)
    }

    /**
     * False turns dev sites off. The UI tests set it before launching: they run the debug build,
     * and each test needs exactly the sites (or onboarding) it set up itself.
     */
    var devSitesEnabled = true

    /** Debug builds with a dev-sites.txt: adds those sites at start. Null otherwise. */
    val devSitesSeeder: DevSitesSeeder?
        get() = if (devSitesEnabled && BuildConfig.DEBUG && BuildConfig.DEV_SITES.isNotBlank()) {
            DevSitesSeeder(BuildConfig.DEV_SITES, settingsRepository, sitesRepository)
        } else {
            null
        }

    /**
     * Finds and installs new versions from GitHub Releases. Null in builds that can't update
     * themselves (debug, and the App Bundle for Google Play; see vwb.updateRepo in build.gradle.kts).
     * The UI tests replace it before launching.
     */
    var appUpdater: AppUpdater? = createAppUpdater()

    private fun createAppUpdater(): AppUpdater? {
        if (BuildConfig.UPDATE_REPO.isEmpty()) return null
        val version = AppVersion.parse(BuildConfig.VERSION_NAME) ?: return null
        return AppUpdater(
            source = GitHubUpdateSource(BuildConfig.UPDATE_REPO, File(context.cacheDir, "updates")),
            installer = SystemUpdateInstaller(context),
            settings = settingsRepository,
            currentVersion = version,
        )
    }

    /** On-demand page scripts (scroll locator, close popup), shared by Back handling and scroll mode. */
    val pageScripts: PageScripts by lazy { PageScripts(context.assets) }

    /** Clears cookies, site storage and the cache for Settings. */
    val browsingDataCleaner: BrowsingDataCleaner by lazy { WebViewDataCleaner(context.applicationContext) }

    /** Whether the installed WebView can darken pages; decides if the Force dark row is usable. */
    val forceDarkSupported: Boolean by lazy { WebDarkening.isSupported() }

    /** Empty until [loadAdBlocklist] finishes; WebView clients treat empty as "block nothing". */
    val adBlockerHolder = AdBlockerHolder()

    /**
     * Parses the ad-domain list on the IO dispatcher (a thread pool for blocking file/network
     * work), so app start and the first frame aren't delayed by ~76k lines of parsing.
     */
    fun loadAdBlocklist() {
        appScope.launch(Dispatchers.IO) {
            val start = SystemClock.elapsedRealtime()
            try {
                val neverBlock = loadNeverBlock()
                val blocker = context.assets.open(BLOCKLIST_ASSET).bufferedReader().use { reader ->
                    AdBlocker.parse(reader, expectedSize = EXPECTED_DOMAINS, neverBlock = neverBlock)
                }
                adBlockerHolder.adBlocker = blocker
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "Loaded ${blocker.size} ad domains in ${SystemClock.elapsedRealtime() - start} ms")
                }
            } catch (e: IOException) {
                // A missing list must not break browsing: navigation policy still works without it.
                Log.e(TAG, "Ad blocklist unavailable", e)
            }
        }
    }

    /** The never-block list; a missing file only means nothing is exempted. */
    private fun loadNeverBlock(): Set<String> = try {
        context.assets.open(NEVER_BLOCK_ASSET).bufferedReader().use(AdBlocker::parseList)
    } catch (e: IOException) {
        Log.e(TAG, "Never-block list unavailable", e)
        emptySet()
    }

    private companion object {
        const val TAG = "VWB-AdBlock"
        const val NEVER_BLOCK_ASSET = "blocklist/never-block.txt"
        const val BLOCKLIST_ASSET = "blocklist/ad-domains.txt"
        const val EXPECTED_DOMAINS = 80_000
    }
}
