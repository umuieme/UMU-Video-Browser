# Milestone 10: Address bar, history, bookmarks

## Goal

You can go anywhere, not only to your saved sites. An address bar takes a web address or a
search, and suggests pages from your history and bookmarks as you type. Every page you visit is
kept in a history list you can open again or clear, and any page can be bookmarked and found
later on a Bookmarks screen. The hold-Back menu gets the usual browser controls: Back, Forward,
Refresh, Home, Address bar, Bookmark page, Bookmarks, History and Switch mode.

## Out of scope

- **Milestone 11:** choosing the search engine (M10 uses one fixed default, see DECISION NEEDED
  5), the Settings rows for clearing history, cookies and cache, the theme row, the default
  navigation mode row, force-dark websites, the ad-blocking toggle, replaying onboarding, theme
  polish and the dead-code sweep. In M10, history is cleared from the History screen only.
- Turning an unsaved page into a saved site ("Add to sites" from the menu or address bar).
  Sites are still added on Home.
- Renaming or editing bookmarks, bookmark folders, import/export, syncing.
- Tabs, incognito/private browsing, or restoring a WebView's back/forward list on reopen.
- Network suggestions from a search engine. Suggestions come only from local history and
  bookmarks.
- Favicons for bookmarks and history rows. They show the coloured letter badge from
  `SiteLabels`, with no network fetch.
- Per-site zoom, desktop UA or allowlist. The allowlist stays global.
- targetSdk stays 35. Back and hold-Back detection in `MainActivity.dispatchKeyEvent` don't
  change. No signing, keystore, secrets or release changes. No new production dependencies.

## Technical approach

### Overview

```
WebView ── doUpdateVisitedHistory / onPageFinished ─▶ PageListener.onUrlChanged ─┐
        └─ WebChromeClient.onReceivedTitle ─────────▶ PageListener.onTitle ──────┤
                                                                                 ▼
                    BrowserScreen ──▶ BrowserViewModel.onPageVisited / onPageTitle
                                         ├─ SitesRepository.rememberPage   (resume, as in M8)
                                         └─ HistoryRepository.recordVisit / updateTitle (Room)

Address bar / History / Bookmarks ──▶ BrowserViewModel.navigateTo(url)
     AddressInput.parse (pure) ─▶ AddressRouter.route (pure) ─▶ one of:
        InPlace(url)        → AppUiState.pendingLoad → BrowserScreen → guard.loadInSite(webView, url)
        SavedSite(id, url)  → back stack [Home, Browser(id, url)]
        Unsaved(url)        → back stack [Home, Browser(null, url)]

typed text ─▶ ViewModel addressQuery (debounced) ─▶ History/Bookmark DAOs (LIKE, limited)
           ─▶ SuggestionRanker.rank (pure) ─▶ AppUiState.addressSuggestions ─▶ AddressBarScreen
```

### Data: two new Room tables (database version 3)

Both tables live in the existing `AppDatabase`. **`AppDatabase` stays in `data/sites/`**: Room
names the schema folder after the class's full name
(`app/schemas/com.umuieme.videowebbrowser.data.sites.AppDatabase/`), so moving the class would
break the auto-migration's lookup of `2.json`.

- **`history`** (`data/history/HistoryEntry.kt`): `id`, `url` (unique index), `title`
  (nullable, it arrives after the URL), `lastVisitedAt` (indexed, for "most recent first"),
  `visitCount`. There's one row per URL, not one per visit (DECISION NEEDED 6). A visit to a URL
  that is already stored bumps `lastVisitedAt` and `visitCount`. After each insert the table is
  pruned to the newest `HISTORY_MAX_ENTRIES = 2000` rows, so it can't grow without limit on a TV
  with little storage.
- **`bookmarks`** (`data/bookmarks/Bookmark.kt`): `id`, `url` (unique index), `title`,
  `createdAt` (indexed). Listed newest first.
- The version goes **2 → 3** with `@AutoMigration(from = 2, to = 3)`. Room's auto-migration can
  create new tables by itself, and it checks this at build time against the committed `2.json`.
  `3.json` is generated and committed.
- **Migration test** without `MigrationTestHelper` (the kotlinx-serialization clash noted in
  `AppDatabaseMigrationTest`): the same approach as today. Build a version-2 file by hand from the
  statements in `2.json` (sites table with `navigationMode`, unique index, `room_master_table`
  with the identity hash from `2.json`, `PRAGMA user_version = 2`). Then open it with the real
  `AppDatabase`. Room runs 2 → 3 and validates the result against the v3 schema. A second test
  starts from the existing v1 builder and checks the chained 1 → 2 → 3 path.
- **DAOs.** `HistoryDao`: `get(url)`, `insert`, `update`, `updateTitle(url, title)`,
  `observeRecent(limit): Flow<List<HistoryEntry>>`, `search(pattern, limit)` (`url LIKE :p ESCAPE
  '\' OR title LIKE :p`, newest first), `delete(id)`, `clear()`, `prune(keep)` and a
  `@Transaction upsertVisit(url, title, now)`. `BookmarkDao`: `observeAll()`, `insert` (`IGNORE`
  on a duplicate URL), `deleteByUrl(url)`, `delete(id)`, `search(pattern, limit)`. LIKE
  wildcards in the user's text (`%`, `_`, `\`) are escaped by a pure `LikePattern.contains(query)`.
- **Repositories** (`HistoryRepository`, `BookmarksRepository`) take the DAO interfaces and a
  clock, like `SitesRepository`, so JVM tests use in-memory fakes.

### What gets recorded in history

`BrowserViewModel.onPageVisited` already receives every main-frame URL change (page finished,
`pushState` included), but only when the page didn't fail (BrowserScreen skips error pages). It
now does two independent things:

1. Resume (unchanged M8 rule, only when the visit belongs to a saved site).
2. History: `HistoryPolicy.shouldRecord(url)` accepts http(s) URLs only, so `about:blank`,
   `data:`, `intent:` and error pages are skipped. Pages on other domains that were allowed once
   *are* recorded, because the user did visit them. The same URL reported twice in a row is
   written once (a `lastRecorded` guard like `lastRemembered`).

Titles: `BrowserWebChromeClient.onReceivedTitle(view, title)` → `PageListener.onTitle(url =
view.url, title)` → `viewModel.onPageTitle(url, title)` → `HistoryRepository.updateTitle`. This
updates the row if it exists and never bumps the visit count. A title that is blank or equals the
URL (WebView reports the URL when a page has no `<title>`) is ignored. `PageState` also keeps the
current `url` and `title` in Compose state, for the menu's Bookmark row.

### Which site does a typed URL belong to? (DECISION NEEDED 1)

A URL opened from the address bar, a suggestion, History or Bookmarks is an **explicit user
choice**, so it is never asked about or blocked by the navigation policy. It is always loaded as a
trusted load. Where it opens is decided by a pure `AddressRouter.route(url, current, sites)`:

