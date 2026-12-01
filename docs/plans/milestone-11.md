# Milestone 11: Settings additions & polish

## Goal

Settings becomes the one place to set how the app looks and behaves: the theme
(Dark/Light/System), the default navigation mode for new sites, the search engine the address bar
uses, dark pages ("Force dark websites"), and the ad blocker on or off. It also clears history,
cookies and the cache, and can run the first-run setup again. The milestone ends the project with
a polish pass: matching panels and colours in both themes, the open reviewer bugs from M8 and M9
fixed, stale code and test warnings removed.

## Out of scope

- New features beyond the milestone text: custom search-engine URLs, per-site zoom, desktop UA,
  ad blocking or force-dark, allowlist editing beyond today's removal, import/export, sync, tabs,
  incognito.
- A new brand colour palette or a redesign of screens (see DECISION NEEDED 9). "Consistent themes"
  means the existing screens look and behave the same in Dark and Light.
- Changing the navigation policy itself (pop-up, redirect and `intent:` blocking stay on always,
  see DECISION NEEDED 2).
- No Room schema change (stays at version 3). No new production dependencies: `androidx.webkit`
  (already a dependency) provides algorithmic darkening.
- targetSdk stays 35. Back and hold-Back detection in `MainActivity.dispatchKeyEvent` don't
  change. No signing, keystore, secrets or release changes. No git.

## Technical approach

### Overview

```
SettingsScreen rows ──▶ SettingsActions ──▶ BrowserViewModel ──▶ SettingsRepository (DataStore)
                                                   │                 theme_mode, dpad_mode, search_engine,
                                                   │                 force_dark, ad_blocking
                                                   ├──▶ HistoryRepository.clear()
                                                   ├──▶ BrowsingDataCleaner (CookieManager, WebStorage,
                                                   │                         throwaway WebView.clearCache)
                                                   └──▶ back stack [Home, Onboarding] (replay)

BrowserSettings flow ──▶ AppRoot ──▶ BrowserScreen
                                      ├─ SideEffect: guard.adBlockingEnabled  (read on network threads)
                                      └─ WebViewHost: WebSettingsCompat.setAlgorithmicDarkeningAllowed + reload
AddressBar Go ──▶ ViewModel.submitAddress ──▶ AddressInput.parse(text, savedEngine)
```

### Settings storage

`BrowserSettings` becomes the full set of browsing options, read in one `SettingsRepository`
flow as today:

| Field | DataStore key | Default | Notes |
|---|---|---|---|
| `defaultNavigationMode: NavigationMode` | `dpad_mode` (Boolean, unchanged) | Pointer | Replaces `dpadMode: Boolean`. The key stays, so installs keep their choice. |
| `searchEngine: SearchEngine` | `search_engine` (String, new) | Google | Unknown value reads as Google, like `ThemeMode.fromStored`. |
| `forceDark: Boolean` | `force_dark` (new) | false | |
| `adBlocking: Boolean` | `ad_blocking` (new) | true | Today's behaviour is "on". |
| `desktopMode`, `zoomPercent` | unchanged | | |

`ThemeMode` stays its own flow (it is read before the stack is known). `NavigationMode.effective`
takes `default: NavigationMode` instead of `defaultDPad: Boolean`. Onboarding step 1 and the new
Settings row write the same key.

`SearchEngine` changes from an `object` with one template to an `enum class SearchEngine(val
label: String, val template: String)` with `fromStored(String?)` and `searchUrl(query)`
(DECISION NEEDED 3 for the list). `AddressInput.parse(text, engine = SearchEngine.DEFAULT)`; the
ViewModel reads the saved engine with `settings.browserSettings.first()` inside the coroutine that
already runs `navigateTo`, so the choice is always the stored one. The address bar's action row
says "Search Google for “cats”" (`address_action_search` gets the engine label).

### Settings screen layout

The screen keeps one `LazyColumn` (new tag `SETTINGS_LIST`, so UI tests can scroll to rows
further down). Sections, top to bottom:

1. **Appearance**: Theme (Dark / Light / System), Force dark websites (toggle).
2. **Playback and browsing**: Default navigation mode (Pointer / D-pad), Search engine, Block ads
   (toggle), Desktop site (toggle), Page zoom.
3. **Always-allowed sites**: unchanged.
4. **Clear browsing data**: Clear history, Clear cookies and site data, Clear cache.
5. **About**: Run setup again, version.

First focus moves from Desktop site to Theme (the first row).

Two small reusable rows in `ui/settings/SettingRows.kt`, so every row works the same with the
remote (DECISION NEEDED 7):

- **`ChoiceRow<T>`**: shows the title and the current value as its subtitle. OK expands the
  options as indented rows right below it (the current one marked "Selected", and focused). OK on
  an option saves it, collapses the list and puts focus back on the row; Back collapses without
  changing anything (a `BackHandler` enabled while expanded, declared after the screen's own, so it
  wins). Only one row is expanded at a time (the screen holds `expandedRow` state).
- **`ConfirmActionRow`**: the "OK → inline confirm with **Keep** focused first" pattern from
  `DomainRow`, extracted so the three clear rows and the domain rows share it. After a clear
  finishes, the row's subtitle reads "Cleared" until Settings closes.

### Ad blocking toggle (DECISION NEEDED 2)

Only the ad-domain list is switched. `NavigationGuard` gets `@Volatile var adBlockingEnabled =
true`, set from `BrowserScreen`'s existing `SideEffect` next to `updatePermissions`. The decision in
`shouldBlockRequest` moves into a pure `AdRequestFilter.shouldBlock(blocker, enabled, host,
isMainFrame, exemptDomains)` so it is unit-tested on the JVM without WebView classes. The change
applies from the next request; already loaded ads stay until the page reloads (the row's subtitle
says so). The list is still parsed at startup either way, so turning it back on is instant.

### Force dark websites (DECISION NEEDED 1)

How WebView darkens pages depends on targetSdk. With targetSdk 33+ (we are on 35) the old
`setForceDark` is a no-op; instead `WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings,
true)` lets WebView darken pages that have no dark style of their own. It only takes effect when
the app's theme says it is dark (`android:isLightTheme="false"`), and WebView sets the page's
`prefers-color-scheme` media query from that same attribute. The androidx call works on Android
12 (our TV) because it depends on the WebView version, not the OS; it must be guarded with
`WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)`.

