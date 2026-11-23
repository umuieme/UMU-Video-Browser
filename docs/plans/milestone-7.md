# Milestone 7: Settings screen and menu, zoom, desktop UA, D-pad mode, icon and banner

## Goal

Holding Back now opens a real app menu over the page (the video keeps playing behind it), with
quick actions: reload, go to the home page, page zoom, desktop site, D-pad mode and Settings.
A Settings screen collects the same options plus the saved site, the "Always allow" list (with
remove) and the app version, all stored with DataStore so they survive restarts. The app also
gets a proper launcher icon and TV banner in place of the placeholders.

## Out of scope

- Signed release build, GitHub Releases workflow, version bump, README GIF, tag v1.0, the broad
  test sweep (Milestone 8). Nothing in this milestone touches signing, keystores, secrets or
  release publishing.
- Clearing cookies/cache, ad blocking on/off, per-site settings (zoom, UA or D-pad per domain),
  bookmarks, history, a URL bar. Not on the milestone list.
- Changing the Back chain itself (Milestone 6) beyond adding the menu and settings layers on top.
- targetSdk stays 35; hold-Back detection stays in `MainActivity.dispatchKeyEvent` exactly as
  built in Milestone 6. Only what a Long press *does* changes.
- No new production dependencies. Test-only dependencies (Compose UI test, coroutines-test,
  optionally UiAutomator) are added by the steps / tester that need them.

## Technical approach

**Settings data.** `SettingsRepository` gets three new DataStore Preferences keys: `desktop_mode`
(Boolean), `dpad_mode` (Boolean) and `page_zoom_percent` (Int), exposed together as one
`Flow<BrowserSettings>`. The repository's constructor takes a `DataStore<Preferences>` (the
`AppContainer` passes the existing `preferencesDataStore` delegate), so it can be unit tested on
the JVM with `PreferenceDataStoreFactory.create { tempFile }`. Zoom levels are a fixed list
(Chrome's: 50, 67, 75, 80, 90, 100, 110, 125, 150, 175, 200) in a pure `ZoomLevels` object;
stored values are snapped to the nearest level, so a corrupt value can't break anything.

**One UI state.** `BrowserViewModel` folds the settings and a new `AppOverlay`
(`None`, `Menu`, `Settings`) into `BrowserUiState.Browsing(url, settings, overlay)`. Overlay
transitions are a pure reducer (`OverlayNavigator`) so they are unit tested without Android:
hold Back toggles the menu (and from Settings goes to the menu), short Back closes one level
(Settings → Menu → None), "Change site" clears it. Hold Back on the setup screen or while
loading does nothing. The Milestone 6 placeholder (`MenuHint`, `menuHintVisible`,
`menu_coming`, `MENU_HINT_VISIBLE_MS`) is removed. `MainActivity` is unchanged: a Long press
still calls `viewModel.onMenuRequested()`.

**Overlays and the remote.** The menu and Settings are Compose for TV overlays drawn inside the
Activity's window (not Compose `Dialog`, which opens a second window and brings back the system
bars, the same reason `LeaveSiteDialog` is an overlay). While any overlay is open, the browser
reuses the mechanism that already works for the "leave site" dialog: `RemoteInputLayer` leaves
composition (its `KeyRouter` handler and Back steps unregister, so arrows and OK fall through
`dispatchKeyEvent` to normal Compose D-pad focus), and the WebView and the full-screen video view
are made unfocusable so focus search can only land on the overlay. Each overlay adds a
`BackHandler` while shown; being the newest `OnBackPressedCallback`, it wins over the page's Back
chain. No Compose key modifiers are added for remote handling: rows are ordinary focusable
`androidx.tv.material3` components (`ListItem`, `Switch`, `Button`), and the zoom row is three
buttons in a `Row`, so Left/Right/OK work through standard focus.

- The **menu** is a panel on the right edge of the screen with a light scrim, rendered by
  `BrowserScreen` (it needs the WebView and the `NavigationGuard` for Reload and Home). Zoom and
  toggle changes apply live, so the user sees the page change beside the panel.
- **Settings** is a full-screen opaque overlay rendered by `AppRoot` above `BrowserScreen`. It is
  an overlay, not a new `BrowserUiState`, because switching state would take `BrowserScreen` out
  of composition and destroy the WebView (page reload, video position lost).