1. **In place.** A Browser route is showing and the URL's registrable domain is one of the
   current visit's home domains (the site plus its redirect landings). The current WebView loads
   it with a new `NavigationGuard.loadInSite(webView, url)`. That's a trusted load that **keeps**
   the visit's home domains (unlike `loadSite`, which resets them) and adds a redirect landing as
   home, like `loadSite`. The page's Back history, the WebView and its video state stay, and
   resume keeps working.
2. **Another saved site.** The URL's domain equals a saved site's registrable domain. That site
   opens on this URL: the back stack becomes `[Home, Browser(siteId, url)]` (replacing the current
   visit, so Back from it still lands on Home), and the site is marked as opened. If several saved
   sites share the domain, the one whose start URL is the longest prefix of the target wins, then
   the lowest grid position.
3. **No saved site.** An **unsaved visit**: `[Home, Browser(siteId = null, url)]`. It works like a
   site visit: the policy trusts the URL's domain and its redirect landings, the Back chain is the
   same and ends on Home, and history is recorded. But nothing is saved per site: no resume, no
   favicon, and "Site start page" is hidden. Its navigation mode starts from the global default.
   Switch mode changes it for this visit only (kept in the ViewModel, forgotten when the visit
   ends).

To tell "in place" from the rest, the ViewModel needs the current visit's home domains. It already
gets them with every `onPageVisited` call, and it seeds them with `HomeDomains.initial(siteUrl,
openUrl)` whenever it pushes a Browser route. So the whole decision lives in the ViewModel and is
unit-tested. The in-place load itself needs the WebView, which the ViewModel must never hold. So
it is a one-shot **`pendingLoad: PendingLoad(token, url)`** in `AppUiState.Ready`.
`BrowserScreen` runs `LaunchedEffect(pendingLoad)`, which calls `guard.loadInSite`, then
`viewModel.onPendingLoadHandled(token)`. This is the usual Compose way to turn a ViewModel event
into an action on a View. The token makes sure a recomposition never loads twice.

### Address input: URL or search

Pure `AddressInput.parse(text): Blank | Navigate(url) | Search(url) | Unsupported`:
- blank → `Blank` (the Go key does nothing);
- containing whitespace → `Search`;
- `UrlNormalizer.normalize` succeeds → `Navigate` (so `example.com`, `localhost:8080`,
  `192.168.1.20/x` and `https://…` all work);
- an explicit non-http(s) scheme (`javascript:`, `intent:`, `file:`, `data:`, `about:`, anything
  with `://`) → `Unsupported` (an error line under the field, the existing
  `site_url_error_unsupported_scheme` string). This way the address bar can never be used to run a
  `javascript:` URL;
- anything else (`youtube`, `cats`) → `Search`.

`SearchEngine.DEFAULT` (`data/SearchEngine.kt`) is one fixed template,
`https://www.google.com/search?q=%s`, encoded with `URLEncoder.encode(query, UTF_8)`. Its KDoc
says M11 makes it a setting (DECISION NEEDED 5). A search result page is an unsaved visit on the
search engine's domain, unless the user saved that domain as a site.

### Suggestions

- The ViewModel keeps `addressQuery: MutableStateFlow<String>`. The address bar screen updates it
  on every text change. A `debounce(150 ms)` then `flatMapLatest` queries both DAOs (`search`,
  at most 50 rows each) for non-blank text. For blank text it takes the newest bookmarks plus the
  most recent history. The rows go through **`SuggestionRanker.rank(query, history, bookmarks,
  limit = 8)`** (pure):
  - matching is case-insensitive, on the URL without its scheme and `www.`, and on the title;
  - score order: host starts with the query > a word of the title starts with it > URL contains it
    > title contains it; bookmarks before history at an equal score; then `visitCount`, then
    recency;
  - duplicates by URL are dropped (a bookmarked page that is also in history shows once, as a
    bookmark).
- The address bar's first row is always the **action row** for what Go would do: "Go to
  example.com/x" or "Search for "cats"" (computed with `AddressInput.parse`). The suggestion rows
  follow below it.
- Over a page the field opens prefilled with the current URL, with all of it selected so typing
  replaces it. While the text still equals that prefill, the query counts as blank, so you see
  bookmarks and recent pages rather than "pages matching the current URL".
- The suggestions are in `AppUiState.Ready.addressSuggestions`. They're only computed while the
  address bar is open (`flatMapLatest` on "is the address bar showing"), so browsing never
  queries them.

### Screens and where they live

Over a page, anything that must keep the WebView alive is an **overlay**. Pushing a route would
take `BrowserScreen` out of composition and destroy the page (see the M8 approach). From Home the
same composables are **routes**, exactly like `SettingsScreen` today.

- `AppOverlay` becomes `None, Menu, Settings, AddressBar, Bookmarks, History`.
  `OverlayNavigator`: the menu opens any of them; short Back from any of them returns to the
  **menu, focused on the row that opened it** (generalising today's `cameFromSettings` into
  `returnFocus: AppOverlay?`); hold Back from any of them goes to the menu, like Settings. When a
  navigation succeeds (a URL was opened), the overlay closes completely.
- New routes `AppRoute.AddressBar`, `AppRoute.Bookmarks` and `AppRoute.History`. They're opened
  from new Home header buttons (DECISION NEEDED 4). Back pops them through NavDisplay's handler.
  Hold Back does nothing on them (as on the editor).
- AppRoot draws the overlays above `BrowserScreen`, as it does Settings. BrowserScreen keeps
  drawing the menu. While any overlay is open, the pointer layer and the WebView's focus are
  suspended (`overlay != None` already does this).