So:
- `res/values/themes.xml`: `<item name="android:isLightTheme" tools:targetApi="29">false</item>`
  on `Theme.VideoWebBrowser` (the attribute exists from API 29; API 28 ignores it). Comment why.
  This makes every page see `prefers-color-scheme: dark`, so sites with their own dark theme use
  it whether or not Force dark is on (DECISION NEEDED 1).
- `WebViewFactory.configure` applies the setting at creation.
- `WebViewHost` applies a later change live, the same way Desktop site does: remember the applied
  value per WebView; on change call `setAlgorithmicDarkeningAllowed` and `webView.reload()`.
- A small glue object `browser/WebDarkening.kt`: `isSupported()` (feature check wrapped in
  `runCatching`, false if WebView is missing) and `apply(settings, enabled)`.
- Settings: when unsupported, the row is shown disabled with the subtitle "Needs a newer Android
  System WebView". `AppContainer.forceDarkSupported` (lazy) is passed from `MainActivity` through
  `AppRoot` to `SettingsScreen`.
- App UI is not affected: Compose draws everything and the window background is already black.

### Clearing browsing data (DECISION NEEDED 4)

- `browser/BrowsingDataCleaner.kt`: `interface BrowsingDataCleaner { suspend fun
  clearCookiesAndSiteData(); suspend fun clearCache() }` and `WebViewDataCleaner(appContext)`:
  - cookies and site data: `CookieManager.removeAllCookies(callback)` wrapped in
    `suspendCancellableCoroutine`, then `flush()`, then `WebStorage.getInstance().deleteAllData()`
    (localStorage, IndexedDB, service-worker caches). This signs you out of sites.
  - cache: WebView's HTTP cache is shared by all WebViews of the app, but it is only reachable
    through an instance (`clearCache(true)`). Over Home there is no WebView, so the cleaner creates
    a throwaway `WebView(appContext)`, calls `clearCache(true)` and `destroy()`s it.
  - Both run on `Dispatchers.Main` (WebView APIs are main-thread only) and catch the exception a
    missing WebView provider throws, reporting failure instead of crashing.
- The interface goes into the ViewModel through the factory (fake in JVM tests).
- `BrowserViewModel.clearData(kind: ClearDataKind)` (`History`, `CookiesAndSiteData`, `Cache`)
  runs the matching call and then adds the kind to `Local.clearedData`, exposed as
  `AppUiState.Ready.clearedData`. It resets when Settings closes (route popped or overlay changed).
- Bookmarks, sites, favicons, settings and the allowlist are never touched. A page open behind
  the Settings overlay keeps what it has in memory until it reloads.

### Run setup again (DECISION NEEDED 5)

- About section row "Run setup again" → `viewModel.replayOnboarding()` →
  `AppNavigator.replayOnboarding(stack) = toHome(stack) + Onboarding`. From the Settings overlay
  this leaves the page (the WebView is destroyed, like Menu → Home).
- `onboarding_done` stays true the whole time, so a killed app restarts on Home.
- `OnboardingScreen(replay = AppRoute.Home in backStack)`:
  - step 1: Back now reaches NavDisplay's handler and pops to Home (on first run nothing handles
    it and the app closes, as today);
  - steps 1–2 save as they do today;
  - step 3 is titled "Add a site" with the explanation "Optional. Your sites are kept.", and gets
    a **Done** button next to **Open**. Done → `viewModel.finishReplay()` → `[Home]`. Open with a
    valid address adds the site and opens it (`[Home, Browser]`), exactly like the first run; a
    duplicate shows the existing "already in your sites" error.

### Bug fixes from earlier reviews (DECISION NEEDED 8: recommended all in scope)

1. **Duplicate routes on double OK (M8).** `openSite` suspends (`sites.site`, `markOpened`) and
   then pushes onto the stack it read before; two quick OKs push two `Browser` routes and
   NavDisplay crashes on the duplicate key. Fix: re-check `topRoute == AppRoute.Home` right
   before `enterVisit`, after the last suspension (the ViewModel runs on the main thread, so the
   check and the push are atomic). `openAddSite` and `openEditSite` push only when the top is
   Home.
2. **Double Save (M8).** Two quick Saves in the editor or onboarding both validate against the
   same list and the second insert breaks the unique `url` index. Fix: a main-thread
   `siteWriteInFlight` flag (ignore while set, cleared in `finally`), plus a re-check that the top
   route is still the editor (or Onboarding) before writing. `SitesRepository.add` also catches
   the unique-constraint exception from Room 3's driver (the coder confirms its type with
   `SiteDaoTest`, which today only catches `Exception`) and the ViewModel maps it to
   `SiteInputError.DUPLICATE`, so no path can crash.
3. **Favicon rewritten on every page load (M8).** Same-size icons always "replace", so every page
   rewrites the PNG and bumps `faviconUpdatedAt`. Fix: `FaviconRules.shouldReplace(newWidth,
   storedWidth, savedThisVisit)`: replace when none is stored, when wider, or when the same width
   and not yet saved during this visit (so a changed icon still updates, once per visit). The
   ViewModel keeps `faviconSavedThisVisit` (reset in `enterVisit`). `FileFaviconStore.save` checks
   the `compress()` result and the `renameTo()` result, and deletes the temp file on failure.
4. **`<body onclick>` (M9).** `spatial-nav.js` skips `document.documentElement` and
   `document.body` as candidates, so a page-wide click handler never becomes a page-sized first
   stop.
5. **Non-modal `role=dialog` widgets trap the ring (M9).** `vwbTopModal()` (shared with Back and
   scroll mode) stays as it is. Spatial navigation uses a stricter `vwbFocusTrapScope()`: the top
   modal counts only if it is a modal `<dialog>` (`:modal`), has `aria-modal="true"`, or covers at
   least `VWB_TRAP_MIN_VIEWPORT_SHARE = 0.3` of the viewport (DECISION NEEDED 10). A small chat
   bubble or toast with `role=dialog` no longer captures the ring.
6. **Pointer jumps after hold OK (M9).** The controller emits `PointerModeChosen` then
   `ModeChanged(Pointer)`; the latter reveals the pointer at its old spot before the ring centre
   arrives. Fix in `RemoteInputLayer`: `onPointerModeChosen` sets `awaitingRingCentre = true`,
   `onModeChanged` doesn't reveal while it is set, and the `currentCentre` callback moves then
   reveals. A fallback reveal after `SPATIAL_SCRIPT_TIMEOUT_MS` covers a script that never
   answers (today `currentCentre` has no timeout, so the pointer could stay hidden).

### Consistent themes