**Desktop site.** `WebSettings.setUserAgentString`. A pure `DesktopUserAgent.from(defaultUa)`
turns the WebView's default UA (`WebSettings.getDefaultUserAgent`) into a desktop Chrome on
Linux UA: `Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko)
Chrome/<major>.0.0.0 Safari/537.36` (drops `Android`, the device model, `; wv`, `Version/4.0`
and `Mobile`; keeps the real Chrome major version so feature detection stays honest). Off = `null`
(WebView default). The UA is set when the WebView is created (before the first `loadUrl`), and a
later change sets it and calls `webView.reload()`. With a custom UA string, WebView sends no
User-Agent Client Hints (it only sends them for the default UA), so sites see only the desktop UA
string; no `UserAgentMetadata` override is needed.

**Page zoom.** CSS zoom on the top document (see DECISION NEEDED 1): it scales and reflows the
page like Chrome's Ctrl+/−, so zooming out gives desktop layouts more room and zooming in makes
text and buttons bigger without horizontal panning. A new `assets/js/zoom.js` exposes
`vwbApplyZoom({factor})`, which sets `zoom` on `document.documentElement` (inline, `!important`;
removes it at factor 1; waits for the document element if it doesn't exist yet; does nothing in
subframes, which are scaled with their parent). `PageScripts.zoom(percent)` wraps it like the
existing scripts. A per-WebView `PageZoom` keeps it applied:
`WebViewCompat.addDocumentStartJavaScript(zoomScript, setOf("*"))` for future documents (its
`ScriptHandler` is removed and replaced on each change; nothing is installed at 100%), plus
`evaluateJavascript` for the current page so the change is instant. If `DOCUMENT_START_SCRIPT`
is unsupported, it falls back to `evaluateJavascript` in `onPageFinished`. Pointer injection uses
screen coordinates, so pointer and clicks are unaffected by zoom.

**D-pad mode.** The `InputMode.DPad` placeholder from Milestone 3 becomes real.
`RemoteInputController` gets a base mode (`Pointer` or `DPad`) set by `setDPadMode(enabled)`:
in `DPad`, arrows and OK (including hold OK) are not consumed, so they reach the WebView, which
turns them into `ArrowUp`/`Enter` key events for sites with their own TV navigation. Full-screen
video still switches to video control, and leaving full screen returns to the base mode (today it
always returns to `Pointer`). The pointer overlay is hidden in `DPad`. Media keys: see DECISION
NEEDED 2. The setting is persisted and applied from `BrowserSettings` in `RemoteInputLayer`.

