# Milestone 9: D-pad spatial navigation

## Goal

D-pad mode stops being "send the arrows to the site and hope". The arrows now jump a visible
highlight ring between the page's links, buttons and other clickable things, picking the nearest
one in that direction. The page scrolls to keep the ring in view. While a site popup is open the
ring stays inside it. Where there is nothing to jump to, the page (or the popup) scrolls instead.
OK taps the highlighted item like a finger would, and holding OK switches to the pointer. Each
site remembers whether you last used it with the pointer or the D-pad.

## Out of scope

- **Milestone 10:** address bar, history, bookmarks, and the new menu items Back, Forward,
  Refresh, Home, Address bar, Bookmark page, Bookmarks, History and **Switch mode**. In M9 the
  existing menu row "D-pad mode" becomes per site. M10 may replace it with "Switch mode".
- **Milestone 11:** a proper "Default navigation mode" setting (choice row), the theme row,
  search engine, force-dark, the ad-blocking toggle, clearing data, replaying onboarding, theme
  polish and the dead-code sweep. M9 only relabels the existing global D-pad toggle so it reads
  as "default" (see DECISION NEEDED 2).
- Spatial navigation **inside** iframes. Cross-origin frames can't be reached from our script.
  Same-origin frames are skipped too, to keep this simple. An iframe as a whole (e.g. an
  embedded player) is one item, and OK taps its centre.
- Hover effects in D-pad mode (menus that open only on mouse hover). See risk 5.
- Changing range sliders, or typing, with the arrows. Typing still goes through the on-screen
  keyboard after OK on a text field.
- Per-site zoom, desktop UA or allowlist. Only the navigation mode is per site.
- targetSdk stays 35. Back and hold-Back handling in `MainActivity.dispatchKeyEvent` don't
  change. No signing, keystore, secrets or release changes. No new production dependencies.

## Technical approach

### Overview

```
remote key → MainActivity.dispatchKeyEvent → KeyRouter → InputSession (RemoteInputLayer)
  → RemoteInputController (pure)        → InputCommand.SpatialMove / SpatialActivate / PointerModeChosen
  → SpatialNavDriver (Android glue)     → evaluateJavascript(spatial-nav.js "query")
  → SpatialSnapshot.parse (pure)        → SpatialNavigator.decide (pure) → Move | Show | Scroll | Stay
  → evaluateJavascript("focus")  /  InputInjector.scroll (native wheel)  /  InputInjector.click (native tap)
per-site mode: Site.navigationMode (Room) → BrowserViewModel → AppRoot → BrowserScreen → RemoteInputLayer
```

JavaScript does only the DOM work: it finds what is clickable, measures it, draws the ring and
scrolls things into view. Kotlin makes every decision (which item is "next", whether to scroll
instead, where OK taps). The decision code is pure and unit-tested on the JVM. This follows the
pattern scroll mode already uses: `scroll-locator.js` measures, `ScrollTarget.parse` reads the
answer, and Kotlin sends native wheel events.

### The page script: `assets/js/spatial-nav.js`

Like `scroll-locator.js`, this is an on-demand script. `PageScripts` wraps it with `modals.js`
in one function per call, and it runs with `evaluateJavascript` in the main frame. It has four
entry functions:

- `vwbSpatialQuery({dir})` collects every clickable element that is at least partly inside the
  viewport, within the current **scope**, and returns
  `{vw, vh, scope: "page"|"modal", current: rect|null, candidates: [rect...], scroll: {fx, fy}|null}`.
  Rects are viewport-relative CSS px `{l, t, r, b}`. `current` is the highlighted element, which
  may be off-screen, and it is not repeated among the candidates. A candidate's index is its id.
  `scroll` is where native wheel events should go to scroll further in `dir` (fractions of the
  viewport, like `ScrollTarget`), or null if nothing in the scope can scroll that way.
- `vwbSpatialFocus({i, reveal, marginFraction})` makes candidate `i` from the last query the
  current element. It moves the ring there and calls `el.focus({preventScroll: true})`, so the
  site's own `:focus` styles and keyboard handlers apply (text fields excepted, see below). When
  `reveal` is true it also calls `scrollIntoView({block: "nearest", inline: "nearest",
  behavior: "smooth"})` with a temporary `scroll-margin`, so the item doesn't stop flush against
  the edge. It returns the new rect.
- `vwbSpatialCurrent({flash})` returns the current element's visible-part rect, or null if it is
  gone or off-screen. With `flash` it also plays a short pulse on the ring (the OK feedback).
- `vwbSpatialClear()` removes the ring and forgets the current element.

**State between calls.** Each call is a fresh function, so state lives on the page in one object
under `window[Symbol.for("vwb.spatial")]`: `{current, candidates, ring, listeners}`. A
`Symbol.for` key isn't listed by `Object.keys` or `for…in`, so site scripts don't trip over it,
and it disappears with the document on navigation. So a new page always starts without a
highlight. After a single-page-app route change, a `current` that is no longer in the document
(`!isConnected`) counts as null.