**Address bar** (`ui/address/AddressBarScreen.kt`): a full-screen `Surface`. At the top a
`TvTextField` (Uri keyboard, `ImeAction.Go`, test tag `ADDRESS_FIELD`), with a new
`startEditing = true` parameter so the keyboard opens at once (DECISION NEEDED 8) and an
`initialSelectAll` behaviour (a `TextFieldState` created with `TextRange(0, length)`). An error
line goes under it. Below is a `LazyColumn` of `ListItem` rows: the action row, then the
suggestions. Each suggestion shows the letter badge, the title (or the URL if there's no title),
the URL host+path, and a small "Bookmark" label for bookmarks. Down from the field moves into the
list (TvTextField already handles Down). OK on a row opens it. Go submits the text.

**History** (`ui/history/HistoryScreen.kt`): the title "History", a **Clear history** button
(inline confirm "Clear all history?" with **Keep** focused first, the same pattern as the M7
domain removal and the M8 delete), then a `LazyColumn` grouped under day headers ("Today",
"Yesterday", then e.g. "Mon 24 Nov") by a pure `HistoryGrouping.group(entries, now, zone)`. OK
opens an entry. Hold OK opens a small options panel (Open, Remove from history). It's styled like
`SiteOptionsPanel` and uses the `OkReleaseGuard` from Home so the release of the hold isn't taken
as OK. Empty state: "No history yet". The list comes from `observeRecent(HISTORY_MAX_ENTRIES)`,
collected only while History is showing.

**Bookmarks** (`ui/bookmarks/BookmarksScreen.kt`): the title, a list newest first (badge, title,
URL), OK opens, hold OK gives Open / Delete (with inline confirm, Keep focused). Empty state:
"No bookmarks yet. Hold Back on a page and choose Bookmark page."

### The menu (DECISION NEEDED 2 and 3)

The rows, in the order the milestone lists them, then the existing ones:

| Row | Action |
|---|---|
| Back | `webView.goBack()`; **disabled** when `!canGoBack()` |
| Forward | `webView.goForward()`; disabled when `!canGoForward()` |
| Refresh (was "Reload") | as today's Reload (also acts as Retry on an error panel) |
| Home (replaces "All sites") | back to the Home grid |
| Address bar | AddressBar overlay |
| Bookmark page / Remove bookmark | toggles a bookmark for the current URL and title; the label follows the state |
| Bookmarks | Bookmarks overlay |
| History | History overlay |
| Switch to D-pad / Switch to pointer (replaces the D-pad toggle) | flips this visit's mode and closes the menu |
| Site start page | as today; hidden on an unsaved visit |
| Page zoom, Desktop site, Settings | unchanged |

- Back and Forward use the WebView's own history, not the full Back chain. The remote's Back key
  stays the way to close popups first. The menu row is "history back".
- `canGoBack`/`canGoForward` are read when the menu opens (`remember(overlay)`), which is enough
  because the menu closes after Back/Forward.
- `ActionRow` gets an `enabled` parameter (tv-material `ListItem(enabled = …)`; a disabled item
  stays focusable but ignores OK, like the disabled zoom buttons).
- Focus on open: **Refresh**, as M7's Reload was (always enabled, and the most common action).
  Coming back from an overlay, focus is on the row that opened it.
- Bookmark state: `AppUiState.Ready.bookmarks` (the whole list, small) and `pageState.url`. A URL
  is bookmarked if a bookmark has exactly that URL.

### Unsaved visits and the existing code

`AppRoute.Browser(siteId: Long?, openUrl)`. In AppRoot's Browser entry, a null `siteId` means
`siteUrl = openUrl`, navigation mode = `visitNavigationMode ?: default`, and `onPageVisited` still
reports (for history and home domains). `onFavicon` is ignored. `BrowserViewModel.onPageVisited`,
`onFavicon` and `setSiteNavigationMode` take `siteId: Long?` and skip the per-site writes for
null. `AppNavigator` gains `openVisit(stack, siteId?, url)` = `toHome(stack) + Browser(siteId,
url)`.

## Steps

Each step ends with `./gradlew assembleDebug lint test` passing. The app runs after every step.
Steps that rename UI tags also update the instrumented tests that use them, so `androidTest`
keeps compiling.

### 1. Room version 3: history and bookmarks tables

Files:
- add `data/history/HistoryEntry.kt` (`@Entity(tableName = "history")`, unique index on `url`,
  index on `lastVisitedAt`, KDoc per column) and `data/history/HistoryDao.kt` (queries above;
  `upsertVisit` as a `@Transaction` default method: get by URL, then update with count+1 or
  insert with count 1; `prune(keep)` = `DELETE FROM history WHERE id NOT IN (SELECT id FROM
  history ORDER BY lastVisitedAt DESC LIMIT :keep)`).
- add `data/bookmarks/Bookmark.kt` and `data/bookmarks/BookmarkDao.kt`.
- change `data/sites/AppDatabase.kt`: `entities = [Site, HistoryEntry, Bookmark]`, `version = 3`,
  add `AutoMigration(from = 2, to = 3)`, `historyDao()`, `bookmarkDao()`. Update the KDoc
  (version 3 adds two tables, and why the class stays in `data/sites`).
- change `AppContainer.kt`: `historyDao`, `bookmarkDao` getters.
- commit the generated `app/schemas/.../3.json`.
- add to `src/test/.../data/` fakes `FakeHistoryDao` and `FakeBookmarkDao` (mimic the unique URL
  and the ordering).

Check:
- add `src/androidTest/.../data/history/HistoryDaoTest.kt` (in-memory Room like `SiteDaoTest`):
  `upsertVisit` inserts with count 1 and then bumps the count and time; `updateTitle` changes only
  that row; `observeRecent` is newest first; `search` matches the URL and the title, escaped `%`
  and `_` are matched literally; `prune(2)` keeps the two newest; `clear`; `delete`.
- add `src/androidTest/.../data/bookmarks/BookmarkDaoTest.kt`: insert, duplicate ignored,
  `observeAll` newest first, `deleteByUrl`, `search`.
- extend `AppDatabaseMigrationTest`: `createVersion2(rows)` from `2.json` (identity hash
  `15e01a5d4bb6e88d3925f3ce709c91d2`, `user_version = 2`). Test **2 → 3**: site rows intact,
  including `navigationMode`, `history` and `bookmarks` exist and are empty, and an
  `upsertVisit` and a bookmark insert work. Test **1 → 3**: the existing v1 file opens straight
  into v3 with its rows intact. Rename the class KDoc from "1 to 2" to "every migration". Keep
  the existing tests as they are.

### 2. Pure address, routing, ranking and history rules

Files (no `android.*` imports):
- add `data/SearchEngine.kt`: `object SearchEngine { const val DEFAULT_TEMPLATE; fun searchUrl(query, template = DEFAULT_TEMPLATE) }` with KDoc "fixed until M11's search engine setting".
- add `browser/address/AddressInput.kt`: `sealed interface AddressAction { Blank, Navigate(url),
  Search(url, query), Unsupported }` and `parse(text)`, as in the approach.
- add `browser/address/AddressRouter.kt`: `data class CurrentVisit(siteId: Long?, homeDomains:
  Set<String>)`, `sealed interface Destination { InPlace(url), SavedSite(siteId, url), Unsaved(url) }`,
  `route(url, current: CurrentVisit?, sites: List<Site>)`.
- add `data/history/HistoryPolicy.kt`: `shouldRecord(url)`, `usableTitle(title, url): String?`.
- add `data/history/HistoryGrouping.kt`: `sealed interface HistoryRow { Header(day: LocalDate),
  Entry(entry) }`, `group(entries, nowMs, zone: ZoneId): List<HistoryRow>`, and `dayLabelKind(day,
  today)` returning Today / Yesterday / Date. The UI formats Date with the locale.
- add `browser/address/SuggestionRanker.kt`: `data class Suggestion(url, title, isBookmark)` and
  `rank(query, history, bookmarks, limit)`.
- add `data/LikePattern.kt`: `contains(query)` gives `%escaped%` with `\` as the escape character.
- add `HISTORY_MAX_ENTRIES = 2000` and `SUGGESTION_LIMIT = 8` next to the repositories (a
  `data/history/HistoryLimits.kt` or companion constants, coder's choice), each with a one-line why.

Check (unit tests in `src/test`):
- `AddressInputTest`: `example.com` → Navigate `https://example.com`; `http://x.org/a b`
  (whitespace) → Search; `cats` → Search with an encoded query; `cats and dogs` → `q=cats+and+dogs`;
  `c++ & rust` encoded; `localhost:8080` → Navigate; `javascript:alert(1)`, `intent://x`,
  `file:///sdcard`, `about:blank` → Unsupported; blank and whitespace-only → Blank.
- `AddressRouterTest`: domain in the current home domains → InPlace (also for an unsaved visit);
  a subdomain of a saved site → SavedSite; two saved sites on one domain → longest prefix, then
  lowest position; unknown domain → Unsaved; no current visit (from Home) and a saved domain →
  SavedSite, never InPlace.
- `HistoryPolicyTest`: http/https yes; about:blank, data:, intent:, chrome-error, empty → no;
  `usableTitle` blank / equal to the URL / normal.
- `HistoryGroupingTest`: a fixed `ZoneId` and now; today, yesterday, older days in order; an
  entry just after local midnight lands on the right day; empty → empty.
- `SuggestionRankerTest`: host prefix beats title match; bookmark beats history at an equal
  score; dedupe keeps the bookmark; `www.` and the scheme are ignored; blank query gives
  bookmarks then recent history; the limit is respected; case-insensitive.
- `LikePatternTest`: `50%_off\` escaped correctly.

### 3. History and bookmarks repositories

Files:
- add `data/history/HistoryRepository.kt` (`dao`, `clock`): `recent: Flow<List<HistoryEntry>>`,
  `recordVisit(url, title?)` (skips what `HistoryPolicy` rejects, upserts, then prunes),
  `updateTitle(url, title)` (through `usableTitle`), `remove(id)`, `clear()`, `search(query, limit)`
  (through `LikePattern`).
- add `data/bookmarks/BookmarksRepository.kt`: `bookmarks: Flow<List<Bookmark>>`,
  `toggle(url, title): Boolean` (true = now bookmarked; the title falls back to the URL),
  `remove(id)`, `search(query, limit)`.
- change `AppContainer.kt`: `historyRepository`, `bookmarksRepository`.

Check: `HistoryRepositoryTest` (fakes, controlled clock): record twice → count 2, newer time;
non-http ignored; a title update doesn't change the count; a "URL as title" is ignored; pruning at
the limit (use a small limit through a constructor parameter); clear. `BookmarksRepositoryTest`:
toggle on → off → on; title fallback; remove.

### 4. Page titles, the current URL and recording visits

Files:
- change `browser/PageListener.kt`: `fun onTitle(url: String?, title: String) {}` with KDoc.
- change `browser/BrowserWebChromeClient.kt`: `onReceivedTitle` → `listener.onTitle(view.url, title)`.
  Update the class KDoc.
- change `ui/BrowserScreen.kt`: `PageState` gets `url` and `title` (snapshot state, set in
  `onUrlChanged`/`onTitle`). The page listener forwards titles to a new `onPageTitle(url, title)`
  parameter (skipped while `mainFrameError != null`, like visits).
- change `browser/policy/NavigationGuard.kt`: `loadInSite(webView, url)`, a trusted load with
  `TrustedLoad(isHome = true)` that keeps `homeDomains`. KDoc: used for addresses the user opened
  that are on the current visit's domains.
- change `ui/BrowserViewModel.kt`: takes `HistoryRepository` and `BookmarksRepository` (factory
  updated). `onPageVisited` also records history (own `lastRecorded` dedupe), and `onPageTitle`
  updates the title.
- change `ui/AppRoot.kt`: pass `onPageTitle`.

Check: extend `BrowserViewModelTest` (construct with fake history/bookmark DAOs): a visit records a
history row; the same URL twice in a row is recorded once (count 1); `about:blank` isn't recorded;
a title after the visit is stored; a visit on another domain (allowed once) is recorded in history
but **not** saved as the site's resume page.

### 5. Unsaved visits, `navigateTo` and the new overlays and routes (no new screens yet)

Files:
- change `ui/nav/AppRoute.kt`: `Browser(siteId: Long?, openUrl)` with KDoc on unsaved visits; add
  `AddressBar`, `Bookmarks`, `History` (KDoc: from Home; over a page they're overlays).
- change `ui/nav/AppNavigator.kt`: `openVisit(stack, siteId: Long?, url)`.
- change `ui/AppOverlay.kt`: the new values; `OverlayNavigator.onBack` / `onHoldBack` send every
  sub-screen back to `Menu`; `open(overlay)`.
- change `ui/AppUiState.kt`: `bookmarks`, `addressSuggestions`, `history` (empty unless History
  shows), `pendingLoad: PendingLoad?`, `visitNavigationMode: NavigationMode?`, `addressError:
  AddressError?`. Nested `combine` if more than five flows are needed.
- change `ui/BrowserViewModel.kt`:
  - `currentVisit: CurrentVisit?`, seeded on every Browser push with `HomeDomains.initial` and
    updated from `onPageVisited(…, homeDomains)`; cleared when the Browser route is left;
  - `submitAddress(text)`: `AddressInput.parse`. Blank → nothing; Unsupported → `addressError`;
    else `navigateTo(url)`;
  - `navigateTo(url)`: `AddressRouter.route` → InPlace sets `pendingLoad` and closes the overlay;
    SavedSite → `markOpened`, then `setStack(openVisit(…))`; Unsaved → the same with `null`.
    Each resets `lastRemembered`, `lastRecorded` and `visitNavigationMode` where the visit
    changes;
  - `onPendingLoadHandled(token)`; `openOverlayOrRoute(kind)` (overlay over a page, route on Home;
    generalises `openSettings`);
  - `setSiteNavigationMode(siteId: Long?, mode)`: null → `visitNavigationMode`;
  - `onPageVisited`/`onFavicon` accept `siteId: Long?`.
- change `ui/AppRoot.kt`: the Browser entry handles a null `siteId` (see approach) and passes
  `pendingLoad` / `onPendingLoadHandled`. The routes and overlays are placeholders until steps
  7–9 (an empty `Surface` with a Back handler is fine, or wire them in those steps).
- change `ui/BrowserScreen.kt`: `LaunchedEffect(pendingLoad?.token)` → `guard.loadInSite(webView,
  url)` (if the error or renderer-gone panel is showing, clear it first; if there's no WebView,
  bump `creationAttempt`) → `onPendingLoadHandled`. A new `showStartPage: Boolean` parameter
  (false for unsaved visits).

Check:
- `AppNavigatorTest`: `openVisit` from `[Home, Browser(1)]` gives `[Home, Browser(2, url)]`, and
  from `[Home]` gives `[Home, Browser(null, url)]`.
- `OverlayNavigatorTest`: Back and hold Back from AddressBar/Bookmarks/History go to Menu; open
  from the menu.
- `BrowserViewModelTest`: on a site, `navigateTo` a URL on its domain → stack unchanged plus a
  `pendingLoad` with that URL and the overlay closed; handling it clears it; a URL on another
  saved site → `[Home, Browser(other, url)]` and `lastOpenedAt` updated; an unknown domain →
  `[Home, Browser(null, url)]`; from Home → push, never InPlace; `submitAddress("javascript:x")`
  → `addressError`, stack unchanged; `submitAddress("cats")` → an unsaved visit on the search
  URL; on an unsaved visit `onPageVisited` writes no `lastUrl` anywhere and the mode switch
  writes no site row; a new visit forgets the previous visit's mode.

### 6. The new menu

Files:
- change `ui/settings/SettingRows.kt`: `ActionRow(enabled: Boolean = true)`.
- change `ui/menu/AppMenu.kt`: the rows and order from the approach. Parameters: `canGoBack`,
  `canGoForward`, `isBookmarked`, `navigationMode`, `showStartPage`, `returnFocus: AppOverlay?`
  and the callbacks `onBack`(history)/`onForward`/`onRefresh`/`onHome`/`onAddressBar`/
  `onToggleBookmark`/`onBookmarks`/`onHistory`/`onSwitchMode`. Rename the dismiss callback to
  `onDismiss` so it isn't confused with history Back. The D-pad `ToggleRow` is replaced by the
  Switch mode `ActionRow`, which closes the menu. Update the KDoc.
- change `ui/BrowserScreen.kt`: wire the rows (`goBack`/`goForward` then close; Refresh =
  `reloadPage`; Home = `onShowSites`; bookmark = `onToggleBookmark(pageState.url ?: webView.url,
  pageState.title)`). `cameFromSettings` becomes `returnFocus`.
- change `ui/BrowserViewModel.kt`: `toggleBookmark(url, title)`.
- change `res/values/strings.xml`: `menu_back`, `menu_forward`, `menu_refresh` (replaces
  `menu_reload`), `menu_home` (replaces `menu_all_sites`), `menu_address_bar`,
  `menu_bookmark_page`, `menu_remove_bookmark`, `menu_bookmarks`, `menu_history`,
  `menu_switch_to_dpad`, `menu_switch_to_pointer` plus summaries. Remove the now-unused
  `menu_dpad_mode*` strings.
- change `ui/UiTags.kt`: `MENU_BACK`, `MENU_FORWARD`, `MENU_REFRESH` (replaces `MENU_RELOAD`),
  `MENU_HOME` (replaces `MENU_ALL_SITES`), `MENU_ADDRESS_BAR`, `MENU_BOOKMARK`, `MENU_BOOKMARKS`,
  `MENU_HISTORY`, `MENU_SWITCH_MODE` (replaces `MENU_DPAD`).
- update the androidTest references so they compile and keep their meaning: `MenuAndSettingsTest`
  (test 1: Refresh focused, Down → Home… adjust to the new order; tests 6 and 8: the D-pad toggle
  becomes Switch mode, so `assertIsOn` becomes "site row = DPad" and the row label), and
  `SpatialNavigationTest` and `SitesAndHomeTest` (`MENU_ALL_SITES` → `MENU_HOME`).

Check: build, lint and unit tests. The tester runs the updated instrumented tests in step 11. The
pure parts are already tested. `BrowserViewModelTest`: `toggleBookmark` twice → row added, then
removed.

### 7. Address bar screen and suggestions

Files:
- change `ui/components/TvTextField.kt`: `startEditing: Boolean = false` (when true, the
  `editing` state starts true, so focus and the keyboard go to the text field on first
  composition). KDoc on why it's opt-in.
- add `ui/address/AddressBarScreen.kt` (params: `initialText`, `suggestions`, `error`,
  `onQueryChanged`, `onSubmit`, `onOpen(url)`, `onBack`). It has the field, the error line, the
  action row and the suggestion rows. `BackHandler(onBack)` is declared before the field so the
  field's own editing Back wins first. `rememberTextFieldState(initialText, TextRange(0,
  initialText.length))`, and a `snapshotFlow { state.text }` feeds `onQueryChanged` (with the
  prefill counted as blank).
- change `ui/BrowserViewModel.kt`: `addressQuery`, the suggestions flow (debounce, `flatMapLatest`
  on "address bar showing", `SuggestionRanker`), `onAddressQueryChanged`, and clearing
  `addressError` on edit.
- change `ui/AppRoot.kt`: draw the overlay over the Browser entry (`initialText` = the page URL,
  from a `currentUrl` the ViewModel keeps from `onPageVisited`) and the `AddressBar` route (empty
  `initialText`).
- strings `address_*` (field label "Search or type a web address", action rows "Go to %1$s" and
  "Search for “%1$s”", bookmark label); tags `ADDRESS_BAR`, `ADDRESS_FIELD`, `ADDRESS_ACTION`,
  `ADDRESS_ERROR`, `addressSuggestion(index)`.

Check: `BrowserViewModelTest`: with seeded history and bookmarks, `onAddressQueryChanged("cat")`
eventually gives the ranked suggestions (advance past the debounce); a blank query gives
bookmarks and then recent history; with the address bar closed, no DAO search is made (the fake
counts calls). Composable `@Preview`s for the screen.

### 8. History screen

Files:
- add `ui/history/HistoryScreen.kt`: header with the Clear history button and inline confirm,
  grouped list (`HistoryGrouping`), empty state, hold-OK options (Open, Remove) with
  `OkReleaseGuard`. It needs the `KeyRouter` for that guard (passed like Home's).
- change `ui/home/OkReleaseGuard.kt`: move it to `ui/components/` if it's now shared (update the
  imports). No behaviour change.
- change `ui/BrowserViewModel.kt`: `clearHistory()`, `removeHistoryEntry(id)`, and the `history`
  flow collected only while the History overlay or route shows.
- change `ui/AppRoot.kt`: the overlay and the route.
- strings `history_*` (title, clear, confirm "Clear all history?", keep, empty, today, yesterday,
  remove); tags `HISTORY`, `HISTORY_CLEAR`, `HISTORY_CLEAR_CONFIRM`, `HISTORY_KEEP`,
  `HISTORY_EMPTY`, `historyEntry(id)`, `HISTORY_OPTIONS_OPEN`, `HISTORY_OPTIONS_REMOVE`.

Check: `BrowserViewModelTest`: `clearHistory` empties the table; `removeHistoryEntry` removes one;
opening an entry goes through `navigateTo` (covered by step 5). `HistoryGroupingTest` covers the
grouping.

### 9. Bookmarks screen

Files:
- add `ui/bookmarks/BookmarksScreen.kt`: the list, empty state, hold-OK options (Open, Delete with
  confirm, Keep focused).
- change `ui/BrowserViewModel.kt`: `removeBookmark(id)`.
- change `ui/AppRoot.kt`: the overlay and the route.
- strings `bookmarks_*`; tags `BOOKMARKS`, `BOOKMARKS_EMPTY`, `bookmark(id)`,
  `BOOKMARK_OPTIONS_OPEN`, `BOOKMARK_OPTIONS_DELETE`, `BOOKMARK_DELETE_CONFIRM`, `BOOKMARK_KEEP`.

Check: `BrowserViewModelTest`: `removeBookmark` removes the row and the menu's `isBookmarked` for
that URL becomes false.

### 10. Home header: address bar, bookmarks, history

Files:
- change `ui/home/HomeScreen.kt`: the header row becomes the title, then the buttons **Search or
  type address**, **Bookmarks**, **History** and **Settings** (in a `Row`, so Left/Right move
  between them). The hint line is unchanged. New callbacks `onOpenAddressBar`, `onOpenBookmarks`,
  `onOpenHistory`. Initial focus stays on the tiles (M8).
- change `ui/AppRoot.kt`: wire them to `openOverlayOrRoute`.
- tags `HOME_ADDRESS_BAR`, `HOME_BOOKMARKS`, `HOME_HISTORY`; strings.

Check: build. UI tests in step 11.

### 11. UI tests and fixtures

Files (tester, with the coder adding harness helpers if needed):
- add fixtures `app/src/androidTest/assets/fixtures/history-a.html` and `history-b.html`
  (`<title>` = name, a link from a to b, `window.__marker` set on load so a refresh can be
  detected).
- change `BrowserTestHarness.kt`:
  - `viewModel()` = `ViewModelProvider(activity, BrowserViewModel.Factory)[BrowserViewModel::class.java]`
    and `backStack()` from its `uiState`;
  - `historyRepository` and `bookmarksRepository` from the container; `clearAllTables()` already
    covers the new tables;
  - `SeedSite` unchanged; add `seedHistory(url, title, visitedAt)` and `seedBookmark(url, title)`.
- add `AddressBarHistoryBookmarksTest.kt` (cases below).
- run the updated `MenuAndSettingsTest`, `SpatialNavigationTest` and `SitesAndHomeTest`.

Check: `connectedDebugAndroidTest` on TV_API_31 (tester). **No test may type a search**: a search
loads the real search engine. Search is covered by `AddressInputTest` and `BrowserViewModelTest`
(which only checks the route, so nothing is loaded).

### 12. Docs and cleanup

Files:
- `docs/TESTING.md`: add the Milestone 10 section below. Mark superseded cases with a short note:
  7.1 and 7.2 (the menu rows and first focus are now Refresh…, see 10.1–10.2), 7.8 (Reload is now
  Refresh, 10.4), 7.33 (the D-pad row in the menu is now Switch mode, 10.18), 8.22 (menu
  contents), 8.28 (All sites is now Home, 10.5), 9.1, 9.5 and 9.29 ("Menu → D-pad mode on" is now
  "Menu → Switch to D-pad").
- `README.md`: a feature paragraph "Address bar, history and bookmarks"; the controls table
  (hold Back → menu with Back/Forward/Refresh/Home/Address bar/…; Home header buttons); the status
  table row 10.
- KDoc sweep: `grep -rn "All sites\|MENU_ALL_SITES\|MENU_RELOAD\|MENU_DPAD\|menu_dpad_mode\|cameFromSettings\|Milestone 10" app/src`
  returns nothing stale (the string "All sites" stays on the error panels' button,
  `browser_all_sites`, unless DECISION 2 says otherwise).

Check: `assembleDebug lint test` passes and the grep is clean.

## Tests to write (tester)

Unit tests (JVM, `src/test`): `AddressInputTest`, `AddressRouterTest`, `SuggestionRankerTest`,
`HistoryPolicyTest`, `HistoryGroupingTest`, `LikePatternTest`, `HistoryRepositoryTest`,
`BookmarksRepositoryTest`, plus additions to `AppNavigatorTest`, `OverlayNavigatorTest` and
`BrowserViewModelTest`.

Instrumented (`src/androidTest`, TV_API_31, local fixtures only): `HistoryDaoTest`,
`BookmarkDaoTest`, `AppDatabaseMigrationTest` (2 → 3, 1 → 3),
`AddressBarHistoryBookmarksTest`, and the updated `MenuAndSettingsTest`,
`SpatialNavigationTest` and `SitesAndHomeTest`.

Harness notes:
- Site and typed URLs use `https://fixture.test/...` or other `.test` hosts (reserved, never
  resolve, so nothing leaves the device). Pages are shown with `loadFixture` as in M8. A typed
  `.test` URL that is loaded for real ends on the error panel. Assert on the back stack, the
  WebView instance and the database, not on page content.
