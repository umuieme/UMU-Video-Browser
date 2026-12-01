# Milestone 8: Onboarding, sites & home screen

## Goal

The app stops being a one-site shell. A first-run onboarding asks how the remote should work
(pointer or D-pad), which theme to use and the first site to add. After that the app opens on a
home grid of the user's sites, each shown with its favicon or a coloured letter tile. Sites can be
added, edited, moved and deleted with the remote. Opening a site resumes the page you were last on
there, and pressing Back when the site has no more history returns to the home grid. Existing
installs keep their saved site: it becomes the first tile, and onboarding is skipped.

## Out of scope

- **D-pad spatial navigation, per-site navigation mode** (Milestone 9). The onboarding choice
  writes the existing global `dpadMode` setting. M11 turns that into "default navigation mode".
- **Address bar, history screen, bookmarks, Back/Forward/Address bar menu items** (Milestone 10).
- **Settings rows for theme, default navigation mode, search engine, force-dark websites, the ad
  blocking toggle, clearing data, replaying onboarding, theme polish across all screens,
  dead-code sweep** (Milestone 11). This milestone adds the stored theme value and a light colour
  scheme because onboarding asks for a theme. Changing the theme later is an M11 Settings row.
- Downloading favicons or apple-touch icons over the network. Icons only come from
  `WebChromeClient.onReceivedIcon` while a site is open.
- Restoring scroll position or WebView back/forward history when a site is reopened. Only the URL
  is resumed.