**Clickable detection.** We start from elements that are clickable by meaning: `a[href]`,
`button`, `input` except hidden ones, `select`, `textarea`, `summary`, `[onclick]`, the common
ARIA widget roles (button, link, tab, menuitem*, option, checkbox, radio, switch, treeitem),
`[tabindex]` other than `-1`, `[contenteditable]`, `video`, `audio[controls]` and `iframe`. We
add the roots of `cursor: pointer` subtrees: elements whose computed cursor is `pointer` while
their parent's isn't. `cursor` is inherited, so this finds the clickable `div` and not all of
its children. The scan pierces open shadow roots and is capped (about 4000 elements scanned,
like scroll-locator's 3000-element cap). We drop:

- disabled or `aria-disabled="true"` elements, and anything inside `[inert]`;
- elements failing `vwbIsVisible` from `modals.js` (size, visibility, opacity);
- elements covered by something else. `document.elementFromPoint` is sampled at the centre of
  the visible part, then at points 25% in from each corner, and the element must be hit (or
  contain the hit) at one of them. This also drops items clipped away by an `overflow: hidden`
  carousel;
- a pointer-cursor root or `[tabindex]` element nested inside a semantic candidate, and a child
  candidate whose rect almost equals its candidate ancestor's (at least 90% overlap). The
  ancestor is kept, so a card link and its separate "save" button stay two items.

The output is capped at 400 candidates.

**Scope (the modal focus trap).** `vwbTopModal()` from `modals.js` already finds the topmost
open site popup for Back and scroll mode. If it returns one, only candidates inside it count, a
`current` outside it is treated as null, and `scroll` comes from the popup's own scrollable part.
The ring can never leave an open popup, and Back (the M6 chain) still closes it.

**Scroll point for "nothing in that direction".** The script walks up from the current element
through its scrollable ancestors, using the same `canScroll(el)` test as `scroll-locator.js`
(copied into a small helper or moved to `modals.js`, coder's choice). The first ancestor that
can scroll in `dir` gives the point: the centre of its visible rect. If there is none, it
checks the popup's scrollable part (when the scope is a modal), then the document scroller
(`scrollingElement` can scroll in `dir`). If nothing can scroll, `scroll` is null.

**The ring.** It is a `position: fixed; pointer-events: none; z-index: 2147483647` element in a
closed shadow root (the host carries `data-vwb-ring` so UI tests can find it). It is a 3 px
white outline with a dark outer shadow, so it shows on light and dark pages, and its corners
are rounded to the element's `border-radius`. It animates position and size over about 120 ms.
A modal `<dialog>` lives in the browser's top layer, above any z-index, so while the scope is a
`dialog:modal` the ring host is appended inside that dialog. The ring repositions on `scroll`
(captured on `document`, passive) and `resize`, and runs a short `requestAnimationFrame` loop
after each focus, to follow smooth scrolling and transitions. Text fields (`input` other than
buttons, checkboxes and radios, plus `textarea` and `contenteditable`) are highlighted but not
`focus()`ed: on some WebView versions focusing one programmatically opens the keyboard. OK taps
them, which focuses them and opens the keyboard as intended.

### Decisions in Kotlin (pure, `browser/spatial/`)

- **`SpatialSnapshot.parse(json)`** reads the query answer into data classes (`Rect` in CSS px,
  viewport size, scope, current, candidates, scroll point). Anything malformed gives `null`, the
  same tolerance as `ScrollTarget.parse`.
- **`SpatialNavigator.decide(snapshot, direction, anchor)`** returns a `SpatialDecision`:
  - **No current element** (first press, new page, element gone): `Show(index)` for the candidate
    nearest to `anchor`: the distance from the anchor point to the rect (0 if inside), ties going
    to the top-most and then the left-most. With no candidates it returns `Scroll` if the
    snapshot has a scroll point, else `Stay`. The first press only shows the ring and never
    moves or clicks, like OK on a hidden pointer today (DECISION NEEDED 4).
  - **With a current element**, the W3C CSS Spatial Navigation rules (css-nav-1 §8):
    1. *Insiders first*: candidates overlapping the current element that extend past it in the
       direction (for Down, `candidate.top > current.top`). If any exist, pick the one whose
       leading edge is closest.
    2. Otherwise *candidates beyond the edge* (for Down, `candidate.top >= current.bottom`, with
       about 1 px of tolerance), scored by
       `distance = euclidean + displacement − alignment − sqrt(overlapArea)`. Here `euclidean` is
       between the closest points of the two rects. `displacement` is (orthogonal gap +
       orthogonal bias) × orthogonal weight, where the bias is half the current element's height
       for Left/Right or half its width for Up/Down, and the weight is 30 for Left/Right or 2 for
       Up/Down. `alignment` is 5 × projected overlap ÷ the current element's height (Left/Right)
       or width (Up/Down). Lowest score wins, and ties go to document order (lower index).
    3. The winner gives `Move(index, reveal)`, where `reveal` is true if the rect isn't fully
       inside the viewport inset by `SPATIAL_REVEAL_MARGIN_FRACTION`.
    4. No candidate in the direction gives `Scroll(fx, fy)` if the snapshot has a scroll point,
       else `Stay`.
  - Candidates are limited to the visible ones (the spec's default `visibleOnly`), so an item far
    below a long article is never jumped to. The page scrolls a step instead, and the next press
    finds it.
- **`SpatialNavigator.activationPoint(currentRect, viewport)`** returns the centre of the visible
  part as fractions, or null if less than a few px of it is on screen. Null means OK acts as
  "show the ring" instead of tapping.
- **`SpatialStepQueue`** keeps at most one step in flight and at most one waiting, with the
  newest direction replacing the waiting one. Repeats are throttled to
  `SPATIAL_REPEAT_INTERVAL_MS`, and a step whose script doesn't answer within
  `SPATIAL_SCRIPT_TIMEOUT_MS` is dropped. Holding an arrow therefore moves at a steady pace and
  stops when released, instead of piling up queued moves on a busy page.

### Android glue: `SpatialNavDriver` (`browser/spatial/`)

One per `InputSession`. It owns the WebView reference, the `InputInjector`, the `PageScripts`,
the coroutine scope, the step queue and the **anchor** (the last ring centre, else the pointer
position when D-pad mode was entered, else the top-left of the viewport). Fractions are turned
into view pixels with `webView.width/height`, the same as scroll mode.

- `move(direction, isRepeat)`: query, then decide. `Move` and `Show` call `spatialFocus`.
  `Scroll` calls `injector.scroll` at the point by `ScrollPhysics.tapStepPx(viewport)` (one
  third of a screen, the same step as a scroll-mode tap, trusted and chaining like a real
  wheel). `Stay` does nothing.
- `activate()`: `spatialCurrent(flash = true)`, then `activationPoint`. With a point it calls
  `injector.click(x, y)`, a native, trusted tap with user activation, so play-with-sound,
  full screen, the keyboard on text fields and `select` pop-ups all work. Without a point it
  does the same as `move` with no current element (show the ring).
- `currentCentre(callback)`: used when hold OK switches to the pointer.
- `setAnchor(fraction)` and `clear()`.

### Input controller (pure)

`InputMode.DPad` now consumes arrows and OK:
- Arrow DOWN (and repeats of a DOWN it saw) emits `SpatialMove(direction, isRepeat)`, consumed.
  It keeps its own held set and never emits `DirectionsChanged` (no frame loop, no pointer
  hover). Arrow UP is consumed with no command.
- OK DOWN arms the long-press timer, as in Pointer mode. A short press emits `SpatialActivate`
  on UP. A long press, from `onTick` or decided by the UP's timestamp, switches the base mode
  to Pointer and emits `PointerModeChosen` and then `ModeChanged(Pointer)`. The rest of that OK
  (repeats, UP) is swallowed in Pointer mode by the existing "UP without DOWN" rule, so a long
  hold never also enters scroll mode.
- Media keys, full screen (enter, and exit back to the base mode) and `setDPadMode` are
  unchanged. Hold OK in **Pointer** mode is still scroll mode.

`InputSession.apply` routes the new commands to the driver. On `PointerModeChosen` it asks the
driver for the ring centre, puts the pointer there (`state.position`), clears the ring and calls
`onNavigationModeChange(Pointer)` so the site remembers it. On `ModeChanged(DPad)` it sets the
driver's anchor to the pointer position, and the pointer hides as today. Turning D-pad off from
the menu clears the ring.

### Per-site mode

- `data/NavigationMode.kt`: `enum class NavigationMode { Pointer, DPad }` with
  `fromStored(String?)` (unknown or null gives null) and
  `effective(siteMode: NavigationMode?, defaultDPad: Boolean)`.
- Room: `Site.navigationMode: String?` (null = follow the default). It is stored as text, with
  the mapping done in Kotlin like `ThemeMode`, so an unknown value can never crash. The database
  goes to **version 2** with `@AutoMigration(from = 1, to = 2)`: adding a nullable column is
  something Room's auto-migration handles, checked against the committed `1.json`. `2.json` is
  generated and committed.
- `SiteDao.updateNavigationMode(id, mode)` and `SitesRepository.setNavigationMode(id, mode)`.
- `BrowserViewModel.setSiteNavigationMode(siteId, mode)`. `AppRoot` computes the effective mode
  for the Browser route from the site row and `settings.dpadMode`, and passes it to
  `BrowserScreen` together with `onNavigationModeChange`.
- The menu row "D-pad mode" reads and writes the **site's** mode. Hold OK writes the site's mode
  too. Onboarding and the Settings row keep writing the global `dpad_mode`, which is now "the
  mode for sites you haven't switched" (DECISION NEEDED 2).
- Order of events on hold OK: the controller switches at once, the ViewModel writes the row, the
  Flow emits, and `RemoteInputLayer`'s `LaunchedEffect(dpadMode)` sees the same value. Since
  `setDPadMode` is a no-op when nothing changed, there's no flicker.

## Steps

Each step ends with `./gradlew assembleDebug lint test` passing. The app runs after every step.

### 1. Per-site navigation mode in the database

Files:
- add `data/NavigationMode.kt` (enum, `fromStored`, `effective`, KDoc).
- change `data/sites/Site.kt`: `val navigationMode: String? = null` plus KDoc ("null = the
  default from Settings").
- change `data/sites/AppDatabase.kt`: `version = 2`,
  `autoMigrations = [AutoMigration(from = 1, to = 2)]`, and KDoc on what an auto-migration is.
- change `data/sites/SiteDao.kt`: `updateNavigationMode(id: Long, mode: String?)`.
- change `data/sites/SitesRepository.kt`: `setNavigationMode(id, mode: NavigationMode)`.
- change `src/test/.../data/sites/Fakes.kt`: implement the new DAO method.
- commit the generated `app/schemas/.../2.json`.
- `gradle/libs.versions.toml` and `app/build.gradle.kts`: `androidTestImplementation` of
  `androidx.room3:room3-testing` (same `room3` version ref; test-only). If the Room Gradle
  plugin doesn't already expose the schemas to instrumented tests, add the schema directory to
  the `androidTest` assets, with a comment explaining why.

Check:
- add `src/test/.../data/NavigationModeTest.kt`: `fromStored` ("Pointer", "DPad", null,
  "garbage"); `effective` for all four combinations of site mode (null/Pointer/DPad) × default.
- extend `SitesRepositoryTest`: `setNavigationMode` writes `"DPad"` and then `"Pointer"`, and
  other columns are untouched.
- extend `src/androidTest/.../data/sites/SiteDaoTest.kt`: `updateNavigationMode` round trip.
- add `src/androidTest/.../data/sites/AppDatabaseMigrationTest.kt` (`MigrationTestHelper`, file
  database, `AndroidSQLiteDriver`): create v1 with one row, migrate to 2, and check the row is
  intact with `navigationMode` null.

### 2. Per-site mode wired through the ViewModel and UI (behaviour still M7 pass-through)

Files:
- change `ui/BrowserViewModel.kt`: `setSiteNavigationMode(siteId, mode)`.
- change `ui/AppRoot.kt`: in the Browser entry, compute
  `NavigationMode.effective(site?.navigationMode?.let(NavigationMode::fromStored), state.settings.dpadMode)`
  and pass `navigationMode` and `onNavigationModeChange = { viewModel.setSiteNavigationMode(route.siteId, it) }`.
- change `ui/BrowserScreen.kt`: new params `navigationMode` and `onNavigationModeChange`.
  `RemoteInputLayer` gets `dpadMode = navigationMode == DPad` instead of
  `browserSettings.dpadMode`. `AppMenu` gets the effective mode and the callback.
- change `ui/menu/AppMenu.kt`: the D-pad row takes `dpadMode: Boolean` and
  `onDPadMode: (Boolean) -> Unit` instead of `settings.dpadMode` and `actions.onDPadMode`.
- change `ui/settings/SettingsScreen.kt`: the D-pad row uses new strings `settings_dpad_default`
  and `settings_dpad_default_summary` ("D-pad by default" / "For sites you haven't switched. Hold
  OK on a site to switch to the pointer"). Same action and same `dpad_mode` key.
- change `res/values/strings.xml`: `menu_dpad_mode_summary` → "For this site: arrows jump
  between links and buttons. Hold OK for the pointer". `onboarding_mode_dpad_summary` → "The
  arrows jump between links and buttons, OK opens. Hold OK for the pointer". Add the two
  Settings strings.

Check:
- extend `BrowserViewModelTest`: `setSiteNavigationMode` writes only that site's row, and the
  global `dpadMode` is unchanged. `chooseNavigationMode` (onboarding) still writes the global
  setting. A site without a mode resolves through `effective` (covered by step 1).
- existing UI tests still pass. M7 test 6 still passes at this point, because the menu toggle
  now sets the site's mode and that still means pass-through until step 7.

### 3. Pure spatial model and navigator

Files (no `android.*` imports):
- add `browser/spatial/SpatialSnapshot.kt`: `data class SpatialRect(l, t, r, b)` with helpers
  (`width`, `height`, `centre`, `visiblePart(vw, vh)`, `overlapArea`), `SpatialSnapshot(vw, vh,
  scope, current, candidates, scroll)`, `Scope { Page, Modal }`, `ScrollPoint(fx, fy)` and
  `companion fun parse(json: String?): SpatialSnapshot?` using `org.json`. Reject non-finite
  numbers, inverted rects and missing `vw`/`vh`.
- add `browser/spatial/SpatialNavigator.kt`: `sealed interface SpatialDecision { Show(i),
  Move(i, reveal), Scroll(point), Stay }`, `decide(snapshot, direction, anchorFraction)` and
  `activationPoint(rect, vw, vh)`, as in the approach. Put the spec constants in a private
  object with a KDoc link to css-nav-1 §8.4.
- add to `input/InputTuning.kt`: `SPATIAL_REVEAL_MARGIN_FRACTION = 0.1f`,
  `SPATIAL_MIN_VISIBLE_PX = 4f`, and (used in steps 4 and 6) `SPATIAL_REPEAT_INTERVAL_MS = 90L`
  and `SPATIAL_SCRIPT_TIMEOUT_MS = 400L`, each with a one-line why.

Check:
- add `src/test/.../browser/spatial/SpatialSnapshotTest.kt`: a full valid answer; `"null"`;
  blank; missing `candidates`; NaN in a rect; an unknown scope; `scroll: null`.
- add `src/test/.../browser/spatial/SpatialNavigatorTest.kt`, using a small rect builder:
  - 3×3 grid: from the centre, each direction picks the adjacent item, and from a corner the
    outward directions give `Stay` (no scroll point) or `Scroll` (with one);
  - Down prefers the item directly below over a nearer item diagonally down-right (alignment);
  - Right in a row of unevenly tall items picks the vertically overlapping one;
  - insiders: a small button inside a large card, Down from the card's top part;
  - ties broken by index;
  - no current: `Show` of the item nearest the anchor (anchor inside an item gives that item;
    anchor in empty space gives the closest one, top-left on equal distance);
  - no current and no candidates: `Scroll` or `Stay`;
  - `reveal` true for an item cut off at the bottom edge or inside the margin, false for one
    well inside;
  - `activationPoint`: fully visible gives the centre, partly visible gives the centre of the
    visible part, off-screen gives null.

### 4. Step queue

Files:
- add `browser/spatial/SpatialStepQueue.kt` (pure; caller passes `nowMs`): `offer(direction,
  isRepeat, nowMs): Direction?` (returns a direction to start now, or null if queued or
  throttled), `onStepFinished(nowMs): Direction?` (the queued one, if any), and
  `onTimeout(stepId)`. One step in flight, at most one queued (the latest wins), repeats closer
  than `SPATIAL_REPEAT_INTERVAL_MS` to the last start are dropped, and first presses are never
  throttled.

Check: `src/test/.../browser/spatial/SpatialStepQueueTest.kt`: idle offer starts at once; offer
while in flight queues; a second offer replaces the queued one; finish starts the queued one;
fast repeats are dropped and slow ones accepted; a timed-out step frees the queue; a stale
finish for an old step id is ignored.

### 5. The page script and its PageScripts entries

Files:
- add `assets/js/spatial-nav.js` with the four entry functions, as described in the approach.
  It starts with a header comment like `scroll-locator.js`: inputs and outputs, why rects are
  CSS px and the scroll point is fractions, and why it never clicks by itself (native taps are
  trusted). Each block (detection, scope, scroll point, ring, state) gets a short comment saying
  why it exists. ES5-style `var` and functions, like the other scripts.
- if `canScroll` is shared, move it from `scroll-locator.js` to `modals.js` (and rename the
  `modals.js` header to "shared helpers"). Otherwise duplicate it with a comment pointing to the
  original.
- change `browser/PageScripts.kt`: `spatialQuery(direction: Direction)`,
  `spatialFocus(index: Int, reveal: Boolean)`, `spatialCurrent(flash: Boolean)` and
  `spatialClear()`, all through `wrap(modals, spatialNav, entry, args)`. `dir` is sent as
  `"up"|"down"|"left"|"right"`, and `marginFraction` comes from `InputTuning`.

Check:
- extend `PageScriptsTest`: each entry name is in the output; the args JSON is
  `{"dir":"down"}`, `{"i":3,"reveal":true,"marginFraction":0.1}` and `{"flash":true}`; the
  modals helpers come before the entry script.
- Behaviour is covered by the UI tests in step 8. Nothing calls these scripts yet, so the app
  behaves as after step 2.

### 6. SpatialNavDriver (glue, not yet called)

Files:
- add `browser/spatial/SpatialNavDriver.kt`: constructor `(webView, injector, scripts, scope,
  clock = SystemClock::uptimeMillis)`. Methods `move(direction, isRepeat)`, `activate()`,
  `currentCentre(callback: (fx: Float, fy: Float)?)`, `setAnchor(fx, fy)`, `clear()` and
  `release()`, with behaviour as in the approach. Each evaluate carries a step id. A timeout
  coroutine (`SPATIAL_SCRIPT_TIMEOUT_MS`) frees the queue, and a late answer for an old id is
  ignored, the same pattern as `startScrollGesture` in `RemoteInputLayer`. Debug-only `Log.d`
  under tag `VWB-Spatial` (decision and candidate count), behind `BuildConfig.DEBUG` like the
  scroll log.
- KDoc: why decisions are in Kotlin and DOM work in JS; why taps and scrolls are native.

Check: build and lint. Logic is in the pure classes from steps 3 and 4, and the wiring is
exercised by the UI tests.

### 7. Controller and input layer: D-pad mode uses spatial navigation

Files:
- change `input/RemoteInputController.kt`:
  - new commands `SpatialMove(direction, isRepeat)`, `SpatialActivate` and `PointerModeChosen`,
    with KDoc. `ModeChanged`'s KDoc now mentions the hold-OK switch.
  - `DPad` key handling as in the approach: a private `dpadHeld` set, OK long-press arming, a
    `onTick` branch for `mode == DPad`, and the UP-timestamp rule mirrored from
    `pointerKeyUp`. `switchToPointerByHold()` sets `baseMode = Pointer` and returns
    `switchMode(Pointer) + PointerModeChosen + ModeChanged(Pointer)`.
  - `reset()` also clears `dpadHeld`.
  - rewrite the `InputMode.DPad` KDoc: arrows jump between items, OK taps, hold OK switches to
    the pointer, media keys as in Pointer.
- change `ui/RemoteInputLayer.kt`:
  - new param `onNavigationModeChange: (NavigationMode) -> Unit` (through `rememberUpdatedState`).
  - `InputSession` creates a `SpatialNavDriver` and releases it in `onDispose`, next to
    `injector.release()`.
  - `apply` handles `SpatialMove` → `driver.move`, `SpatialActivate` → `driver.activate`, and
    `PointerModeChosen` → `driver.currentCentre { place pointer; reveal }`, then `driver.clear()`
    and `onNavigationModeChange(Pointer)`. On `ModeChanged(DPad)` it calls
    `driver.setAnchor(pointer position as fractions)`. When `setDPadMode(false)` comes from
    outside (the menu), it calls `driver.clear()`.
  - update the class KDoc (D-pad mode now drives spatial navigation).
- change `ui/BrowserScreen.kt`: pass `onNavigationModeChange` to `RemoteInputLayer`.
- update the KDoc in `input/KeyRouter.kt` if it mentions D-pad pass-through.

Check: rewrite the D-pad part of `RemoteInputControllerTest`:
- arrow DOWN gives `SpatialMove(dir, false)`, consumed; a repeat gives `SpatialMove(dir, true)`;
  a repeat for an unseen DOWN is consumed with no command; UP is consumed with no command;
  `nextDeadlineMs` is null while only arrows are held;
- short OK gives `SpatialActivate` on UP, nothing on DOWN;
- OK held past `LONG_PRESS_MS` (tick) gives `[PointerModeChosen, ModeChanged(Pointer)]` and the
  mode is Pointer. Further OK repeats and the UP produce no `Click` and no scroll mode. Holding
  for twice the long-press time still gives exactly one switch;
- OK UP arriving late, with a long timestamp and no tick yet, switches the same way;
- after the switch, `exitFullscreen` from a later full screen returns to Pointer (base mode
  changed);
- media keys in D-pad mode are unchanged; full screen from D-pad works and returns to D-pad;
- `setDPadMode(true)` from Pointer while OK is held doesn't leave a stale long press;
- existing Pointer, Scroll and full-screen tests are unchanged.

### 8. UI tests and fixtures

Files (tester, with the coder adding the harness helper if needed):
- add fixtures in `app/src/androidTest/assets/fixtures/`:
  - `spatial-grid.html`: a 3×3 CSS grid of buttons `b1`–`b9`; a `div#c1` with `cursor: pointer`
    and an onclick; a `display: none` button; a disabled button; a button fully covered by an
    overlay `div`; a text `input#q`. Every click handler pushes `{id, trusted: e.isTrusted}`
    into `window.__clicks`, and `keydown` pushes `e.key` into `window.__keys`.
  - `spatial-modal.html`: page buttons `p1`–`p3` and a `<dialog>` opened with `showModal()` on
    load, containing `m1` and `m2`.
  - `spatial-scroll.html`: button `t1` at the top, a spacer about 3 viewports tall, button `t2`
    at the bottom.
- change `BrowserTestHarness.kt`: `holdRemote(code, until: () -> Boolean)` dispatches DOWN
  through `activity.dispatchKeyEvent` with the remote device id, `waitUntil(until)` (the app's
  own timer fires while held), then UP. Also `activeId()` = `evalJs("document.activeElement &&
  document.activeElement.id")`.
- add `SpatialNavigationTest.kt` (cases below).
- change `MenuAndSettingsTest` test 6: D-pad on means `pressRemote(DOWN)` focuses a grid button
  and `window.__keys` stays empty (arrows no longer reach the page); D-pad off means Down
  doesn't change `document.activeElement`.

Check: `connectedDebugAndroidTest` on TV_API_31 (tester).

### 9. Docs and cleanup

Files:
- `docs/TESTING.md`: add the Milestone 9 section below. Mark superseded cases with a short note:
  7.24 and 7.25 (D-pad no longer passes keys to the site, see 9.1–9.3), 7.29 and 7.30 (the menu
  toggle is per site now, see 9.5–9.7), and 8.7 "in D-pad mode (no pointer)" (now with the ring,
  see 9.8).
- `README.md`: controls table: "D-pad mode: arrows jump between links and buttons, OK taps, hold
  OK switches to the pointer; remembered per site". Short "D-pad navigation" paragraph.
- KDoc sweep: `grep -rn "own TV navigation\|go to the page unchanged\|Milestone 9" app/src`
  returns nothing stale.

Check: `assembleDebug lint test` passes and the grep is clean.

## Tests to write (tester)

Unit tests (JVM, `src/test`): `NavigationModeTest`, `SpatialSnapshotTest`,
`SpatialNavigatorTest`, `SpatialStepQueueTest`, plus additions to `SitesRepositoryTest`,
`BrowserViewModelTest`, `PageScriptsTest` and `RemoteInputControllerTest` (D-pad section
rewritten).

Instrumented (`src/androidTest`, TV_API_31, local fixtures only): `AppDatabaseMigrationTest`,
the `SiteDaoTest` addition, `SpatialNavigationTest` and the updated `MenuAndSettingsTest` test 6.

Harness notes:
- Spatial navigation runs through `KeyRouter`, so arrows and OK must use `pressRemote` /
  `holdRemote` (direct `dispatchKeyEvent` with a real device id), like M7 test 6 and M8 move
  mode.
- Steps are asynchronous (`evaluateJavascript`), so every assertion goes through `waitUntil`.
- Put a site in D-pad mode either by seeding `navigationMode = "DPad"` on the site row before
  launch, or through the menu toggle (case 5 covers the menu).

Cases (`SpatialNavigationTest`):
1. **First press shows, then moves.** D-pad site, `spatial-grid`: `pressRemote(DOWN)` gives
   `activeId() == "b1"` (nearest to the top-left anchor) and the ring host
   (`[data-vwb-ring]`) exists. `__clicks` is empty. RIGHT gives `b2`, DOWN gives `b5`, LEFT gives
   `b4`, UP gives `b1`.
2. **Detection.** Evaluate `PageScripts(targetContext.assets).spatialQuery(Down)` in the page
   and parse it with `SpatialSnapshot.parse`: 10 candidates plus `input#q` (b1–b9, c1, q). The
   hidden, disabled and covered buttons are absent.
3. **OK is a trusted tap.** On `b5`, `pressRemote(CENTER)` gives `__clicks == [{id:"b5",
   trusted:true}]`. Navigating to `c1` and pressing OK gives a trusted click on `c1`.
4. **Hold OK switches to the pointer.** On `b5`, `holdRemote(CENTER) { site row mode == "Pointer" }`.
   Then the ring host is gone, `__clicks` is still empty, and a following `pressRemote(DOWN)`
   leaves `activeId()` unchanged (the pointer moves instead).
5. **Remembered per site.** `launchHome(A about:blank, B about:blank#b)`. Open A, menu → D-pad
   mode on: A's row is `"DPad"`, B's is null, and global `dpadMode` is still false. Back to Home,
   open B, load `spatial-grid`, DOWN gives `activeId() == ""` (Pointer). Back to Home, open A,
   load `spatial-grid`, DOWN gives `b1`.
6. **Default for unswitched sites.** Global `dpadMode = true`, site row null:
   `spatial-grid`, DOWN gives `b1`.
7. **Modal focus trap.** `spatial-modal`: DOWN gives `m1`. Pressing RIGHT, DOWN, LEFT and UP
   several times keeps `activeId()` in `{m1, m2}`, and the ring host is a descendant of the
   `dialog`.
8. **Scroll when no candidate.** `spatial-scroll`: DOWN gives `t1`. DOWN again gives
   `scrollY > 0` and `activeId()` still `t1`. Repeat DOWN until `activeId() == "t2"` (bounded
   loop, at most 15 presses). At the bottom, DOWN leaves `scrollY` and `activeId()` unchanged.
9. **Keys no longer reach the page in D-pad mode.** On `spatial-grid`, after a few arrows,
   `__keys` is `[]`.
10. **Migration path.** Covered by `AppDatabaseMigrationTest`. No UI case.

## docs/TESTING.md: Milestone 9 section to add

Notes: use the physical remote. Good test pages: a news or video site with many links and
thumbnails, a site with a cookie/consent popup, a long article, a page with an embedded
(iframe) video player, and a search box. Cases covered by UI tests are marked (UI). Still run
them once on the TV for feel.

### Switching modes

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.1 | Open a site in Pointer mode. Menu → D-pad mode on, close the menu, press Down. (UI) | The pointer disappears. A ring highlights the link or button nearest to where the pointer was. Nothing is clicked. |
| 9.2 | Press the arrows around the page. (UI) | The ring jumps to the nearest item in that direction and slides smoothly. On grids and lists it moves row by row and column by column, never diagonally across the page. |
| 9.3 | Hold OK about a second on a highlighted item. (UI) | Pointer mode: the pointer appears at the centre of that item, the ring disappears, nothing is clicked. Holding longer doesn't start scroll mode. |
| 9.4 | Now in Pointer mode, hold OK. | Scroll mode, as in 6.x. Pointer behaviour is unchanged. |
| 9.5 | Switch site A to D-pad. Go Home, open site B (never switched). Then open A again. (UI) | B opens with the pointer. A opens in D-pad mode. |
| 9.6 | Force-stop and relaunch, open A. | Still D-pad mode. |
| 9.7 | Settings → "D-pad by default" on. Add a new site and open it. (UI) | The new site opens in D-pad mode. A and B keep the modes you chose for them. |
| 9.8 | `pm clear`, choose D-pad in onboarding, add a site. | The site opens in D-pad mode. The first arrow press shows the ring. |

### Moving and scrolling

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.9 | On a page with a long grid or list of thumbnails, press Down repeatedly. (UI) | The ring moves item by item. The page scrolls to keep it visible, with some space below it (it doesn't sit on the screen edge). |
| 9.10 | Hold Down. | The ring keeps stepping at a steady pace and stops as soon as you let go. It doesn't run on afterwards or skip items. |
| 9.11 | Move along a horizontal row or carousel with Left/Right. | The ring moves along the visible items. The carousel's own arrow buttons can be highlighted and pressed. Items hidden by the carousel are skipped. |
| 9.12 | On a long article, move past the last link into plain text with Down. (UI) | The page scrolls about a third of the screen per press. When the next link comes into view, the ring jumps to it. |
| 9.13 | At the very bottom or top of a page with nothing further, press Down or Up. (UI) | Nothing happens. The ring stays, no error. |
| 9.14 | From the first item of the content, press Up a few times. | The ring reaches the site's header and menu links. |
| 9.15 | On a page whose layout changes while you look (lazy loading, a banner appearing). | The ring follows its item. If the item disappears, the next arrow press starts again from nearby. |
| 9.16 | Open a link, so a new page loads. | No ring until you press an arrow. Then it shows near where it last was. |

### OK

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.17 | Highlight a link and press OK. (UI) | It opens, exactly as a tap would. A short pulse on the ring shows the press. |
| 9.18 | Highlight an inline video's play button (or the video) and press OK. | It plays, with sound. |
| 9.19 | Highlight a search field and press OK. | The on-screen keyboard opens. Type, then close it with Done or Back. The arrows move the ring again (out of the field). |
| 9.20 | Highlight a dropdown (`select`) and press OK. | The list opens. Pick an item with the arrows and OK. |
| 9.21 | Scroll the highlighted item off screen (9.12), press OK. | Nothing is clicked. The ring reappears on a visible item. |
| 9.22 | Highlight an embedded player from another site (iframe) and press OK. | The player gets a tap in its centre (usually starts playing). Its inner buttons need the pointer (hold OK). |

### Popups

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.23 | Open a site that shows a cookie or consent popup, press arrows. (UI) | The ring stays inside the popup. Its buttons can be reached, and OK on "Accept" closes it. |
| 9.24 | A popup with a long scrollable text: press Down past its last visible button. | The popup's text scrolls, not the page behind it. |
| 9.25 | With a popup open, press Back. | The popup closes (6.18). The next arrow continues on the page near where the ring was. |
| 9.26 | Click a link to another site so the "wants to open" dialog shows (5.8). | The dialog has focus and the ring doesn't move. Answer it, and the arrows move the ring again. |

### With other features

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.27 | Start a video full screen from D-pad mode. | OK = play/pause, Left/Right = seek, Up = pointer over the video (4.6–4.14). Back leaves full screen, and you're in D-pad mode with the ring where it was. |
| 9.28 | Press Play/Pause in D-pad mode on a page with a video. | The video pauses and resumes with the on-screen display (as 7.26). |
| 9.29 | Hold Back in D-pad mode. | The menu opens and the arrows move in the menu. Close it, and the ring is still there and moves again. |
| 9.30 | Zoom 150 % (menu), then navigate and press OK. | The ring lines up with the items, and OK opens the highlighted one. |
| 9.31 | Desktop site on, navigate and press OK. | Same as 9.30. |
| 9.32 | A site with its own TV/keyboard navigation (e.g. a "TV" version of a video site). | Per DECISION NEEDED 1 (recommended: the ring navigates its links and buttons; if that's awkward, hold OK for the pointer). |

## Risks and open questions

1. **DECISION NEEDED: sites with their own keyboard/TV navigation.** M7 D-pad mode passed the
   arrows to the page. M9 consumes them for the ring, so a site's own arrow-key navigation no
   longer sees them.
   - **Recommended: spatial navigation replaces pass-through.** It works on every site, it's
     predictable, and the milestone calls it an upgrade of D-pad mode. We `focus()` the
     highlighted element, so such sites still see focus moving and show their focus styles.
     Pointer mode (hold OK) is the fallback.
   - Option B: a third mode, "Site keys" (the M7 pass-through), selectable per site in the menu.
     More flexible, but one more concept and a menu row that M10's "Switch mode" would need to
     cover.
   - Option C: pass the key to the page first and run spatial navigation only if the page didn't
     call `preventDefault`. It's elegant, but the page's own default action (scrolling) would
     also run, and detecting `preventDefault` reliably needs a key listener whose order relative
     to the page's listeners we can't guarantee. Not recommended.

2. **DECISION NEEDED: what the Settings "D-pad mode" row means now.**
   - **Recommended: it stays, relabelled "D-pad by default"**, and decides the mode for sites you
     haven't switched (it already writes `dpad_mode`, which onboarding also sets). M11 can turn
     it into the "Default navigation mode" choice row.
   - Option B: remove the row until M11. Then only onboarding sets the default, and the user
     can't change it afterwards without replaying onboarding (also M11).

3. **DECISION NEEDED: hold OK and the "Hold OK = scroll mode" Decision.** CLAUDE.md's Decisions
   say "Hold OK = scroll mode". The milestone text says hold OK in D-pad mode switches to
   Pointer.
   - **Recommended: hold OK = scroll mode in Pointer mode, and switch to Pointer in D-pad
     mode** (from Pointer, hold OK again for scroll mode). Please update the Decisions line to
     say so. The planner can't edit CLAUDE.md.
   - Option B: hold OK = scroll mode in both. D-pad mode would then have no remote-only way back
     to the pointer until M10's "Switch mode" menu item.

4. **DECISION NEEDED: when the ring first appears.**
   - **Recommended: on the first arrow or OK press** after a page loads or D-pad mode starts. That
     press only shows the ring (on the item nearest to where the ring or pointer last was) and
     never moves or clicks. It's predictable, it never highlights something on a half-loaded
     page, and it matches "OK on a hidden pointer only shows it".
   - Option B: show the ring automatically when each page finishes loading. One press fewer, but
     pages that keep loading or redirect can make it jump around or land on a consent popup that
     appears a second later.

5. **No hover in D-pad mode** (not a decision unless you want it). The pointer sends native hover
   events, so `:hover` menus and player controls react. D-pad mode doesn't: hover menus would
   pop open as the ring passes, and after a smooth auto-scroll the hover point would be stale.
   Most such menus also open on tap. Player controls appear on the OK tap anyway. If you want
   hover, the driver can hover at the item's centre after each move.
6. **Performance on heavy pages.** The query runs `getComputedStyle` and `elementFromPoint` over
   up to about 4000 elements per press. That should be 10–30 ms on the TV, but very large pages
   could feel sluggish. The step queue keeps holding an arrow from piling up. If needed, the
   coder can make the `cursor: pointer` scan the first thing to cut (semantic elements alone
   cover most sites). The debug log prints timings to tune with.
7. **CSS zoom on old WebViews.** As in M7 risk 1: before Chromium 128, `getBoundingClientRect`
   with root `zoom` may not match the visual position, so the ring and taps could be offset.
   This is the same exposure scroll mode already has. A current Google TV WebView is fine.
8. **Programmatic focus side effects.** Some sites open dropdowns on `focus`, or scroll on focus
   despite `preventScroll`. That's the same as keyboard Tab navigation in a desktop browser.
   Text fields are deliberately not focused (keyboard risk).
9. **Room schema v2.** This is the first real migration. The auto-migration is checked at build
   time against `1.json`, and `AppDatabaseMigrationTest` runs it on the emulator. It adds the
   test-only dependency `room3-testing`.
10. **The menu toggle shows the effective mode.** For a site that never switched, toggling writes
    an explicit mode, so a later change of "D-pad by default" no longer affects that site. That's
    intended ("remembered per site"), and the Settings subtitle says so.
11. **Ring inside other top-layer content** (fullscreen elements, popovers). Full screen is video
    mode, where the ring isn't used. Popover-API menus could draw over the ring. That's cosmetic
    and rare.

## Done when

- [ ] In D-pad mode the arrows move a visible ring between clickable items using the css-nav-1
      rules, the page auto-scrolls to keep it visible, and where there's no item in a direction
      the right container (inner scroller, popup body or page) scrolls by a third of a screen.
- [ ] While a site popup is open the ring stays inside it.
- [ ] OK is a native, trusted tap at the highlighted item. OK with nothing visible highlighted
      only shows the ring.
- [ ] Hold OK in D-pad mode switches to Pointer, with the pointer at the item. Hold OK in Pointer
      is still scroll mode. Media keys, full-screen video control, Back chain and hold-Back menu
      are unchanged.
- [ ] The navigation mode is stored per site (Room v2, auto-migration, `2.json` committed). The
      menu toggle and hold OK write the site's mode, sites without one follow the global
      default, and the onboarding and Settings rows write that default.
- [ ] Injected JS is in `assets/js/spatial-nav.js`, and every decision is in pure Kotlin.
- [ ] Unit tests listed above pass. `AppDatabaseMigrationTest`, `SiteDaoTest`,
      `SpatialNavigationTest` (cases 1–9) and the updated `MenuAndSettingsTest` pass on
      TV_API_31 with local fixtures only.
- [ ] `./gradlew assembleDebug lint test` passes with no new lint warnings.
- [ ] docs/TESTING.md has the Milestone 9 section and the superseded-case notes. README controls
      updated. No stale D-pad pass-through KDoc.
- [ ] No new production dependencies (only test-only `room3-testing`). No signing, secrets or
      release changes.