- "In place" is checked by WebView identity: the `findWebView()` instance before and after is
  the same object, and the stack is unchanged.
- The address field: `performTextReplacement` on `ADDRESS_FIELD`, then `performImeAction()`.
  Suggestion and menu rows: `performSemanticsAction(OnClick)`, or `press()` for focus-order checks.
- Hold OK on list rows: `performSemanticsAction(OnLongClick)` and then the release via
  `pressRemote(CENTER)`, the same as `holdOkOnTile` in `SitesAndHomeTest`.

Cases (`AddressBarHistoryBookmarksTest`):
1. **Menu rows.** On a site (about:blank, no history): open the menu. Refresh is focused; Back
   and Forward exist and are disabled; Site start page is shown. On an unsaved visit (case 6),
   Site start page is absent.
2. **Back and Forward.** `loadFixture(history-a)`, then `history-b`. Menu → Back → title `history-a`;
   menu → Forward → title `history-b`.
3. **Refresh.** On `history-a`, set `window.__marker = 1`; menu → Refresh → the page reloads and
   `window.__marker` is back to its load value.
4. **Home.** Menu → Home → Home grid with the site's tile focused.
5. **Address bar from the menu, in place.** Site `https://fixture.test`, fixture `history-a`
   loaded. Menu → Address bar: `ADDRESS_FIELD` text == the current URL. Replace it with
   `fixture.test/other`, IME action → overlay gone, stack unchanged, same WebView instance, and
   `webView.url` becomes `https://fixture.test/other` (on the error panel is fine).