- **One side panel.** `AppMenu`, `SiteOptionsPanel` and `PageOptionsPanel` each repeat the scrim,
  380 dp panel, padding and focus trap (two of them with different focus-trap APIs). Extract
  `ui/components/SidePanel.kt` (`SidePanel(title, modifier, testTag) { content }`) and use it in
  all three.
- **Named fixed colours.** Colours that are fixed on purpose because they are drawn over video
  (the policy hint, the ask dialog's scrim, the OSD, the panel scrim) move to
  `ui/theme/OverlayColors.kt` with a KDoc saying why they don't follow the theme. The pointer keeps
  its own constants. Everything else uses `MaterialTheme.colorScheme`.
- **Previews in both themes.** Each screen gets a Dark and a Light `@Preview` (Home, Settings,
  menu, address bar, History, Bookmarks, editor, onboarding, error panel), so a contrast problem
  shows in Android Studio. The tester checks them by eye on the TV (TESTING.md).

### Dead-code and test hygiene

- `SettingsActions.onDPadMode`, `settings_dpad_default*` strings, `SETTINGS_DPAD`,
  `BrowserSettings.dpadMode` and every "until Milestone 11" KDoc go.
- `res/xml/backup_rules.xml` and `data_extraction_rules.xml` are still the Android Studio
  templates (with a TODO). Replace them per DECISION NEEDED 11.
- Lint's `UnusedResources` and `UnusedIds` warnings are cleared.
- `SitesAndHomeTest.kt:454`: `assertNull(findWebView() as WebView?)` → `assertNull(findWebView())`
  (redundant cast).
- `createEmptyComposeRule` (deprecated) → `androidx.compose.ui.test.junit4.v2.createEmptyComposeRule`.
  v2 uses a standard (not unconfined) test dispatcher, so assertions made right after an action
  may need a `waitForIdle()`. If the suite can't be made green in this step, keep v1 with a
  targeted `@Suppress("DEPRECATION")` and a comment, and record it as a follow-up.
- Lint "newer version available": bump a library only if the new version is stable and the build,
  lint and tests pass with no code change. Anything that needs code changes is listed in the
  report, not done.

## Steps

Each step ends with `./gradlew assembleDebug lint test` passing. The app runs after every step.
Steps that rename or remove UI tags also update the instrumented tests that use them, so
`androidTest` keeps compiling.

### 1. Search engine choices (pure)

Files:
- change `data/SearchEngine.kt`: `enum class SearchEngine(label, template)` with the entries from
  DECISION NEEDED 3, `DEFAULT = Google`, `fromStored(String?)`, `searchUrl(query)` (same encoding as
  today). KDoc: why templates are fixed (no `javascript:` or other scheme can be configured).
- change `browser/address/AddressInput.kt`: `parse(text, engine: SearchEngine = SearchEngine.DEFAULT)`.

Check (unit tests):
- add `src/test/.../data/SearchEngineTest.kt`: each engine's URL for `cats and dogs` and
  `c++ & rust`; every template is `https://` and contains `%s` once; `fromStored` for each name,
  null and garbage.
- extend `AddressInputTest`: the same input with DuckDuckGo gives a DuckDuckGo URL; the default
  is still Google (existing cases unchanged).

### 2. Settings storage: default mode, engine, force dark, ad blocking

Files:
- change `data/BrowserSettings.kt`: fields from the table in the approach, KDoc per field.
- change `data/SettingsRepository.kt`: keys `SEARCH_ENGINE`, `FORCE_DARK`, `AD_BLOCKING`; map
  `DPAD_MODE` to `defaultNavigationMode`; setters `setDefaultNavigationMode(mode)` (replaces
  `setDPadMode`), `setSearchEngine`, `setForceDark`, `setAdBlocking`.
- change `data/NavigationMode.kt`: `effective(siteMode, default: NavigationMode)`.
- change `ui/BrowserViewModel.kt`: `chooseNavigationMode(mode: NavigationMode)`,
  `setDefaultNavigationMode`, `setThemeMode` (rename of `chooseTheme`, also used by onboarding),
  `setSearchEngine`, `setForceDark`, `setAdBlocking`; `submitAddress` parses inside a coroutine
  with the saved engine (Blank and Unsupported still answer at once).
- change `ui/AppRoot.kt`, `ui/onboarding/OnboardingScreen.kt` (`navigationMode` instead of
  `dpadMode`), `ui/address/AddressBarScreen.kt` (engine for the action row label; new parameter
  `searchEngine`), `ui/settings/SettingsActions.kt` / `SettingsScreen.kt` (the existing toggle
  now writes `defaultNavigationMode`; replaced by a ChoiceRow in step 4).
- `strings.xml`: `address_action_search` → "Search %1$s for “%2$s”".
- update test references: `SettingsRepositoryTest`, `LegacyHomeUrlMigrationTest`,
  `BrowserViewModelTest`, `NavigationModeTest`, and androidTest `SitesAndHomeTest` /
  `SpatialNavigationTest` (`.dpadMode` → `.defaultNavigationMode == NavigationMode.DPad`).

Check:
- `SettingsRepositoryTest`: defaults (Pointer, Google, force dark off, ad blocking on); round trip
  of each; an install with `dpad_mode = true` reads `DPad`; unknown engine string reads Google.
- `NavigationModeTest`: `effective` for site null/Pointer/DPad × default Pointer/DPad.
- `BrowserViewModelTest`: with DuckDuckGo saved, `submitAddress("cats")` opens an unsaved visit on
  the DuckDuckGo URL; `chooseNavigationMode(DPad)` writes the default.

### 3. Reusable Settings rows

Files:
- change `ui/settings/SettingRows.kt`: add `ChoiceRow<T>(title, options: List<T>, selected: T,
  label: @Composable (T) -> String, expanded, onExpand, onCollapse, onSelect, testTag, optionTag:
  (T) -> String, enabled = true)` and `ConfirmActionRow(title, subtitle, confirmMessage,
  confirmLabel, keepLabel, onConfirm, tags)` as in the approach. KDoc on the focus handling (focus
  to the selected option on expand, back to the row on collapse; Keep focused on confirm).
- change `ui/settings/SettingsScreen.kt`: `DomainRow` uses `ConfirmActionRow`; no visible change.
- `ToggleRow` gets `enabled: Boolean = true` (for the force-dark row).
- `@Preview`s of both rows, collapsed and expanded, Dark and Light.

Check: build, lint; `MenuAndSettingsTest` domain removal still passes (tester, step 14).

### 4. Settings: theme, default navigation mode, search engine

Files:
- change `ui/settings/SettingsActions.kt`: `onThemeMode`, `onDefaultNavigationMode`,
  `onSearchEngine`, `onForceDark`, `onAdBlocking`, `onClearData`, `onReplayOnboarding` (the last
  four wired in steps 5–8; until then AppRoot passes the ViewModel methods that exist, or no-ops);
  remove `onDPadMode`.
- change `ui/settings/SettingsScreen.kt`: new parameters `themeMode`, `forceDarkSupported`,
  `clearedData`; the section layout from the approach (Appearance with Theme; Playback and
  browsing with Default navigation mode and Search engine first). `expandedRow` state.
  `SETTINGS_LIST` tag on the LazyColumn. First focus on Theme.
- change `ui/AppRoot.kt`: pass the new parameters to both SettingsScreen call sites.
- strings: `settings_section_appearance`, `settings_theme`, `settings_theme_dark/light/system`,
  `settings_theme_system_summary` (reuse the onboarding text), `settings_default_mode`,
  `settings_default_mode_summary` ("For sites you haven't switched with the menu or hold OK"),
  `settings_mode_pointer/dpad`, `settings_search_engine`, `settings_selected`. Remove
  `settings_dpad_default*`.
- tags: `SETTINGS_LIST`, `SETTINGS_THEME`, `settingsTheme(mode)`, `SETTINGS_DEFAULT_MODE`,
  `settingsMode(mode)`, `SETTINGS_SEARCH_ENGINE`, `settingsEngine(engine)`. Remove `SETTINGS_DPAD`.

Check: `BrowserViewModelTest`: `setThemeMode(Light)` → `ready().themeMode == Light`;
`setDefaultNavigationMode(DPad)` leaves every site row's `navigationMode` untouched (the effective
mode for sites without one is covered by `NavigationModeTest`); `setSearchEngine` round trip.