**Icon and banner.** Hand-written vector drawables (no PNGs, no new tools): a new adaptive icon
foreground (white play triangle in a rounded browser-window frame) and background in the
existing banner colours (#121826 navy, #E53935 red), a dedicated single-colour `monochrome`
layer, and a redrawn 320x180dp `tv_banner` using the same mark plus the "VIDEO WEB BROWSER"
lettering as paths.

## Steps

Each step ends with `./gradlew assembleDebug lint test` passing.

### 1. Settings data: BrowserSettings, ZoomLevels, repository keys

Files:
- add `data/BrowserSettings.kt`: `data class BrowserSettings(desktopMode = false, dpadMode = false, zoomPercent = 100)`.
- add `data/ZoomLevels.kt`: `LEVELS`, `DEFAULT = 100`, `next(p)`, `previous(p)` (clamped at the
  ends, return the same value there), `snap(p)` (nearest level; invalid/out-of-range values snap
  to the nearest end), `canZoomIn/canZoomOut`.
- change `data/SettingsRepository.kt`: primary constructor takes `DataStore<Preferences>`; keep
  the `Context` delegate at file level and add a small factory or secondary path used by
  `AppContainer`. Add keys `DESKTOP_MODE`, `DPAD_MODE`, `PAGE_ZOOM_PERCENT`; add
  `val browserSettings: Flow<BrowserSettings>` (zoom passed through `ZoomLevels.snap`,
  `distinctUntilChanged`); add `setDesktopMode`, `setDPadMode`, `setZoomPercent` (snaps before
  writing). Update the `removeAllowedDomain` KDoc (now used).
- change `AppContainer.kt`: build the repository with `context.settingsDataStore`.
- `gradle/libs.versions.toml` + `app/build.gradle.kts`: `testImplementation` of
  `org.jetbrains.kotlinx:kotlinx-coroutines-test` (test-only).

Check:
- add `src/test/.../data/ZoomLevelsTest.kt`: next/previous through the list, clamping at 50 and
  200, snap of 100, 33, 101, 999, -5, 0.
- add `src/test/.../data/SettingsRepositoryTest.kt` (JVM, `PreferenceDataStoreFactory.create`
  with a `TemporaryFolder` file, `runTest`): defaults when empty; each setter round-trips;
  `setZoomPercent(103)` stores 100; allowlist add/remove; existing `homeUrl` still works.

### 2. Desktop user agent

Files:
- add `browser/DesktopUserAgent.kt`: pure `fun from(defaultUa: String): String` (regex for
  `Chrome/(\d+)`, fallback major version constant if missing) and
  `fun forSettings(desktopMode: Boolean, defaultUa: String): String?` (`null` = WebView default).
- change `browser/WebViewFactory.kt`: `create(...)` takes the initial `BrowserSettings` and sets
  `settings.userAgentString` before anything loads. Explain in a comment why the UA must be set
  before `loadUrl`.
- change `ui/BrowserScreen.kt`: `BrowserScreen` gets a `browserSettings: BrowserSettings` param
  (temporarily fed from a new `viewModel.browserSettings` value or the Browsing state, finished
  in step 5). In `WebViewHost`, `LaunchedEffect(webView, desktopMode)`: compute the wanted UA;
  if it differs from `webView.settings.userAgentString`, set it and `webView.reload()`. At first
  composition they already match, so there is no double load.

Check:
- add `src/test/.../browser/DesktopUserAgentTest.kt` with real-looking inputs: a Google TV UA
  (`Linux; Android 12; Smart TV Build/...; wv ... Version/4.0 Chrome/131.0.6778.135 Safari/537.36`),
  a phone UA with `Mobile`, a UA without a Chrome token. Assert: contains `X11; Linux x86_64` and
  `Chrome/131.0.0.0`; doesn't contain `Android`, `wv`, `Mobile`, `Version/4.0`; `forSettings(false, ua)` is null.

### 3. Page zoom

Files:
- add `assets/js/zoom.js`: `function vwbApplyZoom(args)` as described in the approach. Top frame
  only (`window.top === window`), inline `style.setProperty('zoom', f, 'important')`, remove the
  property at factor 1, and if `document.documentElement` is null, apply once it exists
  (MutationObserver on `document`, disconnected after applying). Header comment explaining CSS
  zoom vs. browser zoom.
- change `browser/PageScripts.kt`: `fun zoom(percent: Int): String` via the existing `wrap`
  (no helpers needed: pass `""` or add an overload), args `{"factor": percent / 100.0}`.
- add `browser/PageZoom.kt`: one per WebView; `fun apply(webView, percent)` removes the previous
  `ScriptHandler`, adds a new document-start script when `percent != 100` (feature-checked with
  `WebViewFeature.DOCUMENT_START_SCRIPT` right before the call, like `MediaController`), then
  `evaluateJavascript(pageScripts.zoom(percent))` on the current page. `fun onPageFinished()`
  re-applies only in the fallback (feature unsupported) case. `release()` drops the handler.
- change `browser/BrowserWebViewClient.kt` / `PageListener` only if needed for the fallback
  `onPageFinished` hook (prefer calling it from the existing `PageState.onPageFinished` path in
  `BrowserScreen`).
- change `ui/BrowserScreen.kt`: `remember(creationAttempt) { PageZoom(pageScripts) }`;
  apply once right after creation (before the first load, so the first document is already
  zoomed) and in `LaunchedEffect(webView, zoomPercent)` on change; release in `onDispose`.

Check:
- extend `src/test/.../browser/PageScriptsTest.kt` (create if missing; `wrap` is pure):
  `zoom(125)` contains `vwbApplyZoom({"factor":1.25})`; `zoom(100)` passes factor 1.
- UI test (tester, see "Tests to write"): computed zoom on a fixture page, and that it survives
  loading a second fixture page.

### 4. D-pad mode in the input controller

Files:
- change `input/RemoteInputController.kt`:
  - `private var baseMode = InputMode.Pointer`; `fun setDPadMode(enabled: Boolean): List<InputCommand>`.
    If not in full screen, switch to the new base mode (resetting held keys, emit
    `ModeChanged`); if in full screen, only remember it.
  - `exitFullscreen()` returns to `baseMode` instead of always `Pointer`.
  - `DPad` key handling: arrows and OK (DOWN, repeats, UP) return `NotConsumed`; no long-press
    timer is armed. Media keys per DECISION NEEDED 2.
  - Update the KDoc of `InputMode.DPad` (remove "Milestone 7" placeholders).
- change `ui/RemoteInputLayer.kt`: new param `dpadMode: Boolean`;
  `LaunchedEffect(dpadMode, session) { session.setDPadMode(dpadMode) }`; in `apply()`, hide the
  pointer (`state.visible = false`, alpha 0) whenever `controller.mode == DPad`, and don't
  reveal it on `ModeChanged(DPad)`. The pointer overlay keeps its last position for when D-pad
  mode is turned off.
- change `ui/BrowserScreen.kt`: pass `browserSettings.dpadMode` to `RemoteInputLayer`.

Check: extend `src/test/.../input/RemoteInputControllerTest.kt`:
- D-pad mode: arrows/OK down, repeat, up all `NotConsumed`; holding OK past `LONG_PRESS_MS`
  never enters scroll mode; `nextDeadlineMs` stays null.
- `setDPadMode(true)` while an arrow is held emits `DirectionsChanged(empty)` then
  `ModeChanged(DPad)`; while in scroll mode ends scroll mode.
- full screen from D-pad mode: video control works (OK = TogglePlay); `exitFullscreen()` returns
  to `DPad`; `setDPadMode(false)` during full screen → exit returns to `Pointer`.
- media keys in D-pad mode per DECISION NEEDED 2.
- existing Pointer-mode tests unchanged.

### 5. Overlay state in the ViewModel; browser input suspends while an overlay is open

Files:
- add `ui/AppOverlay.kt`: `enum class AppOverlay { None, Menu, Settings }` and
  `object OverlayNavigator` with pure functions `onHoldBack(current)`
  (None→Menu, Menu→None, Settings→Menu), `onBack(current)` (Settings→Menu, Menu→None,
  None→None), `openSettings()`.
- change `ui/BrowserUiState.kt`: `Browsing(url, settings: BrowserSettings, overlay: AppOverlay)`.
- change `ui/BrowserViewModel.kt`: combine `homeUrl`, `setupError`, `changingSite`,
  `browserSettings`, `overlay`. `onMenuRequested()` applies `onHoldBack` only when the current
  state is `Browsing`. Add `onOverlayBack()`, `openSettings()`, `closeOverlay()`,
  `setDesktopMode`, `setDPadMode`, `zoomIn`, `zoomOut`, `resetZoom`, `removeAllowedDomain`.
  `changeSite()` and `cancelChangeSite()` reset the overlay to `None`. Remove
  `menuHintVisible` / `onMenuRequested` hint job.
- change `ui/AppRoot.kt`: remove `MenuHint`; pass `state.settings` and `state.overlay` to
  `BrowserScreen`.
- change `ui/BrowserScreen.kt`: `overlayOpen = overlay != AppOverlay.None`. Generalise the
  `askOpen` logic to `inputBlocked = askOpen || overlayOpen`: `RemoteInputLayer` only when
  `error == null && !inputBlocked`; WebView `isFocusable = !inputBlocked`; `FullscreenVideoHost`
  gets an `update` block setting `isFocusable = !inputBlocked`; when the overlay closes during
  full screen, focus goes back to the full-screen view (not the WebView).
- remove `menu_coming` from `strings.xml` and `MENU_HINT_VISIBLE_MS` from `InputTuning.kt`.
- update the KDoc in `input/KeyRouter.kt` (the menu doesn't register a handler; overlays suspend
  the pointer layer instead) and `browser/back/BackStepCallback.kt` (menu/settings BackHandlers
  sit on top of the chain).

Check:
- add `src/test/.../ui/OverlayNavigatorTest.kt`: every transition above, including hold Back
  twice returning to None and Back from None staying None.
- Build: hold Back now sets `Menu` (nothing drawn until step 6), short Back still runs the chain.

### 6. App menu panel

Files:
- add `ui/settings/SettingRows.kt` (shared by menu and Settings): `ActionRow(title, onClick)`,
  `ToggleRow(title, subtitle, checked, onToggle)` (a `ListItem` whose trailing content is a
  tv-material `Switch`; OK on the row toggles), `ZoomRow(percent, onZoomOut, onReset, onZoomIn)`
  (a `Row` with `focusGroup()`: "−" button, "110 %" button that resets to 100, "+" button;
  − and + disabled at the ends). Text glyphs, no icon library.
- add `ui/menu/AppMenu.kt`: right-side panel (about 380dp wide, `colorScheme.surface` at ~95%
  alpha, full height, overscan-safe padding) over a light scrim on the rest of the screen.
  Items, top to bottom: Reload, Home page, Zoom row, Desktop site (toggle), D-pad mode (toggle),
  Settings. Title "Menu". The first item gets focus on open (`FocusRequester` +
  `LaunchedEffect`), or "Settings" when returning from Settings. `BackHandler(onBack = onClose)`.
  `focusGroup()` + `focusProperties` so focus can't leave the panel (Left from the panel stays).
- change `ui/BrowserScreen.kt`: draw `AppMenu` at the end of the outer `Box` when
  `overlay == Menu`. Actions:
  - Reload: if the WebView is usable and the page shown, `webView.reload()`; if the error panel is
    up, the same as its Retry; if the WebView is missing or its renderer died, the same as that
    panel's Retry (`creationAttempt++`). Then close the menu.
  - Home page: `guard.loadTrusted(webView, url, isHome = true)`, close the menu.
  - Zoom / Desktop site / D-pad mode: call the ViewModel; the menu stays open so the change can
    be seen and repeated.
  - Settings: `viewModel.openSettings()`.
  - If the leave-site dialog is open when the menu is requested, close the menu immediately
    (the dialog must be answered first; two focus traps at once would fight).
- add strings: `menu_title`, `menu_reload`, `menu_home`, `menu_zoom`, `menu_zoom_value`
  (`%1$d %%`), `menu_desktop_site`, `menu_desktop_site_summary`, `menu_dpad_mode`,
  `menu_dpad_mode_summary`, `menu_settings`.

Check:
- Build/lint/test. UI tests (tester): see "Tests to write" (menu open/focus/close, zoom and
  toggles from the menu).

### 7. Settings screen

Files:
- add `ui/settings/SettingsScreen.kt`: full-screen `Surface` (opaque) with a title and a
  `LazyColumn` (Compose foundation; focus moves bring items into view) of sections:
  - Website: current home URL + "Change site" → `viewModel.changeSite()` (existing setup flow,
    prefilled).
  - Playback and browsing: Desktop site toggle, D-pad mode toggle, Zoom row.
  - Always-allowed sites: one row per domain from `sitePermissions.allowlist` (sorted); OK opens
    an inline confirm (row turns into "Remove" / "Keep" buttons) to avoid accidental removal;
    "No sites yet" when empty.
  - About: app version (`BuildConfig.VERSION_NAME`), one-line description of hold Back / hold OK.
  First focusable row is focused on open. `BackHandler` → `viewModel.onOverlayBack()` (returns
  to the menu).
- change `ui/AppRoot.kt`: when `state.overlay == Settings`, draw `SettingsScreen` above
  `BrowserScreen` in the same `Box`, fed from the Browsing state and `sitePermissions`.
- add the `settings_*` strings.

Check:
- Build/lint/test. Remove-domain flow covered by a UI test (tester). Removing a domain takes
  effect for the next navigation because `BrowserScreen` already pushes the latest permissions
  to the guard in a `SideEffect`.

### 8. Launcher icon and TV banner

Files:
- replace `res/drawable/ic_launcher_foreground.xml` (play-in-browser-window mark inside the
  66dp safe zone of the 108dp canvas), `res/drawable/ic_launcher_background.xml` (solid
  #121826), add `res/drawable/ic_launcher_monochrome.xml` (same mark, single colour, no
  gradient) and point `<monochrome>` at it in both `mipmap-anydpi/ic_launcher*.xml`.
- replace `res/drawable/tv_banner.xml`: same mark at the left, "VIDEO WEB BROWSER" lettering as
  paths, accent strip. Keep 320x180dp, keep the content away from the outer ~10% (launchers
  crop/round the corners). Update its header comment (no longer a placeholder).

Check: `assembleDebug lint` (no new icon/vector warnings); render in Android Studio preview if
available. Manual TV cases 7.40–7.41.

### 9. Documentation

Files:
- `docs/TESTING.md`: add the Milestone 7 section below; rewrite 6.27–6.30 to point at the menu
  ("hold Back opens the menu, see 7.1") since the placeholder hint is gone.
- `README.md`: status table (M7 Done is set by the orchestrator, but update the "Hold Back" row to
  "App menu: reload, home, zoom, desktop site, D-pad mode, settings") and a short "Settings"
  paragraph.
- KDoc sweep for "Milestone 7" placeholders (`grep -r "Milestone 7" app/src`).

Check: `grep -rn "Milestone 7\|menu_coming\|MENU_HINT" app/src` returns nothing stale.

## Tests to write (tester)

Unit tests (JVM, `src/test`), from the steps above: `ZoomLevelsTest`, `SettingsRepositoryTest`,
`DesktopUserAgentTest`, `PageScriptsTest` (zoom), `OverlayNavigatorTest`, additions to
`RemoteInputControllerTest`.

UI tests (`src/androidTest`, TV_API_31). This is the first milestone with UI tests, so it sets up
the harness:
- Test-only deps: `androidTestImplementation(platform(libs.androidx.compose.bom))` and
  `androidx.compose.ui:ui-test-junit4`. `createAndroidComposeRule<MainActivity>()` doesn't need
  `ui-test-manifest`.
- Fixtures in `app/src/androidTest/assets/fixtures/`: `keys.html` (records `keydown` `key`
  values into `window.__keys`), `zoom-a.html` and `zoom-b.html` (plain text pages, a link from
  a to b), `ua.html` (prints `navigator.userAgent`).
- Loading fixtures without network: androidTest assets are in the *test* APK, so
  `file:///android_asset/` in the app's WebView can't see them. In `@Before`, clear DataStore,
  save home URL `about:blank` through `AppContainer.settingsRepository`, launch, find the WebView
  in the Activity's view tree, read the fixture from
  `InstrumentationRegistry.getInstrumentation().context.assets`, and call
  `loadDataWithBaseURL("https://fixture.test/<name>", html, "text/html", "utf-8", null)` on the
  main thread. Read results with `evaluateJavascript` + `CountDownLatch`/`waitUntil`.
- Key events: `MainActivity` deliberately ignores key events with the virtual-keyboard device id
  for pointer routing. Back works with any device id; for D-pad mode tests build
  `KeyEvent(downTime, eventTime, action, code, repeat, 0, /*deviceId*/ a non-virtual id, 0, 0, InputDevice.SOURCE_DPAD)`
  and send with `Instrumentation.sendKeySync`. Hold Back = send DOWN, `waitUntil` the menu is
  shown (the app's own 600 ms timer fires while held), then send UP; no `Thread.sleep`.

Cases:
1. Hold Back on a page opens the menu; "Reload" is focused; DPad Down moves focus to "Home
   page"; Back closes the menu; a second hold Back opens it, a third closes it.
2. Hold Back on the setup screen (fresh DataStore, no home URL): no menu.
3. Menu → Settings opens the Settings screen; Back returns to the menu with "Settings" focused;
   Back again closes everything.
4. Zoom: on `zoom-a`, menu "+" once → `getComputedStyle(document.documentElement).zoom` is
   `1.1`; load `zoom-b` → still `1.1`; reset → `1`. DataStore `page_zoom_percent` is 110 then 100.
5. Desktop site toggle → `webView.settings.userAgentString` contains `X11; Linux x86_64`; after
   loading `ua.html`, `navigator.userAgent` matches; toggle off → default UA back.
6. D-pad mode: toggle on in the menu, close it; send DPad Down with a non-virtual device id →
   `window.__keys` contains `ArrowDown`; pointer overlay not shown. Toggle off → the same key does
   not reach the page.
7. Settings remove domain: seed `example.org` in the allowlist; open Settings; select it, confirm
   Remove → repository allowlist is empty and the row shows "No sites yet".
8. Settings persist: toggle desktop + D-pad, finish and relaunch the Activity → both still on.

## docs/TESTING.md: Milestone 7 section to add

Notes: use the physical remote. Hold Back = about one second. Cases covered by UI tests are
marked (UI); still run them once on the TV for feel.

### Menu

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.1 | On a page, hold Back about a second. (UI) | A menu panel slides in on the right while Back is still held; the page stays visible on the left. "Reload" is highlighted. The page doesn't go back. |
| 7.2 | Press Down/Up through the menu, then Left and Right. | Focus moves through Reload, Home page, Zoom, Desktop site, D-pad mode, Settings. Left/Right only move inside the zoom row; focus never leaves the panel and the pointer doesn't appear. |
| 7.3 | Press Back. (UI) | The menu closes; the pointer works as before at the same position. |
| 7.4 | Open the menu, hold Back again. (UI) | The menu closes. |
| 7.5 | Play a video inline, open the menu. | The video keeps playing behind the panel; the screen doesn't dim. Close the menu: OK/Play-Pause control the video again. |
| 7.6 | In full-screen video, hold Back. | The menu opens over the video. Back closes it; full screen stays; OK = play/pause, Left/Right = seek again. |
| 7.7 | Open a link on the site, then menu → Home page. | The home page loads; the menu closes. |
| 7.8 | Menu → Reload. | The page reloads; the menu closes. |
| 7.9 | Trigger a load error (Wi-Fi off), turn Wi-Fi on, menu → Reload. | The page loads (same as Retry). |
| 7.10 | `pm clear`, launch, hold Back on the setup screen. (UI) | Nothing happens; the app doesn't exit. |
| 7.11 | Click a cross-site link so the "wants to open" dialog shows, then hold Back. | The dialog stays and keeps focus; no menu. Answer it, then hold Back: the menu opens. |

### Zoom

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.12 | Menu → Zoom "+" three times. (UI) | The page beside the panel gets bigger at each press and re-flows (text wraps, no sideways scrolling needed); the value shows 110 %, 125 %, 150 %. |
| 7.13 | Zoom "−" down to 50 %. | The page shrinks and re-flows into a wider layout; "−" becomes disabled at 50 %. |
| 7.14 | At 125 %, close the menu, open other pages of the site. (UI) | Every page opens at 125 % without first flashing at 100 %. |
| 7.15 | At 125 %, move the pointer onto links and buttons and click. | Clicks land exactly under the pointer tip. Scroll mode scrolls the element under the pointer. |
| 7.16 | At 125 %, play a video full screen. | The video fills the screen normally (zoom doesn't affect full screen). |
| 7.17 | Force-stop and relaunch. | The site opens at the saved zoom. |
| 7.18 | Menu → press the "125 %" value. (UI) | Zoom returns to 100 %. |

### Desktop site

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.19 | Open `https://www.whatismybrowser.com/detect/what-is-my-user-agent/` (change site temporarily), menu → Desktop site on. (UI for the UA string) | The page reloads and shows a Linux desktop Chrome user agent (no "Android", no "wv"). |
| 7.20 | On your own site, turn Desktop site on. | The page reloads with the site's desktop layout (if it has one). Turn it off: the TV/mobile layout returns. |
| 7.21 | With Desktop site on, play a video, use full screen and the remote keys. | Same behaviour as 4.6–4.14. |
| 7.22 | With Desktop site on, play the Widevine asset on the Shaka demo (4.26). | It plays. |
| 7.23 | Force-stop and relaunch. | Desktop site is still on (the desktop layout loads directly). |

### D-pad mode

Good test page: a site with its own TV/keyboard navigation (e.g. `https://www.youtube.com/tv` if
it loads, or any site with keyboard-navigable tiles).

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.24 | Menu → D-pad mode on, close the menu. (UI) | The pointer disappears. Arrows move the site's own highlight (or scroll the page if the site has none); OK activates the highlighted item. |
| 7.25 | In D-pad mode, hold OK. | No scroll mode; the site gets the OK key. |
| 7.26 | In D-pad mode, press Play/Pause on a page with a video. | Per DECISION NEEDED 2 (recommended: the video pauses/resumes with OSD). |
| 7.27 | In D-pad mode, start a video full screen. | OK = play/pause, Left/Right = seek, Up = pointer over the video, as in 4.6–4.14. Back leaves full screen and you are back in D-pad mode (no pointer). |
| 7.28 | In D-pad mode, press Back on a page. | Normal Back chain (site popup, history, exit toast). |
| 7.29 | Turn D-pad mode off from the menu. | The pointer reappears where it was and works. |
| 7.30 | Turn D-pad mode on, force-stop and relaunch. | The app starts in D-pad mode. |

### Settings

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.31 | Menu → Settings. (UI) | A full-screen Settings page; the first row is highlighted. The video page behind it is not reloaded. |
| 7.32 | Move through all rows with Up/Down. | Focus moves row by row; the list scrolls to keep the focused row visible. |
| 7.33 | Toggle Desktop site and D-pad mode, change zoom here. | Same effects as from the menu; the menu shows the same values afterwards. |
| 7.34 | "Change site". | The setup screen opens prefilled with the current URL (as in 2.20b). Back returns to the browser. |
| 7.35 | Choose "Always allow" for a site (5.14), then open Settings. | The domain is listed under Always-allowed sites. |
| 7.36 | Select it, choose Remove. (UI) | It disappears from the list. Clicking a link to that site asks again (5.8). |
| 7.37 | Select a domain, choose Keep (or press Back on the confirm). | Nothing is removed. |
| 7.38 | Press Back on Settings. (UI) | The menu is shown with "Settings" highlighted. Back again returns to the page, which never reloaded. |
| 7.39 | About row. | Shows the version (0.1.0). |

### Icon and banner

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.40 | Google TV home → Apps (and the favourites row). | The new banner (play mark + "VIDEO WEB BROWSER") is shown sharp, nothing cut off at the edges. |
| 7.41 | Settings → Apps → See all apps. | The new round/adaptive icon is shown, not the Android robot. |

## Risks and open questions

1. **DECISION NEEDED: how page zoom works.**
   - **Recommended: CSS zoom on the top document (injected `zoom.js`).** Re-flows like a desktop
     browser's zoom, works for zooming out (wider desktop layouts) and in, applies before first
     paint on every page via a document-start script. Risk: on WebView older than Chromium 128
     (pre-standardised CSS zoom), page scripts that measure positions (some players, our
     scroll locator) may see unzoomed coordinates; a TV with an up-to-date WebView is fine.
     A page that sets its own `zoom` on `<html>` would be overridden.
   - Option B: `WebSettings.textZoom`. Official one-line API, zero JS, but only scales text:
     images, buttons and players stay the same size and you can't zoom a layout out.
   - Option C: `WebView.setInitialScale` / `zoomBy`. Visual magnification only (no re-flow),
     zoomed-in pages need sideways panning, and many sites block it with `user-scalable=no`.

2. **DECISION NEEDED: media keys in D-pad mode.** The Milestone 3 stub lets them pass to the page.
   - **Recommended: the app keeps handling Play/Pause/FF/Rewind in D-pad mode exactly as in pointer
     mode** (media agent when a video is known, otherwise pass to the page). Play/Pause then
     always works, which is the app's main job; sites with their own TV UI still get the key when
     the agent sees no video. Risk: a TV-style site that also listens for the key gets nothing
     when we've consumed it (it still sees the video's play/pause events).
   - Option B: pass media keys straight to the page in D-pad mode (current stub behaviour).

3. **DECISION NEEDED: icon and banner artwork.**
   - **Recommended: the coder draws simple vector art now** (play mark in a browser-window frame,
     existing navy/red colours, banner lettering as paths). No tools or binaries; easy to replace.
   - Option B: you provide artwork (a 512px icon and a 320x180dp/1280x720px banner) and the coder
     only wires it in; step 8 waits for the files.

4. Desktop UA platform string: Linux x86_64 is the closest truth for WebView's software Widevine
   (L3, like desktop Linux Chrome). A Windows UA might get "better" layouts on a few sites but can
   make DRM sites expect PlayReady/L1 and fail. Not a decision unless you want Windows.
5. Toggling Desktop site reloads the *current* URL. If the site had already redirected to an
   `m.` mobile domain, the reload stays there; "Home page" in the menu gets back to the desktop
   home. Documented, not fixed.
6. Overlays drop the pointer layer from composition, so Play/Pause does nothing while the menu or
   Settings is open (keys go to Compose focus). Acceptable for a menu; noted in case it bothers you.
7. Settings is drawn over a live WebView; video keeps playing (audio audible) behind an opaque
   screen. Recommended to leave it; pausing would need the media agent and resume logic.
8. UI test harness: fixtures are loaded with `loadDataWithBaseURL` from the test APK's assets
   (no network, no extra dependency). If the tester prefers a local HTTP server instead, it would
   need a debug-only cleartext network config; flag it rather than add it silently.

## Done when

- [ ] Hold Back on a page (inline or full-screen video) opens the menu while Back is held; Back
      or hold Back closes it; hold Back on the setup screen does nothing; the placeholder hint,
      its string and tuning constant are gone.
- [ ] Menu: Reload, Home page, Zoom −/value/+, Desktop site, D-pad mode, Settings all work with
      arrows/OK/Back only; focus starts on Reload and can't leave the panel; the page and video
      keep running behind it and the pointer is back afterwards.
- [ ] Settings screen: site + Change site, toggles, zoom, Always-allowed list with confirmed
      remove, version; Back returns to the menu; the WebView is never reloaded by opening it.
- [ ] Desktop site, D-pad mode and zoom are stored in DataStore and applied on relaunch;
      desktop UA has no `Android`/`wv`/`Mobile`; zoom applies to every new page without a flash.
- [ ] D-pad mode: arrows/OK reach the page, no pointer, no scroll mode; full-screen video
      control still works and returns to D-pad mode; media keys per decision 2.
- [ ] New launcher icon (with monochrome layer) and TV banner; no placeholder comments left.
- [ ] Unit tests added and passing: ZoomLevels, SettingsRepository, DesktopUserAgent,
      PageScripts zoom, OverlayNavigator, RemoteInputController D-pad cases.
- [ ] UI tests 1–8 above pass on TV_API_31 using local fixtures only.
- [ ] `./gradlew assembleDebug lint test` passes with no new lint warnings.
- [ ] docs/TESTING.md has the Milestone 7 section and updated 6.27–6.30; README controls table
      updated; no stale "Milestone 7" placeholders in `app/src`.
- [ ] No production dependencies added; no signing, keystore, secrets or release changes.