6. **Another saved site and unsaved.** Sites A `https://a.test` and B `https://b.test`, open A.
   Address bar `b.test/x` → stack `[Home, Browser(B.id, "https://b.test/x")]` and B's
   `lastOpenedAt` updated. Address bar `c.test` → `[Home, Browser(null, "https://c.test")]`; Back
   (error panel, no history) → Home.
7. **Unsupported input.** Address bar `javascript:alert(1)` → `ADDRESS_ERROR` shown, the overlay
   stays, the stack and URL are unchanged.
8. **Back from the overlay returns to the menu.** Menu → Address bar → Back (twice if the keyboard
   is open, via `press(BACK)`) → the menu with `MENU_ADDRESS_BAR` focused, the WebView is the same
   instance and was not reloaded.
9. **Suggestions.** Seed history `https://fixture.test/watch/1` "Cat video" and a bookmark
   `https://fixture.test/b` "Bookmarked cats". Address bar → type `cat` → the action row says
   "Search for “cat”", and below it the bookmark comes first, then the history entry. OK on the
   history row → in place (same site), `webView.url` is that URL.
10. **Recording visits.** Site `https://fixture.test`, `loadFixture(history-a)` → a history row
    `https://fixture.test/history-a.html` with title `history-a`. Loading it again gives count 2.
    (If WebView reports a different URL for `loadDataWithBaseURL` pages here, record it in
    TESTING.md and rely on the ViewModel tests, as in M8 case 10.)