### 5. Ad blocking toggle

Files:
- add `browser/policy/AdRequestFilter.kt` (pure): `shouldBlock(blocker: AdBlocker?, enabled,
  host, isMainFrame, exemptDomains)`.
- change `browser/policy/NavigationGuard.kt`: `@Volatile var adBlockingEnabled = true`;
  `shouldBlockRequest` delegates to `AdRequestFilter`. Update the threading KDoc (two volatile
  fields now).
- change `ui/BrowserScreen.kt`: `SideEffect { guard.updatePermissions(...); guard.adBlockingEnabled = browserSettings.adBlocking }`.
- change `ui/settings/SettingsScreen.kt`: "Block ads" `ToggleRow` (tag `SETTINGS_AD_BLOCKING`,
  subtitle "Blocks requests to known ad and tracking sites. Applies from the next page load").

Check: `src/test/.../browser/policy/AdRequestFilterTest.kt`: blocker null → false; disabled →
false for a listed host; enabled → true for a listed host and its subdomain; main frame → false;
exempt domain → false. `BrowserViewModelTest`: `setAdBlocking(false)` round trip.

### 6. Force dark websites

Files:
- change `res/values/themes.xml`: `android:isLightTheme=false` (with `tools:targetApi`), comment
  on what it does for WebView and why.
- add `browser/WebDarkening.kt`: `isSupported()`, `apply(settings, enabled)` (no-op when
  unsupported). KDoc: targetSdk 33+ behaviour, `prefers-color-scheme`, link to the WebView dark
  theme guide.
- change `browser/WebViewFactory.kt`: apply `browserSettings.forceDark` in `configure`.
- change `ui/BrowserScreen.kt` (`WebViewHost`): `appliedForceDark` remembered per WebView; on
  change apply and `reload()`, next to the desktop-mode effect.
- change `AppContainer.kt`: `val forceDarkSupported: Boolean by lazy { WebDarkening.isSupported() }`.
- change `MainActivity.kt` / `ui/AppRoot.kt`: pass it to SettingsScreen.
- change `ui/settings/SettingsScreen.kt`: "Force dark websites" `ToggleRow` in Appearance (tag
  `SETTINGS_FORCE_DARK`; disabled with the "needs a newer WebView" subtitle when unsupported).