- Per-site zoom, desktop UA or allowlist. The allowlist stays global (that's in the milestone text).
- targetSdk stays 35. Hold-Back detection stays in `MainActivity.dispatchKeyEvent`, unchanged.
- No signing, keystore, secrets or release changes.

## Technical approach

### Data: Room for sites, DataStore for settings

Sites are a list the user edits (insert, update, reorder, delete), which is why the milestone
picks a database. Settings stay in DataStore Preferences as decided.

- **Room** (see DECISION NEEDED 2: Room 3.0, package `androidx.room3`, KSP-only). Room is
  Android's SQLite object mapper. You declare an `@Entity` (table), a `@Dao` interface (queries)
  and an abstract `@Database`, and the KSP code generator writes the implementation at compile
  time. A `sites` table with one entity `Site`:
  `id` (auto), `name`, `url` (normalised start URL, unique index), `lastUrl` (resume target,
  nullable), `position` (grid order), `faviconUpdatedAt` (nullable; null means letter tile, and it
  doubles as a cache key so a new icon redraws), `faviconSizePx`, `createdAt`, `lastOpenedAt`.
  `SiteDao` returns a `Flow<List<Site>>` ordered by `position, id`, plus suspend
  insert/update/delete, `updateLastUrl`, `updateLastOpened`, `updateFavicon` and a `@Transaction`
  `reorder(ids)`. The database is built in `AppContainer` with
  `Room.databaseBuilder(context, AppDatabase::class.java, "vwb.db").setDriver(AndroidSQLiteDriver())`.
  Room 3 requires a SQLite driver. The framework driver uses the platform SQLite, so the APK
  doesn't grow. The schema is exported to `app/schemas/` (Room Gradle plugin) and committed, so
  later milestones (M10 history and bookmarks) get checked migrations.
- **`SitesRepository`** wraps the DAO. It takes the `SiteDao` interface, so JVM unit tests use a
  small in-memory fake, and the real DAO is tested on the emulator with an in-memory database.
  The repository adds sites (computing `position = max + 1`), edits them (a changed URL clears
  `lastUrl` and the favicon), deletes, reorders, remembers the last page and stores favicons.
- **`FaviconStore`** writes the icon as a PNG to `filesDir/favicons/<siteId>.png` on the IO
  dispatcher (scaled to at most 128 px) and deletes it with the site. No image library: tiles
  decode the file with `BitmapFactory` in a `produceState` keyed by `(id, faviconUpdatedAt)`.
- **`SettingsRepository`** gets `onboarding_done` (Boolean) and `theme_mode` (String, an enum
  `ThemeMode { Dark, Light, System }`; unknown means Dark). The old `home_url` key becomes
  "legacy": it is read only by the migration, then removed.
- **Migrate old homeUrl.** `LegacyHomeUrlMigration.run()` runs once at startup, before the start
  screen is chosen. If `home_url` exists: insert it as a site (name = host without `www.`) unless
  that URL is already stored, then in one DataStore `edit` set `onboarding_done = true` and remove
  `home_url`. The insert comes first and is idempotent, so a crash between the two writes only
  repeats a no-op. Existing users keep their D-pad, zoom, desktop and allowlist settings, and their
  theme stays Dark (today's look).

### Navigation: one back stack, owned by the ViewModel

See DECISION NEEDED 1. Recommended: **Navigation 3** (`androidx.navigation3`, stable 1.2.x),
Google's Compose-first navigation library. With Navigation 3 the app owns the back stack as a
plain list of keys, and `NavDisplay` draws the top entry. That fits the existing rule of one
ViewModel exposing one StateFlow: the back stack is a field of the UI state. It also answers
the old `AppRoot` comment about a library adding "a second source of truth", because it doesn't.
Routes (`ui/nav/AppRoute.kt`):

```
Onboarding | Home | Browser(siteId: Long, openUrl: String) | SiteEditor(siteId: Long?) | Settings
```

`Browser.openUrl` is fixed when the route is pushed: the site's `lastUrl` or its start URL.
That matters because the browser loads in `LaunchedEffect(webView, url)`. If the URL came from
the live `Flow<Site>`, every saved "last page" would reload the WebView.

All transitions are a pure `AppNavigator` (push, pop, `openSite`, `finishOnboarding` →
`[Home, Browser]`, `afterStartup`), unit-tested on the JVM. `NavDisplay(backStack, onBack =
viewModel::navigateBack, entryProvider = …)` with the saveable-state entry decorator, so the
home grid's scroll position survives a trip into a site. Leaving the Browser route takes
`BrowserScreen` out of composition, which destroys the WebView. That's intended: the next open
resumes from `lastUrl`. Overlays that must keep the WebView alive (menu, Settings over a page)
stay overlays, as in M7.

**Startup.** `AppUiState.Loading` (black, as today) until the migration has run and
`onboarding_done` is known. Then the back stack is `[Onboarding]` or `[Home]` (DECISION NEEDED 3:
always open Home).

### The Back key across screens

Today `PageBackCallback` (close popup → history → "press again to exit") is added in
`MainActivity.onCreate`, so it's the lowest callback. `NavDisplay` registers its own Back
handler whenever the back stack has more than one entry. That handler is newer than the
Activity's callback, so it would pop the browser before the page could close a popup or go
back. Fix:

- `PageBackCallback` moves into the Browser entry. `BrowserScreen` registers it with the
  dispatcher in a `DisposableEffect` placed **before** `WebViewHost`. Callbacks are asked newest
  first, so it sits above `NavDisplay`'s handler and below everything the page adds later
  (scroll mode, pointer over video, full screen, leave-site dialog, menu, Settings overlay). The
  chain order inside the browser doesn't change.
- Its last step changes from "press again to exit" to **`onNoHistory` → back to Home**. Its
  `webView` is set directly by `BrowserScreen`, so the Activity's `onWebViewChanged` plumbing
  goes away.
- The double-press exit (`ExitConfirmation`, already pure) moves to a `BackHandler` on Home.
- Onboarding: Back on step 2 or 3 goes to the previous step. On step 1 nothing handles it, so the
  dispatcher's default finishes the Activity. SiteEditor and the Settings route are popped by
  `NavDisplay`'s handler.
- **Hold Back** (`onMenuRequested`) depends on the top route. On Browser it toggles the menu as in
  M7. On Home it opens the Settings route (DECISION NEEDED 5). Everywhere else it does nothing.
  The overlay resets to `None` whenever the Browser route is left.

### Policy trusts the current site

`NavigationGuard.loadTrusted(…, isHome = true)` currently makes the *loaded* URL's domain "home".
With resume, the loaded URL can be a deep page. A new `loadSite(webView, url, siteUrl)` seeds home
domains from a pure `HomeDomains.initial(siteUrl, url)`: the site's domain, plus the domain of
`url` (safe, because `lastUrl` is only ever saved when its domain was already home; see below).
Redirect landings are still added in `onPageStarted` as today. Other saved sites are **not**
trusted. The allowlist and allowed-once sets stay global. The guard is per WebView, and the
WebView is per site visit, so each visit starts clean.

### Resume last page per site

`PageListener` gets `onUrlChanged(url)`, called from `onPageFinished` and from
`WebViewClient.doUpdateVisitedHistory`, which also covers single-page apps that change the URL
with `history.pushState`. `BrowserScreen` forwards each change to
`viewModel.onPageVisited(siteId, url, guard.homeDomains)`. A pure
`ResumePolicy.shouldRemember(url, homeDomains)` accepts only http(s) URLs whose registrable domain
is home, which skips `about:blank`, `data:`, error pages and pages opened with "Allow once" on
another site. The ViewModel skips unchanged values and writes through the repository. Room writes
are tiny, so there's no debounce.

### Favicons and letter tiles

`BrowserWebChromeClient.onReceivedIcon(view, icon)` → `PageListener.onIcon(bitmap)` →
`BrowserScreen` → `viewModel.onFavicon(siteId, bitmap)`. The store keeps the icon if its width is
at least the stored width (`FaviconRules.shouldReplace`, pure), so a 16 px icon never replaces a
192 px one, but a changed icon of the same size does. Until an icon arrives, the tile shows the
site's first letter (`SiteLabels.letter`: from the name, else the host without `www.`) on a colour
picked deterministically from the host (`SiteLabels.tileColorIndex`, a stable hash into a fixed
palette of eight colours). All of this is pure and unit-tested.

### Screens (all Compose for TV, overlays drawn in-window, no Compose `Dialog`)

- **Onboarding** (`ui/onboarding/`): one route with three steps held in a pure `OnboardingFlow`
  (step index plus choices, `next`/`back`, kept with `rememberSaveable`):
  1. *How do you want to use the remote?* Two large cards: **Pointer** (arrows move a pointer,
     OK clicks; recommended for most sites) and **D-pad** (arrows and OK go to sites with their
     own TV navigation). Saved to `dpadMode` on selection.
  2. *Theme:* **Dark** (preselected), **Light**, **System**. Saved and applied immediately, so
     the screen recolours as you choose.
  3. *Add your first site:* name (optional) and URL, validated like the editor. **Open** inserts
     the site, sets `onboarding_done` and replaces the back stack with `[Home, Browser(site)]`,
     so the site opens at once and Back lands on Home.
  If the app is killed mid-way, onboarding restarts with the saved choices preselected.
- **Home** (`ui/home/`): title "Your sites" with a **Settings** button top-right; a
  `LazyVerticalGrid` (5 columns) of tv-material `Card` tiles (favicon or letter, name below),
  with an **Add site** tile last; a hint line "Hold OK on a site to edit, move or delete it". On
  entry, focus goes to the last opened site's tile (`lastOpenedAt`), else the first tile. OK
  opens the site (`lastOpenedAt` updated, `Browser(id, lastUrl ?: url)` pushed). Hold OK on a tile
  (`Card(onLongClick)`, a click API, not a key modifier) opens a right-side **options panel**
  styled like the M7 menu: Open, Edit, Move, Delete. Delete asks inline ("Delete *name*?",
  **Keep** focused first, the same pattern as the M7 domain removal).
- **Move mode**: the tile gets a highlighted border and ◀ ▶ marks. While moving, Home registers a
  `KeyHandler` on the existing `KeyRouter`, so arrows are taken in `MainActivity.dispatchKeyEvent`
  (the Decision) and not by Compose focus. Arrows reorder a local copy through a pure
  `GridReorder.move(order, index, direction, columns)`. OK or Back ends move mode and persists
  with `repository.reorder(ids)`. Back reaches it through a `BackHandler`, since Back never goes
  through `KeyRouter`.
- **Site editor** (`ui/sites/SiteEditorScreen.kt`): fields Name and Website address, then
  Save/Cancel. The D-pad-friendly text field from `SetupScreen` (`TvUrlField`) is extracted to
  `ui/components/TvTextField.kt` and reused here and in onboarding. A pure
  `SiteInputValidator.validate(name, url, existing, editingId)` returns the normalised URL and
  default name, or an error (blank, invalid, unsupported scheme, already in your sites). Save →
  repository → pop to Home with the saved tile focused.
- **Browser**: as today, plus per-site wiring (siteId, siteUrl, openUrl). Error panels and the
  "WebView unavailable" and "renderer gone" panels replace **Change site** with **All sites**
  (go Home), so a broken site still can't trap the user. Menu (DECISION NEEDED 4): **Home page**
  becomes **Site start page** (`guard.loadSite(siteUrl, siteUrl)`), and a new **All sites** item
  goes Home.
- **Settings**: the "Website / Change site" section is removed (sites are managed on Home). The
  same `SettingsScreen` composable is used in two places: as the overlay over a page (Back →
  menu, as in M7) and as the `Settings` route from Home (Back pops). `SetupScreen`,
  `BrowserUiState.NeedsSetup`, `changeSite`/`cancelChangeSite`/`submitUrl` and
  `changingSite` are deleted.

### Theme

`VideoWebBrowserTheme(themeMode)` picks `darkColorScheme()` or `lightColorScheme()` (tv-material).
`System` uses `isSystemInDarkTheme()`. Many TVs report "not dark", so System often means Light;
the onboarding row says so in its subtitle. `MainActivity` passes the mode from the ViewModel's
state (Dark while loading). Pages themselves are unaffected (force-dark is M11). The pointer and
the video OSD keep their fixed colours because they're drawn over video. Full theme consistency
is M11.

## Steps

Each step ends with `./gradlew assembleDebug lint test` passing. The app runs after every step.

### 1. Room setup and the sites table

Files:
- `gradle/libs.versions.toml`: versions `ksp` (latest release, at least 2.3.1, the first KSP
  with AGP 9 built-in Kotlin support), `room3 = "3.0.3"` (or Room 2.8.5 per DECISION NEEDED 2),
  `sqlite` (androidx.sqlite, for `sqlite-framework`; skip if room3-runtime already brings
  `AndroidSQLiteDriver` transitively). Libraries `androidx-room3-runtime`,
  `androidx-room3-compiler`, `androidx-sqlite-framework`. Plugins `ksp`, `room3`.
- root `build.gradle.kts`: the two plugins with `apply false`.
- `app/build.gradle.kts`: apply `ksp` and `androidx.room3`. Add `room3 { schemaDirectory("$projectDir/schemas") }`.
  Add `implementation(room3-runtime)`, `implementation(sqlite-framework)` and `ksp(room3-compiler)`.
  Comment each block: what KSP is and why the schema is exported.
- add `data/sites/Site.kt` (the `@Entity`, unique index on `url`, KDoc per column),
  `data/sites/SiteDao.kt`, `data/sites/AppDatabase.kt` (`version = 1`, `exportSchema = true`).
- change `AppContainer.kt`: `val database by lazy { … setDriver(AndroidSQLiteDriver()) … }` and
  `val siteDao get() = database.siteDao()`.
- commit the generated `app/schemas/**/1.json`.

Check:
- build plus a new instrumented `src/androidTest/.../data/sites/SiteDaoTest.kt` (in-memory DB via
  `Room.inMemoryDatabaseBuilder`): insert and observe ordered by position; duplicate `url`
  rejected; `reorder` rewrites positions in one transaction; `updateLastUrl` and
  `updateLastOpened`; delete. Run by the tester on TV_API_31.

### 2. Pure site rules

Files (all pure Kotlin, no `android.*`):
- `data/sites/SiteLabels.kt`: `defaultName(url)` (host without `www.`), `letter(name, url)`
  (first letter or digit, upper-cased; `?` fallback), `tileColorIndex(url, paletteSize)` (a
  hand-written FNV-1a hash of the registrable domain, not `String.hashCode`, so the definition is
  ours and a site's colour never changes between app versions).
- `data/sites/SiteInputValidator.kt`: wraps `UrlNormalizer`, adds `DUPLICATE` (same normalised
  URL as another site; editing a site to its own URL is fine), trims the name, and fills the
  default name when blank. Result type `SiteInputResult.Valid(name, url)` / `Invalid(error)`.
- `data/sites/GridReorder.kt`: `move(order: List<Long>, index, direction, columns): Pair<List<Long>, Int>`.
  Left/Right move one place (stopping at the ends). Up moves one row up (no-op in the first row).
  Down moves one row down, or to the last index if the row below is shorter (no-op in the last row).
- `browser/policy/ResumePolicy.kt`: `shouldRemember(url, homeDomains)`.
- `browser/policy/HomeDomains.kt`: `initial(siteUrl, openUrl): Set<String>`.
- `data/sites/FaviconRules.kt`: `shouldReplace(newWidth, storedWidth: Int?)`.

Check: unit tests `SiteLabelsTest`, `SiteInputValidatorTest` (blank, `youtube`, `ftp://`,
duplicate, own URL while editing, default name, name trimming), `GridReorderTest` (every
direction at edges and middle, a partial last row, a single item), `ResumePolicyTest` (home
domain, subdomain of home, other domain, `about:blank`, `data:`, `intent:`), `HomeDomainsTest`
(same domain, resume URL on a redirect domain, unparsable URL), `FaviconRulesTest`.

### 3. Repositories and the homeUrl migration

Files:
- add `data/ThemeMode.kt`: enum plus `fromStored(String?)` (unknown or null → Dark).
- change `data/SettingsRepository.kt`: keys `ONBOARDING_DONE`, `THEME_MODE`. Add flows
  `onboardingDone: Flow<Boolean>` and `themeMode: Flow<ThemeMode>`, and setters. Rename
  `homeUrl`/`saveHomeUrl` to `legacyHomeUrl`/`clearLegacyHomeUrlAndFinishOnboarding()` with KDoc
  saying they exist only for the migration. Keep a test-only way to write the legacy key (an
  `internal` setter) for the migration tests.
- add `data/sites/SitesRepository.kt` over `SiteDao` and `FaviconStore` (interface plus
  `FileFaviconStore`, so JVM tests fake it): `sites: Flow<List<Site>>`, `site(id)`, `add`,
  `update` (URL change clears `lastUrl` and the favicon), `delete` (also the icon file),
  `reorder`, `rememberPage(id, url)`, `markOpened(id, now)`, `saveFavicon(id, bitmap)`.
- add `data/sites/LegacyHomeUrlMigration.kt` as described in the approach.
- change `AppContainer.kt`: `sitesRepository`, `faviconStore`, `legacyHomeUrlMigration`.

Check:
- extend `SettingsRepositoryTest`: defaults (not done, Dark); round trips; an unknown theme string
  reads as Dark.
- add `SitesRepositoryTest` (fake DAO and fake favicon store, `runTest`): positions on add;
  edit with a new URL clears `lastUrl` and deletes the icon; edit with the same URL keeps them;
  delete removes the icon; `rememberPage` writes.
- add `LegacyHomeUrlMigrationTest` (temp DataStore plus fake DAO): no legacy key → nothing
  changes, onboarding not done; legacy key → one site, done = true, key removed; running twice →
  still one site; legacy URL already present → no duplicate, key still removed.

### 4. Theme mode applied

Files:
- change `ui/theme/Theme.kt`: `VideoWebBrowserTheme(themeMode: ThemeMode = ThemeMode.Dark, …)`
  with dark, light and system handling. Update the KDoc (no longer "no light scheme").
- change `MainActivity.kt` / `ui/AppRoot.kt`: read `themeMode` from the ViewModel state and pass
  it to the theme (Dark while loading). The minimal wiring now; step 5 folds it into
  `AppUiState`.

Check: build; `@Preview`s of Setup and Settings in both schemes render (light/dark text contrast
by eye). No behaviour change for existing users.

### 5. Navigation skeleton: routes, back stack in the ViewModel, Home grid (open only)

Files:
- `libs.versions.toml` and `app/build.gradle.kts`: `androidx.navigation3:navigation3-runtime`
  and `navigation3-ui` (1.2.x). Comment: what Navigation 3 is and why the back stack lives in the
  ViewModel.
- add `ui/nav/AppRoute.kt` (sealed interface, routes above) and `ui/nav/AppNavigator.kt`
  (pure: `startStack(onboardingDone)`, `push`, `pop` (never empties the stack), `openSite`,
  `finishOnboarding(site)`, `toHome` (pops down to Home)).
- replace `ui/BrowserUiState.kt` with `ui/AppUiState.kt`: `Loading` or
  `Ready(backStack, sites, settings, themeMode, overlay, focusSiteId, sitePermissions…)`. Keep
  it one data class; the `sitePermissions` StateFlow may stay separate as today.
- change `ui/BrowserViewModel.kt` (keeps its name; it's still the app's single ViewModel): it
  takes `SettingsRepository`, `SitesRepository` and `LegacyHomeUrlMigration`. Its `init` runs
  the migration, then sets the start stack. Add `navigateBack()`, `openSite(id)`, `showHome()`,
  `openSettings()` (route or overlay, depending on the top route), `onMenuRequested()` (per
  route, see approach), `onPageVisited`, `onFavicon`. Remove `submitUrl`, `changeSite`,
  `cancelChangeSite`, `changingSite`, `setupError`. Update the factory in the companion.
- change `ui/AppRoot.kt`: `NavDisplay` with entries. **Onboarding** temporarily shows the
  existing `SetupScreen`, whose submit adds a site and finishes onboarding (the real flow arrives
  in step 10). **Home** is `ui/home/HomeScreen.kt` with the grid of tiles: letter tiles only, OK
  opens, focus restore, no Add or options yet. **Browser** is `BrowserScreen(siteId, siteUrl,
  openUrl, …)`. Remove the "a `when` is all the navigation we need" KDoc and explain the new
  setup.
- change `ui/BrowserScreen.kt`: `url` → `openUrl` plus `siteUrl`; `onChangeSite` →
  `onShowSites`.
- change `androidTest/.../BrowserTestHarness.kt` so the M7 UI tests still work: in `@Before`,
  also `database.clearAllTables()` (on a background thread). Replace `launch(homeUrl)` with
  `launchOnboarding()`, `launchHome(vararg sites)` (seeds sites plus `onboarding_done`) and
  `launchOnSite(url = "about:blank")` (seeds one site, launches, presses OK on the focused tile,
  waits for the WebView). Update `MenuAndSettingsTest` (`launchOnPage` → `launchOnSite`; test 2
  becomes "hold Back on onboarding does nothing").

Check:
- add `AppNavigatorTest`: start stacks; pop never empties; `openSite` pushes the Browser route
  with `lastUrl ?: url`; `finishOnboarding` gives `[Home, Browser]`; `toHome` from
  `[Home, Browser]` and from `[Home, Settings]`.
- add `BrowserViewModelTest` (JVM; `Dispatchers.setMain(StandardTestDispatcher())`, temp
  DataStore, fake DAO): fresh install starts on Onboarding; a legacy `home_url` starts on Home
  with one site; hold Back on Browser toggles the menu, on Home opens Settings, on Onboarding does
  nothing; leaving Browser resets the overlay.
- Manual sanity by build only (no TV).

### 6. Back chain per site, menu items, error panels

Files:
- change `browser/back/PageBackCallback.kt`: replace `onExit`/`onExitHint` with
  `onNoHistory: () -> Unit`. Move `ExitConfirmation` usage out. Update the KDoc (step 6 is now
  "back to the sites").
- change `MainActivity.kt`: no longer creates or registers `PageBackCallback`. `AppRoot` loses
  `onWebViewChanged`. Update the `dispatchKeyEvent` KDoc (the Back chain now lives in the browser
  route).
- change `ui/BrowserScreen.kt`: `remember { PageBackCallback(pageScripts, onNoHistory = onShowSites) }`,
  registered via `LocalOnBackPressedDispatcherOwner` in a `DisposableEffect` placed before
  `WebViewHost` (KDoc on why the position matters). Set `callback.webView` where
  `onWebViewChanged` was called.
- change `ui/home/HomeScreen.kt`: `BackHandler` with `ExitConfirmation` and the existing
  `back_again_to_exit` toast.
- change `browser/back/BackStepCallback.kt`: rewrite the chain KDoc (NavDisplay's handler at the
  bottom, the page callback above it, then the RemoteInputLayer steps, dialogs, menu and
  Settings).
- change `ui/menu/AppMenu.kt`: "Site start page" (`MENU_START_PAGE`, replacing `MENU_HOME`) and
  "All sites" (`MENU_ALL_SITES`). In `BrowserScreen`, start page = `guard.loadSite(webView,
  siteUrl, siteUrl)`, all sites = `onShowSites()`.
- change `BrowserScreen.MessagePanel`: second button "All sites" → `onShowSites`.
- strings: `menu_start_page`, `menu_all_sites`, `browser_all_sites`; remove `menu_home` and
  `browser_change_site`.

Check:
- existing `PopupBackPolicyTest` is unchanged; add or adjust a JVM test for `ExitConfirmation` if
  it isn't covered.
- UI tests (tester): Back from a site's first page returns Home; Back with history goes back in
  the page first; double Back on Home exits.

### 7. Policy trusts the current site, resume, favicons

Files:
- change `browser/policy/NavigationGuard.kt`: `loadSite(webView, url, siteUrl)` using
  `HomeDomains.initial`. `loadTrusted(…)` loses `isHome` (callers that meant "home" use
  `loadSite`). Expose `val homeDomains: Set<String>` (read-only snapshot) for the resume check.
  Retry of a failed page uses `loadSite` when the failed URL's domain is home.
- change `browser/PageListener.kt`: `onUrlChanged(url)` and `onIcon(icon: Bitmap)`, with
  default no-op bodies so `PageState` stays small.
- change `browser/BrowserWebViewClient.kt`: call `listener.onUrlChanged` in `onPageFinished` and
  `doUpdateVisitedHistory`.
- change `browser/BrowserWebChromeClient.kt`: `onReceivedIcon` → `listener.onIcon`.
- change `ui/BrowserScreen.kt`: the page listener forwards both to
  `onPageVisited(url, guard.homeDomains)` and `onFavicon(bitmap)`. The initial load uses
  `guard.loadSite(webView, openUrl, siteUrl)`.
- change `ui/BrowserViewModel.kt`: `onPageVisited` applies `ResumePolicy`, skips duplicates and
  calls `rememberPage`. `onFavicon` calls `saveFavicon` (the store does the size rule and the IO).
  `openSite` calls `markOpened`.
- add `data/sites/FileFaviconStore.kt` (if not done in step 3): `Bitmap.scale` to at most 128 px,
  `compress(PNG)` to a temp file, then rename (no half-written icon).

Check:
- extend `BrowserViewModelTest`: `onPageVisited` with a home URL writes `lastUrl`, with another
  domain doesn't, the same URL twice writes once; `openSite` uses `lastUrl` when set.
- UI tests (tester): resume opens `lastUrl`; the policy treats the site's domain as home when
  opened from a deep `lastUrl`.

### 8. Site editor

Files:
- add `ui/components/TvTextField.kt`: `TvUrlField` moved out of `SetupScreen.kt` and generalised
  (`label`, `placeholder`, `keyboardType` (Uri or Text), `imeAction` (Next or Go), `onImeAction`,
  `testTag`). Same two-focus-target design and KDoc.
- add `ui/sites/SiteEditorScreen.kt`: route `SiteEditor(siteId?)`. Title "Add site"/"Edit site";
  fields Website address (focused first when adding) and Name (placeholder shows the default
  name). Error under the URL field. Save and Cancel buttons in a `Row`. Save →
  `viewModel.saveSite(siteId, name, url)` → on success pop to Home with `focusSiteId` set.
- change `ui/BrowserViewModel.kt`: `saveSite`, `editorError` in state (cleared on edit and on
  leaving the route).
- `SetupScreen.kt` now uses `TvTextField`. It's deleted in step 10.
- strings `site_editor_*`; `UiTags` `EDITOR_URL`, `EDITOR_NAME`, `EDITOR_SAVE`, `EDITOR_ERROR`.

Check: build; `SiteInputValidatorTest` already covers the rules; UI tests (tester) add and edit a
site.

### 9. Home: Add tile, favicons, options panel, delete, move mode

Files:
- change `ui/home/HomeScreen.kt`: the Add site tile (last), the Settings button, the hint line
  and the empty state (only the Add tile, focused).
- add `ui/home/SiteTile.kt`: `Card(onClick, onLongClick)` with a 16:9 face (favicon via
  `produceState` + `BitmapFactory.decodeFile` on `Dispatchers.IO`, else the letter on the
  palette colour) and the name below (one line, ellipsis). Move-mode styling.
- add `ui/home/SiteOptionsPanel.kt`: right-side panel like `AppMenu` (focus trap,
  `BackHandler`): Open, Edit, Move, Delete, with the inline delete confirm (Keep focused).
- add `ui/home/MoveMode.kt`: a `KeyHandler` registered on `KeyRouter` in a `DisposableEffect`
  while moving. It maps keys with `KeyMap` (arrows → `GridReorder.move`; OK → finish; other keys
  not consumed). A `BackHandler` also finishes. On finish, `viewModel.reorder(ids)`. While moving,
  the moved tile keeps focus (`FocusRequester` after each move) so the grid scrolls with it.
- change `ui/AppRoot.kt`: pass `keyRouter` to Home.
- strings `home_*`, `site_options_*`; `UiTags` `HOME`, `HOME_ADD`, `HOME_SETTINGS`,
  `homeTile(id)`, `OPTIONS_*`.

Check: build; `GridReorderTest` covers the moves; UI tests (tester): delete with confirm, Keep
cancels, move right persists the new order.

### 10. Onboarding

Files:
- add `ui/onboarding/OnboardingFlow.kt` (pure: `Step { Mode, Theme, Site }`, `next`, `back`
  (null on the first step), plus the choices).
- add `ui/onboarding/OnboardingScreen.kt`: the three steps as described. A progress label "Step
  1 of 3". Choice cards are tv-material `Card`/`ListItem` with `selected` state. Each step's
  primary choice is focused on entry. Back steps back via a `BackHandler` enabled only when
  `back(step) != null`. Step 3 uses `TvTextField` and `SiteInputValidator` (through
  `viewModel.finishOnboarding(name, url)`).
- change `ui/BrowserViewModel.kt`: `chooseNavigationMode(dpad)`, `chooseTheme(mode)` (save
  immediately), `finishOnboarding(name, url)` (validate → insert → `onboarding_done` →
  `AppNavigator.finishOnboarding`).
- delete `ui/SetupScreen.kt` and the `setup_*` strings that are no longer used (move the
  reusable URL error strings to `site_url_error_*`).
- `UiTags` `ONBOARDING`, `ONBOARDING_POINTER`, `ONBOARDING_DPAD`, `ONBOARDING_THEME_*`,
  `ONBOARDING_URL`, `ONBOARDING_OPEN`.

Check: `OnboardingFlowTest` (next/back through all steps, back on the first is null);
`BrowserViewModelTest` additions (finish with an invalid URL keeps you on step 3 with an error;
valid → site inserted, done = true, stack `[Home, Browser]`); UI tests (tester).

### 11. Settings without "Change site"; Settings route from Home

Files:
- change `ui/settings/SettingsScreen.kt`: remove the `homeUrl` parameter and the Website section;
  the first focus goes to the Desktop site toggle. KDoc: used both as an overlay and as a route.
- change `ui/AppRoot.kt`: the `Settings` entry renders `SettingsScreen(onBack = navigateBack)`.
  The overlay over the browser is unchanged otherwise.
- remove `UiTags.SETTINGS_CHANGE_SITE` and the strings `settings_section_website` and
  `settings_change_site`.

Check: build; the M7 Settings UI tests still pass (tester); new UI test: Home → Settings button
→ Settings → Back → Home.

### 12. Docs and cleanup

Files:
- `docs/TESTING.md`: add the Milestone 8 section below. Mark superseded earlier cases with a
  short note instead of deleting them: 2.1–2.13 (first run is now onboarding, see 8.1–8.10),
  2.20b–2.20e (Change site → Home and the editor, 8.30–8.34), 2.23–2.25 and 6.23 (exit is now a
  double Back on Home, 8.16), 6.16 4th press and 6.25 (no history → Home), 6.29 and 7.10 (hold
  Back on onboarding), 7.7 (now Site start page, 8.27), 7.34 (removed, 8.18).
- `README.md`: fix the status table rows 8–11 to match CLAUDE.md (row 8 still says "Tests,
  signed releases…"). Add a "Sites and home screen" paragraph and update the controls table (Back
  on a site's first page → Home; on Home, press twice to exit; hold Back on Home → Settings).
- KDoc sweep: `grep -rn "homeUrl\|home URL\|Change site\|NeedsSetup\|SetupScreen" app/src`
  returns nothing stale (except the legacy migration, which says it's legacy).

Check: `assembleDebug lint test` green; the grep above is clean.

## Tests to write (tester)

Unit tests (JVM, `src/test`), from the steps: `SiteLabelsTest`, `SiteInputValidatorTest`,
`GridReorderTest`, `ResumePolicyTest`, `HomeDomainsTest`, `FaviconRulesTest`,
`SettingsRepositoryTest` additions, `SitesRepositoryTest`, `LegacyHomeUrlMigrationTest`,
`AppNavigatorTest`, `OnboardingFlowTest`, `BrowserViewModelTest`.

Instrumented (`src/androidTest`, TV_API_31, no real websites): `SiteDaoTest` (in-memory Room)
and UI tests in a new `SitesAndHomeTest.kt`, plus the updated `MenuAndSettingsTest`.

Harness notes:
- Site URLs in tests use `about:blank` (loads instantly, no network) or `https://fixture.test/…`
  (the `.test` TLD is reserved and never resolves, so nothing leaves the device; the page shows the
  error panel until a fixture is loaded over it with `loadDataWithBaseURL`).
- Tiles, the editor and onboarding are plain Compose focus. Use `press()` (sendKeySync) or
  `performSemanticsAction(OnClick)` / `performTextReplacement` on tagged nodes. **Move mode goes
  through `KeyRouter`**, which ignores the virtual-keyboard device id, so use `pressRemote()` for
  its arrows and OK, like the M7 D-pad test.
- Legacy migration test: write `stringPreferencesKey("home_url")` straight into
  `settingsDataStore` before launch.

Cases:
1. Fresh install shows onboarding; hold Back there does nothing and the app stays open.
2. Onboarding: choose D-pad, Light, then enter `fixture.test` → the browser opens (WebView
   present). DataStore: `dpad_mode` = true, `theme_mode` = Light, `onboarding_done` = true. DB: one
   site `https://fixture.test` named `fixture.test`. Back (error panel, no history) → Home with
   that tile.
3. Onboarding Back: on step 3 Back → step 2; on step 2 Back → step 1 with the earlier choice
   still selected.
4. Onboarding validation: `youtube` shows the invalid-address error and stays on step 3.
5. Migration: legacy `home_url = https://fixture.test` → Home (no onboarding) with one tile;
   `home_url` key gone; relaunch → still one tile.
6. Open and return: `launchHome(site A about:blank, site B about:blank#b)`; focus B, OK → WebView;
   Back → Home with **B's tile focused**.
7. Back order in a site: open site (about:blank), load fixtures `zoom-a`, then `zoom-b`; Back →
   `zoom-a` (still the browser); Back → Home.
8. Exit from Home: Back once → still running (toast); Back again within 2 s → Activity finishing.
9. Resume, open half: seed a site with `lastUrl = "about:blank#resume"` → opening it shows
   `webView.url == "about:blank#resume"`.
10. Resume, save half: site `https://fixture.test/`; open; load fixture `zoom-a` (base
    `https://fixture.test/zoom-a.html`) → the DB `lastUrl` becomes that URL. If WebView reports a
    different URL for `loadDataWithBaseURL` pages on this emulator, record it in TESTING.md and
    rely on `BrowserViewModelTest` plus manual case 8.24.
11. Add site: Home → Add → URL `fixture.test/b`, name empty → Save → Home shows a new tile
    `fixture.test` focused; duplicate URL shows "already in your sites".
12. Edit site: options → Edit → change name → Save → tile shows the new name; change URL →
    `lastUrl` cleared in the DB.
13. Delete: options → Delete → Keep → tile still there; Delete → Delete → tile gone, DB empty.
14. Move: three sites; options → Move; `pressRemote(RIGHT)`, `pressRemote(CENTER)` → DB order
    A↔B swapped; relaunch keeps the order.
15. Home → Settings button → Settings route; Back → Home. Hold Back on Home → Settings.
16. Menu on a site: "All sites" → Home; "Site start page" → loads the site's start URL (seed
    `lastUrl` different from `url`, open, use the menu, check `webView.url`).
17. M7 `MenuAndSettingsTest` 1–8 still pass through `launchOnSite` (2 becomes case 1 here; 7's
    "Change site" row no longer exists and isn't asserted).

## docs/TESTING.md: Milestone 8 section to add

Notes: start with `adb shell pm clear com.umuieme.videowebbrowser` for the onboarding cases.
For the migration cases, install the Milestone 7 build first (or keep your current install),
then install this build over it without clearing. Cases covered by UI tests are marked (UI);
still run them once on the TV for feel.

### Onboarding

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.1 | `pm clear`, launch. (UI) | "How do you want to use the remote?" with two large choices, Pointer and D-pad. Pointer is highlighted. "Step 1 of 3". |
| 8.2 | Move between the choices with Left/Right (or Up/Down), choose D-pad. | The step shows D-pad selected and moves to the Theme step. |
| 8.3 | On Theme, highlight and choose Light. | The onboarding screen turns light immediately. Choose Dark: it turns dark again. Choose Light and continue. |
| 8.4 | On Theme, press Back. (UI) | Back to step 1 with D-pad still selected. |
| 8.5 | On "Add your first site", press OK on the address field. | The keyboard opens with a URL layout; the field never opens the keyboard just by getting focus. |
| 8.6 | Enter `youtube`, Open. (UI) | "That doesn't look like a website address…"; you stay on the step. |
| 8.7 | Enter your site's address, leave Name empty, Open. (UI) | The site opens full screen in D-pad mode (no pointer). |
| 8.8 | Press Back until the site has no history. (UI) | Home: one tile named after the site's domain, focused. The home screen is light. |
| 8.9 | Force-stop and relaunch. | Home opens directly (no onboarding), light theme, D-pad mode still on. |
| 8.10 | `pm clear`, launch, press Back on step 1. | The app closes. |

### Home grid

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.11 | On Home, look at the layout. | "Your sites" title, Settings button top-right, tiles in a grid, an "Add site" tile last, a hint about holding OK. Nothing touches the screen edges. |
| 8.12 | Open a site, wait until it has fully loaded, go back to Home. | The tile now shows the site's icon (if the site has one) instead of the letter. |
| 8.13 | Add a site that has no favicon (or before ever opening it). | A coloured tile with the site's first letter. The same site always gets the same colour. |
| 8.14 | Add 7+ sites, move focus around the grid. | Focus moves tile by tile; the grid scrolls to keep the focused tile visible. |
| 8.15 | Open the third site, Back to Home. (UI) | Focus is back on the third site's tile, at the same scroll position. |
| 8.16 | On Home, press Back once, then again within 2 s. (UI) | First: "Press Back again to exit". Second: the app closes. |
| 8.17 | On Home, hold Back. (UI) | Settings opens. Back returns to Home. |
| 8.18 | On Home, press OK on the Settings button. (UI) | Settings opens (no "Change site" row). Back returns to Home. |

### Opening sites, Back and resume

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.19 | Open a site, click through two pages, press Back three times. (UI) | 1st and 2nd: previous pages. 3rd: Home. No exit toast inside a site. |
| 8.20 | Open a site with a site popup open, press Back. | The popup closes first (as in 6.18); the next Backs go through history, then Home. |
| 8.21 | Full-screen video in a site, press Back repeatedly. | Pointer hides (if shown), full screen ends, then popups/history, then Home. Same order as 6.17. |
| 8.22 | Hold Back inside a site. | The menu opens (as in 7.1). |
| 8.23 | Open a site, go to a deep page (e.g. a video page), press Back until Home. Open the same tile again. (UI) | The deep page opens, not the start page. |
| 8.24 | On a single-page site (e.g. YouTube TV-style sites that change the URL without reloading), move to another page, go Home, reopen. | The page you were last on opens. |
| 8.25 | Inside a site, follow a link to another site with "Allow once" (5.8), then go Home and reopen the tile. | The last page **on your site** opens, not the other site. |
| 8.26 | Force-stop the app while on a deep page; relaunch; open that tile. | The deep page opens. |
| 8.27 | Menu → Site start page. (UI) | The site's start address loads (not the resumed page). |
| 8.28 | Menu → All sites. (UI) | Home; the tile you came from is focused. |
| 8.29 | Open a site whose URL fails (e.g. Wi-Fi off). | Error panel with Retry and **All sites**; All sites returns Home. |

### Add, edit, move, delete

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.30 | Home → Add site; enter an address; leave Name empty; Save. (UI) | Back on Home, the new tile is focused and named after the domain. |
| 8.31 | Add the same address again. (UI) | "This site is already in your sites"; nothing added. |
| 8.32 | Hold OK on a tile. | An options panel on the right: Open, Edit, Move, Delete. Focus stays in the panel; Back closes it. |
| 8.33 | Options → Edit; change the name; Save. (UI) | The tile shows the new name. |
| 8.34 | Options → Edit; change the address to another page of a different site; Save; open it. | The new address opens (the old resume page is forgotten); the old icon is replaced by a letter until the new site's icon loads. |
| 8.35 | Options → Move; press Right twice, then OK. (UI) | The tile moves two places right while you press; after OK it stays there. Relaunch: order kept. |
| 8.36 | Options → Move; press Down, then Back. | The tile moves one row down; Back ends move mode and keeps the new place. |
| 8.37 | Options → Delete → Keep; then Delete → Delete. (UI) | Keep: nothing changes. Delete: the tile disappears; focus moves to a neighbouring tile. |
| 8.38 | Delete all sites. | Only the "Add site" tile, focused. Adding a site works. |

### Navigation policy per site

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.39 | Add two sites A and B. In A, click a link to B. | The "B wants to open" dialog appears (other saved sites are not trusted automatically). |
| 8.40 | "Always allow" a domain in site A, then open site B and click a link to that domain. | It opens without asking (the allowlist is shared by all sites). |
| 8.41 | Open site A from a resumed deep page; click links within A, including ones that redirect between A's own domains (as in 5.11). | Same behaviour as when opening A from its start page: no asks inside the site. |

### Migration from the Milestone 7 build

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.42 | With the Milestone 7 build installed and a site set, install this build over it (no `pm clear`), launch. (UI) | No onboarding. Home shows one tile for your old site, still dark. |
| 8.43 | Check zoom, Desktop site, D-pad mode and the "Always allow" list. | All the same as before the update. |
| 8.44 | Force-stop and relaunch twice. | Still exactly one tile (the migration doesn't repeat). |

### Theme

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.45 | With Light chosen in onboarding, open the menu on a site and open Settings. | Menu panel and Settings are light and readable. The pointer and the video on-screen display keep their usual look over video. |
| 8.46 | `pm clear`, choose System in onboarding. | The app follows the TV's system setting (on most TVs this means light). |

## Risks and open questions

1. **DECISION NEEDED: navigation library.** CLAUDE.md's milestone text says "Navigation
   Compose", but its release page now says Navigation 2 is in maintenance mode (critical fixes
   only), and Google points Compose apps to Navigation 3.
   - **Recommended: Navigation 3 (`androidx.navigation3` 1.2.x, stable).** The app owns the back
     stack as a plain list, so it sits in the single ViewModel's state and the transitions are a
     pure, unit-tested `AppNavigator`. Per-entry saved state keeps the home grid's scroll
     position. No serialization plugin is needed, because we don't persist the stack across
     process death (a cold start always begins at Home or Onboarding anyway).
   - Option B: Navigation Compose 2.10 (`navigation-compose`). Type-safe routes need the Kotlin
     serialization Gradle plugin plus `kotlinx-serialization`. `NavController` holds the back
     stack, a second source of truth next to the ViewModel. Same Back-chain fix needed (its
     NavHost Back handler would also pre-empt `PageBackCallback`). Steps 5–11 change only in
     the `AppRoot` wiring.
   - Option C: no library; keep a `when` over the ViewModel's back stack. Smallest, but loses the
     per-entry saved state and transitions. Probably not what the milestone intends.
   Either way, CLAUDE.md's milestone text should be updated to say which library.

2. **DECISION NEEDED: Room version.**
   - **Recommended: Room 3.0.3 (`androidx.room3`, stable since July 2026).** That follows the
     "latest stable library versions" Decision. It's KSP-only, coroutine-first, and needs a
     SQLite driver (we use `AndroidSQLiteDriver`: platform SQLite, no APK growth). Risk: most
     Android docs and samples still show Room 2 package names (`androidx.room`), so the coder
     must use `androidx.room3` imports throughout.
   - Option B: Room 2.8.5 (`androidx.room`), maintenance-only: bug fixes until Room 3 replaced it.
     More familiar, but a later move to Room 3 is a package rename plus driver migration.
   Both need the KSP plugin, which must be at least 2.3.1 for AGP 9's built-in Kotlin.

3. **DECISION NEEDED: what a normal launch shows.**
   - **Recommended: always the Home grid** (what the milestone describes). One extra OK press to
     reach a site, but there's one predictable start point, and resume still brings back the exact page.
   - Option B: reopen the last site directly, with Home underneath (Back → Home). Faster for
     single-site use. It would be a small change in `AppNavigator.startStack`.

4. **DECISION NEEDED: the menu's "Home page" item.** "Home" now has two meanings.
   - **Recommended: rename it "Site start page" (loads the site's start URL, the old behaviour)
     and add "All sites" (goes to the Home grid).** Resume makes the start page otherwise
     unreachable without editing the site. M10 later adds its own items around these.
   - Option B: turn "Home page" into "Home" (the grid) only, and drop "start page".

5. **DECISION NEEDED: hold Back on Home.** Hold Back means "app menu", but the browser menu
   (reload, zoom…) makes no sense without a page.
   - **Recommended: hold Back on Home opens Settings**, so the gesture is never dead, and Settings
     is also reachable through the visible button.
   - Option B: hold Back does nothing on Home (only the Settings button).

6. **DECISION NEEDED: theme step scope.** Onboarding asks for a theme, but theme polish is M11.
   - **Recommended: in M8 store `theme_mode` (Dark/Light/System) and switch the tv-material
     colour scheme;** M8 only checks that the menu, Settings, Home, editor and onboarding are
     readable in light. The Settings row and the remaining polish wait for M11.
   - Option B: offer only Dark/Light in onboarding and add System in M11.

7. **Moving `PageBackCallback` into the Browser route** changes a central piece of M6. The order of
   callbacks inside the browser is unchanged, and the UI tests for Back (cases 6–8) cover it, but
   the reviewer should check that the `DisposableEffect` really comes before `WebViewHost` in
   composition order. After Home → app → back, callbacks are re-added at ON_START in the same
   order, as they are today.
8. **`onReceivedIcon`** is only delivered while a page is open, and some sites only declare
   small (16 px) icons. Tiles then show a small icon on the tile colour. Apple-touch icons would
   need a network fetch (out of scope). If a WebView version never calls it, tiles stay letters,
   which is still a usable state.
9. **`loadDataWithBaseURL` URL reporting** in UI test 10 isn't verified. A fallback is noted in
   the case itself.
10. **NavDisplay with an immutable list.** The Navigation 3 docs expect a snapshot-state list. If
    passing the `StateFlow`'s `List<AppRoute>` causes stale frames, the ViewModel keeps a
    `SnapshotStateList` internally and exposes it read-only. That's the coder's call; it doesn't
    change the design.
11. **Light theme on overlays over video** (LeaveSiteDialog, policy hint) may look out of place
    over a dark video. Acceptable for M8, and listed for M11 "consistent themes".
12. The existing UI tests change entry point (`launchOnSite` goes through Home). They take
    slightly longer, but use no network.

## Done when

- [ ] Fresh install: three-step onboarding (navigation mode, theme, first site) fully usable with
      arrows, OK and Back. Choices are saved; finishing opens the site, and Back from it lands on Home.
- [ ] Existing install: the old `home_url` becomes one site, onboarding is skipped, settings are
      unchanged, the key is removed, and a relaunch doesn't duplicate it.
- [ ] Sites live in a Room database (schema exported and committed). Settings stay in DataStore.
- [ ] Home grid: favicon or letter tiles, focus restored to the last opened tile, Add site, hold
      OK options (Edit, Move, Delete with confirm), move mode via `KeyRouter`, empty state,
      Settings button. Double Back on Home exits.
- [ ] Inside a site: the M6 Back chain is unchanged, except that the last step returns Home;
      hold Back opens the menu with Site start page and All sites; error panels offer All sites.
- [ ] Reopening a site resumes its last page on that site (including pushState URLs); pages
      outside the site's domains are never saved as the resume target.
- [ ] The navigation policy treats only the current site (plus its redirect landings) as home;
      the allowlist is global.
- [ ] Theme Dark/Light/System applied to app UI; Dark is the default and is kept for migrated users.
- [ ] Navigation via the chosen library (DECISION 1), with the back stack in the single
      ViewModel's state; `SetupScreen`, `NeedsSetup` and Change site are removed.
- [ ] Unit tests listed above pass; `SiteDaoTest` and the UI cases 1–17 pass on TV_API_31 with
      local fixtures only.
- [ ] `./gradlew assembleDebug lint test` passes with no new lint warnings.
- [ ] docs/TESTING.md has the Milestone 8 section and notes on superseded earlier cases; README
      status table and controls updated.
- [ ] Only the dependencies this milestone needs (KSP, Room, sqlite-framework if required,
      Navigation 3); no signing, secrets or release changes.