11. **Bookmark page.** On `history-a`, menu → Bookmark page → a DB row with that URL and title,
    and the menu row now reads "Remove bookmark". OK → the row is gone.
12. **Bookmarks screen.** Seed two bookmarks. Menu → Bookmarks → newest first. Hold OK on one →
    Delete → Keep → still there; Delete → Delete → gone. OK on the other → it opens (stack per
    `AddressRouter`).
13. **History screen.** Seed entries today and yesterday (`visitedAt` relative to now) → the
    "Today" and "Yesterday" headers. Hold OK on an entry → Remove → gone. Clear history → Keep →
    unchanged; Clear history → Clear → `HISTORY_EMPTY` shown, table empty.
14. **Switch mode.** On a site in Pointer mode, menu → Switch to D-pad → the menu closes, the site
    row is `"DPad"`, and `pressRemote(DOWN)` on `spatial-grid` focuses `b1`. Menu → Switch to
    pointer → `"Pointer"`.
15. **Home header.** On Home: the Address bar, Bookmarks and History buttons open their routes;
    Back returns to Home each time. Address bar from Home with `fixture.test` (a saved site) →
    `[Home, Browser(site.id, "https://fixture.test")]`.
16. **Migration.** Covered by `AppDatabaseMigrationTest`. No UI case.