- strings `settings_force_dark`, `settings_force_dark_summary` ("Darkens sites that have no dark
  theme of their own"), `settings_force_dark_unsupported`.

Check: build and lint; the behaviour is covered by UI tests in step 14 (fixture
`color-scheme.html`). `BrowserViewModelTest`: `setForceDark(true)` round trip.

### 7. Clear history, cookies and cache

Files:
- add `browser/BrowsingDataCleaner.kt` (interface + `WebViewDataCleaner`), as in the approach.
- add `data/ClearDataKind.kt` (enum, KDoc on what each kind removes and what it never touches).
- change `AppContainer.kt`: `browsingDataCleaner`.
- change `ui/BrowserViewModel.kt`: constructor takes `BrowsingDataCleaner` (factory updated);
  `clearData(kind)`; `Local.clearedData: Set<ClearDataKind>`, reset by `setStack` when the top
  route changes and when the overlay leaves Settings.
- change `ui/AppUiState.kt`: `clearedData` with KDoc.
- change `ui/settings/SettingsScreen.kt`: "Clear browsing data" section, three `ConfirmActionRow`s.
- strings `settings_section_clear`, `settings_clear_history(_summary/_confirm)`,
  `settings_clear_cookies(_summary/_confirm)` ("Signs you out of sites"),
  `settings_clear_cache(_summary/_confirm)`, `settings_clear_action`, `settings_cleared`. Tags
  `SETTINGS_CLEAR_HISTORY`, `SETTINGS_CLEAR_COOKIES`, `SETTINGS_CLEAR_CACHE`,
  `SETTINGS_CLEAR_CONFIRM`, `SETTINGS_CLEAR_KEEP`.
- add `src/test/.../browser/FakeBrowsingDataCleaner.kt` (counts calls, can be told to throw);
  update every `BrowserViewModel(...)` construction in tests.

Check: `BrowserViewModelTest`: `clearData(History)` empties history (fake DAO) and leaves
bookmarks and sites; `clearData(CookiesAndSiteData)` and `clearData(Cache)` call the cleaner once
each; `clearedData` contains the kind afterwards and is empty after leaving Settings; a cleaner
that throws leaves `clearedData` unchanged and doesn't crash.

### 8. Run setup again

Files:
- change `ui/nav/AppNavigator.kt`: `replayOnboarding(stack)`.
- change `ui/BrowserViewModel.kt`: `replayOnboarding()`, `finishReplay()`. `finishOnboarding`
  works unchanged for the replay's Open.
- change `ui/onboarding/OnboardingScreen.kt`: `replay: Boolean` parameter; step 3 title,
  explanation and the Done button (tag `ONBOARDING_DONE`). KDoc on Back in replay.
- change `ui/AppRoot.kt`: `replay = AppRoute.Home in state.backStack`.
- change `ui/settings/SettingsScreen.kt`: About gets the "Run setup again" `ActionRow` (tag
  `SETTINGS_REPLAY_ONBOARDING`) above the version row.
- strings `settings_replay_onboarding`, `settings_replay_onboarding_summary`,
  `onboarding_site_title_replay`, `onboarding_site_explanation_replay`, `onboarding_done`.

Check:
- `AppNavigatorTest`: `replayOnboarding` from `[Home, Settings]` and from `[Home, Browser]` gives
  `[Home, Onboarding]`.
- `BrowserViewModelTest`: `replayOnboarding()` → `[Home, Onboarding]` and `onboarding_done` still
  true; `finishReplay()` → `[Home]`, sites unchanged; Open during replay with a new address →
  `[Home, Browser(new)]`, two sites; with an existing address → `onboardingError == DUPLICATE`.

### 9. Navigation and save guards (M8 fixes 1 and 2)

Files:
- change `ui/BrowserViewModel.kt`: the `topRoute == Home` re-check in `openSite` (after the last
  suspension) and in `openAddSite`/`openEditSite`; `siteWriteInFlight` around `saveSite` and
  `finishOnboarding`, with the top-route re-check before writing; map the repository's duplicate
  result to `DUPLICATE`.
- change `data/sites/SitesRepository.kt`: `add` returns `Site?` (null = the URL already exists,
  from the caught constraint exception) or a small result type, coder's choice; update
  `LegacyHomeUrlMigration` (`addIfAbsent`) accordingly.
- change `src/test/.../data/sites/Fakes.kt`: the fake DAO throws on a duplicate URL, like Room.
- change `src/androidTest/.../data/sites/SiteDaoTest.kt`: assert the specific exception type the
  repository catches.

Check (`BrowserViewModelTest`, `SitesRepositoryTest`):
- `openSite(a)` twice without advancing the dispatcher → stack `[Home, Browser(a)]`;
- `openAddSite()` twice → one `SiteEditor`; `openEditSite` while a Browser route is on top → no-op;
- `saveSite(null, "", "x.com")` twice in a row → one row, stack popped once, no exception;
- `finishOnboarding` twice → one site, stack `[Home, Browser]`;
- `SitesRepository.add` of an existing URL (fake throws) → duplicate result, no exception.

### 10. Favicon fixes (M8 fix 3)

Files:
- change `data/sites/FaviconRules.kt`: the three-argument rule with KDoc.
- change `data/sites/SitesRepository.kt`: `saveFavicon(id, icon, savedThisVisit): Boolean`
  (true when written).
- change `ui/BrowserViewModel.kt`: `faviconSavedThisVisit`, reset in `enterVisit`.
- change `data/sites/FaviconStore.kt`: check `compress()` and `renameTo()`; delete the temp file
  on any failure.

Check: `FaviconRulesTest` (none stored, wider, narrower, same width saved/not saved this visit,
width 0); `SitesRepositoryTest` (same width twice in one visit → one write and one
`updateFavicon`; a new visit → written again); `BrowserViewModelTest` (two `onFavicon` calls with
the same size in a visit → the fake store saves once).

### 11. Spatial navigation and pointer fixes (M9 fixes 4–6)

Files:
- change `assets/js/spatial-nav.js`: skip `html`/`body` in `vwbCollectCandidates`;
  `vwbFocusTrapScope()` and `VWB_TRAP_MIN_VIEWPORT_SHARE` with a comment on why it is stricter
  than `vwbTopModal()` (Back and scroll mode keep the looser rule). Use it where the query picks its
  scope and where the ring host is placed.
- change `ui/RemoteInputLayer.kt`: `awaitingRingCentre` and the timeout fallback, as in the
  approach. KDoc on the order of `PointerModeChosen` and `ModeChanged`.
- add fixtures `app/src/androidTest/assets/fixtures/spatial-body-onclick.html` (`<body
  onclick>` pushing to `window.__clicks`, buttons `b1`–`b3` lower on the page) and
  `spatial-nonmodal.html` (page buttons `p1`–`p4` and a 200×120 px `div[role=dialog]#chat` with
  a button `c1`, fixed bottom-right, no `aria-modal`). `spatial-modal.html` stays the trap case.

Check: `PageScriptsTest` still passes; behaviour in step 14 (cases 11–13). The pure
`RemoteInputControllerTest` is unchanged (the command order is the same).

### 12. Consistent themes

Files:
- add `ui/components/SidePanel.kt`; change `ui/menu/AppMenu.kt`, `ui/home/SiteOptionsPanel.kt`,
  `ui/components/PageOptionsPanel.kt` to use it. One focus-trap API for all three (the
  `focusProperties { onExit = { cancelFocusChange() } }` form that `PageOptionsPanel` already uses,
  so the `ExperimentalComposeUiApi` opt-in in `AppMenu` can go if nothing else needs it). Tags
  unchanged.
- add `ui/theme/OverlayColors.kt`; use it in `PolicyUi.kt`, `VideoOsd.kt` and `SidePanel.kt`.
- change `ui/theme/Theme.kt`: KDoc lists where fixed colours live and why.
- add Dark and Light `@Preview`s to the screens listed in the approach (Settings with an
  expanded ChoiceRow, menu, History, Bookmarks, address bar, editor, error panel; Home and
  onboarding already have some).

Check: build, lint, unit tests; no tag or behaviour change, so the existing UI tests cover it
(tester, step 14).

### 13. Dead code and test hygiene

Files:
- remove what the approach lists (unused actions, strings, tags, stale KDoc). Grep:
  `grep -rn "onDPadMode\|SETTINGS_DPAD\|settings_dpad_default\|Milestone 11\|DEFAULT_TEMPLATE\|chooseTheme\|settings.dpadMode" app/src`
  returns nothing. (The `dpadMode` parameters of `RemoteInputLayer` and `AppMenu`, which mean "this
  visit is in D-pad mode", may stay or be renamed; coder's choice, stated in the report.)
- replace `res/xml/backup_rules.xml` and `data_extraction_rules.xml` per DECISION NEEDED 11, with
  a header comment saying what is and isn't backed up and why.
- lint `UnusedResources`/`UnusedIds`: remove the unused items.
- `SitesAndHomeTest.kt:454` redundant cast.
- `BrowserTestHarness.kt`: v2 `createEmptyComposeRule` (see the approach for the fallback).
- `gradle/libs.versions.toml`: only the trivial stable bumps lint suggests; list the rest in the
  step report.

Check: `assembleDebug lint test` with no new warnings and fewer than before (the reviewer compares
the lint report); the grep above.

### 14. UI tests and fixtures

Files (tester; the coder adds harness helpers if needed):
- add fixture `color-scheme.html`: no `color-scheme` meta, white background, text; on load sets
  `window.__dark = matchMedia('(prefers-color-scheme: dark)').matches` and `window.__marker = 1`.
- `BrowserTestHarness.kt`: `scrollSettingsTo(tag)` =
  `onNodeWithTag(SETTINGS_LIST).performScrollToNode(hasTestTag(tag))`; `settings()` reads
  `repository.browserSettings.first()`.
- add `SettingsAndPolishTest.kt` (cases below); update `MenuAndSettingsTest` for the new first
  focus and for scrolling to the allowlist rows.
- run the whole suite: `MenuAndSettingsTest`, `SitesAndHomeTest`, `SpatialNavigationTest`,
  `AddressBarHistoryBookmarksTest`, DAO and migration tests.

Check: `connectedDebugAndroidTest` on TV_API_31. No test loads a real site or a search results
page (search is covered by `AddressInputTest` and `BrowserViewModelTest`, which only check the
route).

### 15. Docs

Files:
- `docs/TESTING.md`: add the Milestone 11 section below. Mark superseded cases with a short note:
  9.7 ("D-pad by default" is now the Default navigation mode row, see 11.5), 10.11 and the M10
  notes line ("fixed until Milestone 11", now the engine setting, 11.6), 8.45 and 8.46 (the theme
  is now also changed in Settings, 11.2–11.4), 7.31 (the first row is now Theme), 7.33 (the D-pad
  row is now Default navigation mode).
- `README.md`: Settings paragraph (theme, default mode, search engine, force dark, ad blocking,
  clear data, run setup again); status table row 11 done; mention force dark needs a current
  WebView.

Check: `assembleDebug lint test` passes.

## Tests to write (tester)

Unit (JVM, `src/test`): `SearchEngineTest`, `AdRequestFilterTest`, additions to
`AddressInputTest`, `SettingsRepositoryTest`, `NavigationModeTest`, `FaviconRulesTest`,
`SitesRepositoryTest`, `AppNavigatorTest` and `BrowserViewModelTest` (settings setters, engine in
`submitAddress`, `clearData`, replay, route and save guards, favicon once per visit).

Instrumented (`src/androidTest`, TV_API_31, local fixtures only): `SettingsAndPolishTest`, the
`SiteDaoTest` exception-type change, and the full existing suite.

Harness notes:
- Settings rows below the fold must be scrolled to with `performScrollToNode` on `SETTINGS_LIST`
  before `click`, since `LazyColumn` doesn't compose rows that are off screen.
- ChoiceRow: click the row, then the option tag; assert DataStore and that focus is back on the
  row.
- Spatial and pointer cases use `pressRemote`/`holdRemote` (they go through `KeyRouter`).
- Cookies: `CookieManager.getInstance().setCookie("https://fixture.test", "vwb=1")` + `flush()` on
  the main thread before, `getCookie("https://fixture.test")` after.

Cases (`SettingsAndPolishTest`):
1. **Layout and first focus.** Home → Settings: `SETTINGS_THEME` is focused; scrolling reaches
   Clear cache and Run setup again.
2. **Theme.** Theme → Light → DataStore `Light`, `SETTINGS_THEME` focused again; Theme → Back
   while expanded → unchanged.
3. **Default navigation mode.** Two sites, A with `navigationMode = "Pointer"`, B with none.
   Settings → Default navigation mode → D-pad. Open B, load `spatial-grid`, `pressRemote(DOWN)` →
   `b1` focused. Open A → DOWN leaves `activeId()` unchanged (pointer).
4. **Search engine.** Settings → Search engine → DuckDuckGo → DataStore value; Home → address bar,
   type `cats` (no Go) → the action row reads "Search DuckDuckGo for “cats”".
5. **Block ads off and on.** Toggle → DataStore `false` and the row shows off; toggle again →
   `true`. The decision itself is covered by `AdRequestFilterTest`; the effect on real ads is
   manual (11.8, 11.9), since `.test` hosts fail to load whether blocked or not.
6. **Force dark.** Skip with `assumeTrue(WebDarkening.isSupported())`. Site on `color-scheme`:
   `window.__dark == true` (theme `isLightTheme=false`), and
   `WebSettingsCompat.isAlgorithmicDarkeningAllowed(webView.settings) == false`. Menu → Settings →
   Force dark on → Back twice → the page reloaded (`window.__marker` reset after setting it to 2)
   and the WebView setting is `true`. When unsupported, the row is disabled.
7. **Clear history.** Seed history → Clear history → Keep → still there; Clear history → Clear →
   table empty, row subtitle "Cleared", bookmarks still present.
8. **Clear cookies and site data.** Set a cookie → clear → `getCookie` is null.
9. **Clear cache.** Clear cache → Clear → subtitle "Cleared", no crash, from Home (no WebView) and
   from the overlay over a page.
10. **Run setup again.** Home → Settings → Run setup again → onboarding step 1 with the saved mode
    selected; Back → Home (app still running). Again → steps 1, 2 → step 3 shows Done; Done → Home,
    sites unchanged, `onboarding_done` true. Again → step 3 → Open with `fixture.test/new` →
    Browser on the new site, two sites in the DB.
11. **Body onclick.** D-pad site, `spatial-body-onclick`: first DOWN focuses `b1` (not the body:
    `activeId() == "b1"`), `__clicks` empty.
12. **Non-modal dialog.** `spatial-nonmodal`: DOWN → a `p*` button; arrows reach both `p4` and `c1`
    (the widget doesn't trap). `spatial-modal` still traps (`SpatialNavigationTest` case 7).
13. **Pointer after hold OK.** On `spatial-grid` in D-pad mode, ring on `b5`, `holdRemote(CENTER)`:
    the pointer is not visible until its position equals `b5`'s centre within a few px (poll the
    `PointerState` through a small test hook the coder adds, e.g. a semantics property on the
    overlay).
14. **Double OK on a tile.** On Home, `press(CENTER)` twice quickly on a tile → one Browser route,
    no crash; Add tile twice → one editor.
15. **Double Save.** Editor with `fixture.test/x`, click Save twice via `performSemanticsAction`
    without waiting → one tile, Home shown, no crash.

## docs/TESTING.md: Milestone 11 section to add

Notes: use the physical remote and real sites. Cases covered by UI tests are marked (UI). Still
run them once on the TV for feel. For 11.21–11.25 compare against the Milestone 10 build if in
doubt.

### Theme and appearance

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.1 | Home → Settings. (UI) | Sections Appearance, Playback and browsing, Always-allowed sites, Clear browsing data, About. Theme is highlighted. |
| 11.2 | Theme → Light. (UI) | The options open under the row with the current theme marked. Choosing Light turns the whole app light at once; focus returns to the Theme row. |
| 11.3 | With Light on, visit Home, the menu over a page, address bar, History, Bookmarks, the site editor, a site's error panel (Wi-Fi off) and onboarding (Run setup again). | All readable, with the same panel style; the focus highlight is clearly visible everywhere. The pointer, video display and "Blocked" hint keep their dark look over video. Repeat with Dark. |
| 11.4 | Theme → System. | Follows the TV's setting (on most TVs this means light). |

### Default navigation mode and search engine

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.5 | Settings → Default navigation mode → D-pad. Open a site you never switched, and a site you did switch to Pointer. (UI) | The unswitched site opens in D-pad mode (the first arrow shows the ring). The switched site keeps the pointer. |
| 11.6 | Settings → Search engine → DuckDuckGo. Address bar, type `cats`, Go. (UI for the label) | The action row says "Search DuckDuckGo for “cats”"; DuckDuckGo results open. Try each engine once. |
| 11.7 | Open a choice row, press Back. (UI) | The options close and nothing changes. |

### Ad blocking and force dark

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.8 | Settings → Block ads off. Open an ad-heavy page of a site, Refresh. | Ads load again (Logcat `VWB-Policy`: `blocked 0 ad requests`). Pop-ups and redirects to other sites are still blocked or asked about (5.x). |
| 11.9 | Block ads on again, Refresh. | Ads are gone again; `blocked N ad requests` with N > 0. |
| 11.10 | Settings → Force dark websites on, over a light site without its own dark mode (e.g. a plain article page). | After Back to the page it reloads dark (light text on a dark background); images and video look normal. |
| 11.11 | Force dark on, a site that has its own dark theme. | The site's own dark theme is used (not an inverted look). |
| 11.12 | Force dark off. | The light site from 11.10 is light again after the reload. Sites with their own dark theme stay dark (see DECISION 1). |
| 11.13 | On a TV whose WebView is too old (or skip). | The Force dark row is disabled and says it needs a newer Android System WebView. |

### Clear browsing data

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.14 | Clear history → Keep, then Clear history → Clear. (UI) | Keep: nothing changes. Clear: the row says "Cleared"; History is empty; bookmarks and sites are unchanged. |
| 11.15 | Sign in to a site. Clear cookies and site data → Clear. Open the site again (from Home). (UI for the cookie) | You are signed out. Bookmarks, sites, the "Always allow" list and settings are unchanged. |
| 11.16 | Clear cache → Clear, from Home and from Settings over a page. (UI) | "Cleared" each time, no crash; the next page load takes a moment longer (nothing cached). |

### Run setup again

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.17 | Settings → Run setup again. (UI) | Onboarding step 1 with your current mode selected. |
| 11.18 | On step 1 press Back. (UI) | Home (the app does not close). |
| 11.19 | Run setup again, change mode and theme, on step 3 choose Done. (UI) | Home with all your sites; the new mode and theme apply. |
| 11.20 | Run setup again from Settings over a playing video, finish with Open and a new address. (UI) | The page is left; the new site opens; Back → Home with the new tile next to the old ones. Force-stop during setup and relaunch → Home. |

### Fixes from earlier milestones

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.21 | On Home, press OK twice fast on a tile, and on Add site. (UI) | The site (or editor) opens once; no crash. Back once returns Home. |
| 11.22 | In the site editor, press Save twice fast. (UI) | One new tile, no crash. |
| 11.23 | Open a site, browse ten pages, go Home. | The tile icon is still correct. (Optional: `adb shell run-as com.umuieme.videowebbrowser ls -l files/favicons` shows the file wasn't rewritten on every page.) |
| 11.24 | D-pad mode on a page whose whole body is clickable, and on a page with a small chat bubble in a corner. (UI) | The first arrow highlights a real link or button, not the whole page; the ring can leave the chat bubble and reach the page. |
| 11.25 | D-pad mode, highlight an item, hold OK. (UI) | The pointer appears directly at the item; it never flashes at its old place first. |

### Upgrade

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.26 | Install this build over the Milestone 10 build (no `pm clear`). | Same sites, history, bookmarks and theme. Default navigation mode matches the old "D-pad by default"; the search engine is Google; ad blocking on; force dark off. |

## Risks and open questions

1. **DECISION NEEDED: what pages see as their colour scheme.** Algorithmic darkening only works
   when the app's theme is marked dark (`isLightTheme=false`), and WebView also sets the pages'
   `prefers-color-scheme` from that attribute.
   - **Recommended: mark the app theme dark always.** Every page is told "dark is preferred", so
     sites with their own dark theme always use it (comfortable on a TV in a dim room). Force dark
     then only adds darkening for sites with no dark theme. The toggle applies live with a reload,
     and the WebView never has to be rebuilt. If the current theme already reports dark (the
     tester's `color-scheme` fixture shows it), nothing changes for Force dark off.
   - Option B: Force dark off means "light preferred" (`isLightTheme=true`), on means dark plus
     darkening. Sites look exactly as their default when off, but the theme is read when the WebView
     is created, so every toggle has to rebuild the WebView and reload the page (losing its Back
     history and video position).
   - Option C: pages follow the app theme (Dark/Light/System). Same rebuild cost as B, on every
     theme change.
2. **DECISION NEEDED: what "ad blocking" switches off.**
   - **Recommended: only the ad-domain list** (requests to listed hosts). Pop-up catching,
     redirect blocking, `intent:` blocking and "wants to open" stay on, since they are what gets you
     past popups and redirects to the video. Default on.
   - Option B: one switch for the whole navigation policy. Not recommended: a single toggle would
     also open the door to redirect chains and pop-unders.
3. **DECISION NEEDED: the search engine list.**
   - **Recommended: Google (default), DuckDuckGo, Bing, Brave Search**, fixed `https://` templates,
     no custom URL (a custom template is one more text field to validate and could be set to a
     non-http scheme).
   - Option B: add Ecosia and/or a YouTube search (`https://www.youtube.com/results?search_query=`)
     for a video-first app. YouTube in a WebView on TV may push its own TV app or consent pages.
4. **DECISION NEEDED: what the clear rows remove.**
   - **Recommended: three rows, each with a confirm.** History = the History table only. Cookies
     and site data = all cookies plus localStorage/IndexedDB (signs you out everywhere). Cache = the
     HTTP cache. Bookmarks, sites, favicons, settings and the allowlist are never touched.
   - Option B: one "Clear browsing data" row with checkboxes, like Chrome. More flexible, more
     remote presses, and a new multi-select component.
5. **DECISION NEEDED: how "Run setup again" behaves.**
   - **Recommended: Home stays underneath** (`[Home, Onboarding]`): Back on step 1 returns Home,
     the choices save as they're made, step 3 is optional ("Add a site" with Done), existing sites
     are kept, and a killed app restarts on Home.
   - Option B: a full reset (delete sites, settings, history, then first-run onboarding). That is
     what `pm clear` already does, and it's easy to trigger by mistake with a remote.
6. **DECISION NEEDED: changing the default navigation mode and sites you already switched.**
   - **Recommended: the default applies only to sites without their own choice** (the M9 rule; the
     row's subtitle says so).
   - Option B: also add "Reset all sites to the default" under it. One more row; easy to add later
     (one DAO update).
7. **DECISION NEEDED: how choice rows work with the remote.**
   - **Recommended: OK expands the options inline below the row; OK picks, Back cancels.** Works for
     2–4 options, shows them all at once, no new screen.
   - Option B: OK cycles to the next value. Fewer components, but reaching the 4th search engine
     needs three presses and it's easy to overshoot.
8. **DECISION NEEDED: the open reviewer fixes.**
   - **Recommended: include all six (steps 9–11).** Each is small, has a test, and two of them
     (duplicate routes, double Save) are crashes. This is the last milestone, so there's no later
     place for them.
   - Option B: only the two crash fixes; leave the favicon, spatial and pointer polish as known
     issues in the README.
9. **DECISION NEEDED: how far "consistent themes" goes.**
   - **Recommended: no new palette.** Keep tv-material's default dark and light schemes, unify the
     three side panels, name the fixed over-video colours, add Dark/Light previews and check every
     screen on the TV (11.3).
   - Option B: a custom brand colour scheme (primary/secondary matching the banner's colours). Nicer
     for the portfolio, but a visual design task that touches every screen.
10. **DECISION NEEDED: when a popup traps the D-pad ring.**
    - **Recommended: a modal `<dialog>`, `aria-modal="true"`, or a popup covering at least 30 % of
      the screen.** Real consent popups and modals still trap; small `role=dialog` widgets (chat,
      toasts) don't.
    - Option B: only explicit markers (`:modal`, `aria-modal`). Simpler, but many hand-made
      consent popups have neither and would stop trapping.
11. **DECISION NEEDED: Android backup rules.** Both XML files are untouched templates, and
    `allowBackup="true"` backs up everything, including WebView cookies, to the user's Google
    account.
    - **Recommended: keep backup on for the database, settings and favicons; exclude WebView data
      (`app_webview/`: cookies, site storage, cache).** History and bookmarks live in the same
      database file and come along. A restored TV then has your sites and settings but no logins.
    - Option B: `allowBackup="false"` (nothing backed up). Simplest and most private.
12. **v2 Compose test rule.** The dispatcher change can make some existing assertions flaky. Step 13
    has a fallback (keep v1 with a targeted suppression), so this can't block the milestone.
13. **`isLightTheme` on the current theme.** It isn't confirmed what `android:Theme.Material`
    reports today. UI case 6 records `prefers-color-scheme` after step 6; if the tester runs the
    fixture once before step 6 too, any change is visible. Covered by DECISION 1 either way.
14. **Cache clearing with a throwaway WebView** briefly loads the WebView provider over Home (a
    few hundred ms on the TV). It runs only after the confirm, and the row shows "Cleared" when it
    is done.
15. **Settings gets long** (about 15 rows plus the allowlist). `LazyColumn` scrolls the focused
    row into view; sections keep it scannable. Tests must scroll (harness note).
16. **Dependency bumps** may pull in behaviour changes; the step limits them to ones that need no
    code change and pass the full suite, and the report lists the rest.

## Done when

- [ ] Settings has Theme (Dark/Light/System), Force dark websites, Default navigation mode,
      Search engine, Block ads, Desktop site, Page zoom, the allowlist, Clear history, Clear
      cookies and site data, Clear cache, Run setup again and the version, in the sections from
      the approach; choice rows expand inline, clear rows confirm with Keep focused.
- [ ] The theme row recolours the app at once; the default navigation mode applies to sites
      without their own choice; the address bar searches with the chosen engine.
- [ ] Ad blocking off stops ad-domain blocking only (navigation policy unchanged); on restores it.
- [ ] Force dark darkens pages without a dark theme (live, with a reload) where WebView supports
      it, and the row is disabled where it doesn't.
- [ ] Clearing removes exactly what DECISION 4 says and nothing else, from Home and over a page.
- [ ] Run setup again works with Home underneath, optional step 3, sites kept.
- [ ] M8/M9 fixes: no duplicate-route crash on double OK, no constraint crash on double Save,
      favicon written at most once per visit at the same size, compress failures handled,
      html/body never a candidate, small `role=dialog` widgets don't trap, the pointer appears at
      the item after hold OK.
- [ ] One `SidePanel` for the menu and option panels; fixed colours named in `OverlayColors`;
      Dark and Light previews for every screen.
- [ ] No `onDPadMode`/`SETTINGS_DPAD`/`settings_dpad_default`/"Milestone 11" leftovers; backup
      rules no longer templates; redundant cast and deprecated compose rule fixed (or suppressed
      with a reason); lint shows no new warnings.
- [ ] Unit tests listed above pass; `SettingsAndPolishTest` cases 1–15 and the full existing UI
      suite pass on TV_API_31 with local fixtures only.
- [ ] `./gradlew assembleDebug lint test` passes.
- [ ] docs/TESTING.md has the Milestone 11 section and the superseded-case notes; README updated.
- [ ] No new production dependencies, no Room version change, no signing, secrets or release
      changes.