## docs/TESTING.md: Milestone 10 section to add

Notes: use the physical remote and real sites. Searching opens Google (fixed until Milestone
11). Cases covered by UI tests are marked (UI). Still run them once on the TV for feel.

### Menu

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.1 | On a site's first page, hold Back. (UI) | The menu shows Back, Forward, Refresh, Home, Address bar, Bookmark page, Bookmarks, History, Switch to D-pad (or pointer), Site start page, Page zoom, Desktop site, Settings. Refresh is highlighted. Back and Forward look disabled and OK on them does nothing. |
| 10.2 | Move through the whole menu with Up/Down. | Focus visits every row, including the disabled ones; the panel scrolls; focus never leaves the panel. |
| 10.3 | Open two links on the site, then menu → Back, then menu → Forward. (UI) | Back shows the previous page; Forward returns. The menu closes each time. |
| 10.4 | Menu → Refresh. (UI) | The page reloads; the menu closes. On an error panel it retries (as 7.9). |
| 10.5 | Menu → Home. (UI) | The Home grid, with the site's tile focused. |
| 10.6 | Play a video inline, open the menu, choose Back. | The previous page shows; the video stops with its page. |

### Address bar

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.7 | On a page, menu → Address bar. (UI) | A full-screen address bar; the keyboard opens at once with the current address selected. Typing replaces it. |
| 10.8 | Type another page of the same site, press Go. (UI) | It opens in the same site; Back (remote) returns to the page you came from. |
| 10.9 | Type the address of another saved site's page, Go. (UI) | That site opens on that page. Back until the start → Home. Reopen that site's tile later: it resumes there. |
| 10.10 | Type an address that isn't one of your sites (e.g. `wikipedia.org`), Go. (UI) | It opens with no "wants to open" question. Links within it work without asking; a link to another site asks (5.8). Back to the start → Home. No new tile appears on Home. |
| 10.11 | Type `cats`, Go. | Google results for "cats" open. Clicking a result asks before leaving (see DECISION 7). |
| 10.12 | Type `javascript:alert(1)`, Go. (UI) | "Only http and https addresses are supported."; nothing opens. |
| 10.13 | Type a few letters of a page you visited or bookmarked. (UI) | Under "Go to …" or "Search for …", up to eight matching pages appear while you type, bookmarks first. |
| 10.14 | Close the keyboard (Back), press Down to a suggestion, OK. (UI) | That page opens. |
| 10.15 | Open the address bar and don't type. | Your bookmarks and recently visited pages are listed. |
| 10.16 | In the address bar, press Back until it closes. (UI) | First Back closes the keyboard; the next returns to the menu with "Address bar" highlighted. The page behind was not reloaded (a playing video keeps its position). |
| 10.17 | Home → "Search or type address", type a site address, Go. (UI) | It opens; Back to the start → Home. |

### Switch mode

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.18 | On a Pointer site, menu → Switch to D-pad. (UI) | The menu closes; the pointer is gone; the first arrow press shows the ring (9.1). Reopen the menu: the row now says "Switch to pointer". |
| 10.19 | Menu → Switch to pointer. (UI) | The pointer appears; the site remembers Pointer next time (9.5). |
| 10.20 | On a page opened from the address bar that isn't a saved site, switch mode, go Home, open it again from History. | The mode change applied while you were there; the reopened visit starts with the default mode again. |

### Bookmarks

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.21 | On a page, menu → Bookmark page. (UI) | The menu closes (or stays, per implementation) and reopening it shows "Remove bookmark". |
| 10.22 | Menu → Bookmarks. (UI) | The page is listed with its title and address, newest first. |
| 10.23 | OK on a bookmark of another site. (UI) | It opens (as 10.9 or 10.10). |
| 10.24 | Hold OK on a bookmark → Delete → Keep; then Delete → Delete. (UI) | Keep: nothing changes. Delete: it disappears. |
| 10.25 | Menu → Remove bookmark on a bookmarked page. (UI) | It is gone from Bookmarks. |
| 10.26 | Home → Bookmarks, Back. (UI) | Bookmarks opens; Back returns to Home. |
| 10.27 | With no bookmarks, open Bookmarks. | "No bookmarks yet…" with a hint. |

### History

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.28 | Browse a few pages on two sites, then menu → History. (UI) | The pages are listed under "Today", newest first, with their titles. Each page appears once even if visited several times. |
| 10.29 | On a single-page site (URL changes without reloading), move around, open History. | The pages you moved through are listed. |
| 10.30 | OK on an entry. (UI) | It opens (as 10.8–10.10). |
| 10.31 | Hold OK on an entry → Remove. (UI) | It disappears from the list. |
| 10.32 | Clear history → Keep; then Clear history → Clear. (UI) | Keep: nothing changes. Clear: "No history yet". The address bar no longer suggests those pages (bookmarks still are). |
| 10.33 | The next day, open History. | Yesterday's pages are under "Yesterday". |
| 10.34 | Home → History, Back. (UI) | History opens; Back returns to Home. |
| 10.35 | Force-stop and relaunch, open History and Bookmarks. | Both are unchanged. |

### Upgrade

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.36 | Install this build over the Milestone 9 build (no `pm clear`). | Home shows the same sites in the same order; per-site modes and resume pages are kept; History and Bookmarks are empty. |

## Risks and open questions

1. **DECISION NEEDED: which site a typed URL belongs to.**
   - **Recommended: the three-way rule in the approach.** Same domain as the current visit → in
     place. A saved site's domain → that site (resume and per-site mode apply). Anything else →
     an unsaved visit that trusts only its own domain, and Back to its start → Home. Typed,
     history and bookmark URLs are never asked about, because the user chose them. The per-site
     model stays clean: a site's resume page is always on that site, and the allowlist stays
     global.
   - Option B: always load in the current WebView and allow the typed domain once. It's simpler
     (no unsaved visits), but the current site's Back history mixes in other sites, the resume
     check needs a second "site domains" set next to the policy's home domains, and the typed
     domain stays allowed for the whole session.
   - Option C: for an unknown domain, ask "Add as a site?" first. That's one more dialog on every
     search result, and it's really M11+ territory.

2. **DECISION NEEDED: the menu's existing rows.**
   - **Recommended: "Reload" is renamed "Refresh", "All sites" becomes "Home" (the grid), and
     "Site start page" stays** (hidden on unsaved visits). The error panels keep their "All sites"
     button (it's on a page, not in the menu); say if you'd rather call it "Home" too.
   - Option B: keep "All sites" and add "Home" as the site start page. That brings back the
     "two meanings of Home" problem M8 solved.

3. **DECISION NEEDED: Switch mode replaces the D-pad toggle.**
   - **Recommended: one action row, "Switch to D-pad" / "Switch to pointer", that closes the
     menu** so you can use the new mode at once. It's the same per-site setting as the M9 toggle.
   - Option B: keep the toggle and add Switch mode. That's two rows for one setting.

4. **DECISION NEEDED: reaching the address bar, Bookmarks and History from Home.** The milestone
   only mentions the menu, which exists over a page.
   - **Recommended: Home's header gets "Search or type address", "Bookmarks" and "History"
     buttons next to Settings.** Otherwise, with no site open, you can't reach a bookmark or
     type an address. Hold Back on Home stays Settings.
   - Option B: menu only (open a site first).

5. **DECISION NEEDED: the fixed search engine until M11.**
   - **Recommended: Google** (`https://www.google.com/search?q=`), what a Google TV user expects.
   - Option B: DuckDuckGo (`https://duckduckgo.com/?q=`), more private and with fewer consent
     popups in the EU. M11 makes it a setting either way.

6. **DECISION NEEDED: the history model.**
   - **Recommended: one row per URL (last visit time and a visit count), the newest 2000 kept;
     every http(s) page shown is recorded, including pages allowed once and unsaved visits.**
     That's small and fast, and it's enough for the history list and for ranking suggestions.
   - Option B: one row per visit (a true timeline). Duplicates fill the list, it grows faster, and
     suggestions need grouping.

7. **DECISION NEEDED: search results and the navigation policy.** A search results page is an
   unsaved visit on google.com, so clicking a result asks "x wants to open" (gesture links to
   another domain → Ask, rule 6).
   - **Recommended: keep the policy as it is for M10.** One extra OK (Allow once) per result,
     with no special cases. It also protects against ad results.
   - Option B: on a visit that started as a search, allow gesture clicks to other domains without
     asking (redirects and pop-ups stay blocked). Smoother, but it's a policy exception to test
     and explain.

8. **DECISION NEEDED: the keyboard opens with the address bar.**
   - **Recommended: yes** (`TvTextField(startEditing = true)`). Opening the address bar means you
     want to type, so this saves one OK. One Back closes the keyboard and shows the suggestions.
   - Option B: focus the field only; OK opens the keyboard, as in the editor and onboarding.

9. **The on-screen keyboard may cover the suggestions.** Gboard for TV draws over the lower part
   of the screen, so the field and the first rows are placed at the top. Some TV keyboards are
   full screen (extract mode), and then suggestions only show after Back closes the keyboard.
   10.13 and 10.14 cover this on the TV.
10. **`loadDataWithBaseURL` and history.** UI case 10 depends on WebView reporting the base URL
    through `doUpdateVisitedHistory` for fixture pages. M8's resume test already relies on the
    same thing. There's a fallback in the case itself.
11. **`onReceivedTitle` timing.** The title can arrive before or after the URL is recorded.
    `updateTitle` only touches an existing row, so a title that comes first is lost for that
    visit. Mitigation: `recordVisit` takes `pageState.title` when it already belongs to that URL
    (BrowserScreen passes it). The coder can drop this if the tests show titles always come
    after.
12. **AppUiState grows** (bookmarks, suggestions, history, pending load). `combine` over more than
    five flows needs nesting or the array overload. History and suggestions are empty unless their
    screen shows, so page browsing doesn't recompose on every keystroke.
13. **Room version 3 is a second migration.** The auto-migration is checked against `2.json` at
    build time, and the hand-built v2 file in `AppDatabaseMigrationTest` must match `2.json`
    exactly (identity hash included). If it doesn't, Room fails with a validation error that
    names the mismatch.
14. **The menu gets long** (13 rows). It already scrolls (`verticalScroll`), and focus starts on
    Refresh near the top. If it feels long on the TV, the four navigation rows could become one
    horizontal button row later. Not planned now.
15. **Unsaved visits and favicons.** Unsaved visits never store icons. Bookmarks and history show
    letter badges only, so nothing changes on Home.

## Done when

- [ ] The menu has Back, Forward (disabled without history), Refresh, Home, Address bar, Bookmark
      page / Remove bookmark, Bookmarks, History and Switch mode, plus Site start page (saved
      sites only), zoom, Desktop site and Settings. Back from a sub-screen returns to the menu on
      that row.
- [ ] The address bar takes an address or a search (fixed engine until M11), rejects non-http(s)
      schemes, and suggests matching bookmarks and history (ranked, at most eight) under a
      "Go to" / "Search for" row.
- [ ] Opened URLs follow the routing rule: in place on the current visit's domains, another saved
      site on its domain, otherwise an unsaved visit. None of them triggers Ask or Block. Back to
      the start always lands on Home. Unsaved visits never write a site's resume page, favicon or
      mode.
- [ ] Every http(s) page shown is recorded in history (one row per URL, titles, 2000 newest kept).
      The History screen groups by day, opens, removes and clears (with a confirm).
- [ ] Bookmarks can be added and removed from the menu, and listed, opened and deleted (with a
      confirm) on the Bookmarks screen.
- [ ] Home's header opens the address bar, Bookmarks and History (per DECISION 4). Over a page,
      these are overlays, and the page is never reloaded by opening or closing them.
- [ ] Room version 3 with `history` and `bookmarks` tables by auto-migration; `3.json` committed;
      the 2 → 3 and 1 → 3 migration tests pass.
- [ ] Unit tests listed above pass. `HistoryDaoTest`, `BookmarkDaoTest`,
      `AppDatabaseMigrationTest`, `AddressBarHistoryBookmarksTest` (cases 1–15) and the updated
      M7–M9 UI tests pass on TV_API_31 with local fixtures only (no test searches or loads a real
      site).
- [ ] `./gradlew assembleDebug lint test` passes with no new lint warnings.
- [ ] docs/TESTING.md has the Milestone 10 section and the superseded-case notes. README features,
      controls and status updated. No stale menu KDoc or tags.
- [ ] No new dependencies. No signing, secrets or release changes.
