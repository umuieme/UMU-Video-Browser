<p align="center">
  <img src="docs/logo/logo.svg" alt="Umu Video Browser logo: a TV remote D-pad around a red play button" width="420">
</p>

# Umu Video Browser

A native Android TV browser built for watching videos on websites with a TV remote.
Kotlin + Jetpack Compose for TV, with the site rendered in a full-screen WebView.

Features: smooth full-screen video, remote keys that control the player, blocking the
popups and redirects that get in the way of a video, an on-screen pointer, a scroll mode
for dialogs and lists, an address bar with history and bookmarks. It only relies on keys every remote has (arrows, OK, Back, Play/Pause).
The site URL is chosen at first run; nothing is hardcoded.

## Screenshots

Taken on the Android TV emulator (1080p) with [vimeo.com](https://vimeo.com) added as a site.

| First run | Home: your sites |
|-----------|------------------|
| ![First-run setup: choosing pointer or D-pad mode](docs/screenshots/onboarding.jpg) | ![Home screen with the Vimeo site tile](docs/screenshots/home.jpg) |

**D-pad mode on vimeo.com:** the arrows move a highlight ring between links and buttons, OK opens.

![Vimeo in D-pad mode with the highlight ring on the Learn more button](docs/screenshots/dpad-mode.jpg)

## Status

All twelve milestones are done:

| # | Milestone | Status |
|---|-----------|--------|
| 1 | Skeleton: TV manifest, launcher banner, CI building the debug APK | Done |
| 2 | First-run URL screen, full-screen WebView, settings (DataStore) | Done |
| 3 | Pointer mode: on-screen pointer moved with the arrows, OK clicks | Done |
| 4 | Video playback: full screen, player remote controls, media keys, screen kept on while playing, DRM (Widevine) | Done |
| 5 | Navigation policy: pop-up, redirect and intent:// blocking, domain allowlist, ad-domain blocking | Done |
| 6 | Scroll mode, Back handling (closes site popups, goes back), hold Back detection | Done |
| 7 | Settings screen and menu, zoom, desktop user agent, D-pad mode, icon and banner | Done |
| 8 | Onboarding, sites and home screen: first-run setup, home grid of sites, resume last page | Done |
| 9 | D-pad spatial navigation | Done |
| 10 | Address bar, history, bookmarks | Done |
| 11 | Settings additions and polish | Done |
| 12 | Release build: signed R8 APK published on GitHub Releases | Done |

### Remote controls so far

| Key | On a page | Video in full screen |
|-----|-----------|----------------------|
| Arrows | Pointer mode: move the pointer; pushing it against an edge scrolls the page. D-pad mode: jump the highlight between links and buttons | Left/Right seek 10 s (30 s when held); Up/Down show the pointer |
| OK | Pointer mode: click under the pointer. D-pad mode: tap the highlighted item | Play/pause |
| Hold OK | Cycles the modes: D-pad → pointer → scroll mode (arrows scroll whatever is under the pointer: dialogs, lists, rows, the page) → D-pad. OK or Back in scroll mode returns to the pointer. The site remembers D-pad or pointer | — |
| Back | Close the site's popup; otherwise previous page; on the first page, back to the home grid (on the grid, press twice to exit) | Hide the pointer, then leave full screen |
| Hold Back | App menu: Back, Forward, Refresh, Home, Address bar, Bookmark page, Bookmarks, History, Switch mode, site start page, zoom, desktop site, settings (on the home grid: Settings) | App menu |
| Play/Pause | Controls the video on the page | Play/pause |

### Sites and home screen

On first run the app asks how the remote should work (pointer or D-pad), which theme to use
(dark, light or system) and your first site. After that it opens on a grid of your sites, each with
its favicon or a coloured letter tile. Hold OK on a tile to edit, move or delete it. Opening a site
resumes the page you were last on there; Back on the site's first page returns to the grid.
Existing installs keep their saved site as the first tile.

### Address bar, history and bookmarks

The address bar (menu, or the **Search or type address** button on the home grid) takes a web
address or a search. Text that isn't an address is searched with the engine chosen in Settings
(DuckDuckGo, Google, Bing or Brave Search; DuckDuckGo until you choose). While you type it suggests matching bookmarks and history pages, and the keyboard
opens at once. Only http and https addresses are accepted.

An address you open stays in the page you are on when it belongs to the same site. If it belongs to
another saved site, that site opens on it. Anything else opens as a visit that isn't one of your
sites: it trusts only its own domain, saves no resume page, icon or mode, and Back at its start
returns to the grid. None of these are asked about or blocked, because you chose them.

Every http(s) page you see is kept in **History** (one entry per page, the newest 2000), grouped by
day and clearable. **Bookmark page** in the menu saves the current page to **Bookmarks**. Hold OK on a
history entry or bookmark for its options. Menu **Back** and **Forward** use the page's own history.

### D-pad navigation

In D-pad mode the arrows jump a visible ring between the page's links, buttons and other clickable
things, picking the nearest one in that direction (the W3C CSS Spatial Navigation rules). The page
scrolls to keep the ring in view, and while a site popup is open the ring stays inside it. Where
there is nothing to jump to, the page (or the popup) scrolls instead. OK taps the highlighted item
like a finger would, and holding OK switches to the pointer. Each site remembers whether you last
used the pointer or the D-pad; sites you haven't switched follow the "Default navigation mode" in Settings.

### Settings

The app menu (hold Back) has the browser controls (**Back**, **Forward**, **Refresh**, **Home**),
the screens above (**Address bar**, **Bookmark page**, **Bookmarks**, **History**), **Switch mode**
(pointer or D-pad for the current site, see below), **Site start page**, page **zoom** (50 % to
200 %), **Desktop site** (sends a desktop Chrome user agent) and **Settings**.

**Settings** has, in sections:

- **Appearance**: theme (Dark, Light or System) and **Force dark websites**, which darkens pages
  that have no dark theme of their own (needs a current Android System WebView; the row is disabled
  otherwise). Pages are always told that dark is preferred, so sites with their own dark theme use it.
- **Playback and browsing**: the default navigation mode for sites you haven't switched, the search
  engine, **Block ads** (only the ad-domain list; pop-up, redirect and `intent:` blocking always
  stay on), Desktop site and page zoom.
- **Always-allowed sites**, with confirmed removal.
- **Clear browsing data**: history, cookies and site data, and the cache, each with a confirmation.
  Bookmarks, sites, settings and the allowlist are never touched.
- **About**: **Run setup again** (the first-run steps over your existing sites, with the last step
  optional) and the version.

Everything is stored on the device. Android's backup keeps the sites, history, bookmarks, icons and
settings, and leaves out WebView data such as logins.

If the site won't load, the error screen offers **Retry** and **All sites**.

The manual test checklist for the TV is in [docs/TESTING.md](docs/TESTING.md).

## Requirements

- Android Studio (latest stable) or the command line with JDK 17
- Android SDK with the platform set in `app/build.gradle.kts` (`compileSdk`)
- A Google TV / Android TV device running Android 9 (API 28) or newer

## Build

```bash
./gradlew assembleDebug        # APK at app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease      # app-release-unsigned.apk, or app-release.apk with a keystore
./gradlew lint                 # report at app/build/reports/lint-results-debug.html
./gradlew test                 # unit tests
```

The debug build has the id `com.umuieme.videowebbrowser.debug` and the label "VideoWebBrowser
Debug", so it can be installed next to the release build (each has its own data). Without a
keystore the release build is unsigned; to sign it locally, copy `keystore.properties.example` to
`keystore.properties` and fill it in (see [docs/RELEASING.md](docs/RELEASING.md)).

CI (GitHub Actions) builds the debug and the unsigned release APK, runs lint and the release
checks on every push to `main` and on pull requests, and attaches the debug APK to the run as an
artifact. Pushing a tag such as `v1.2.3` builds a signed release APK and an App Bundle (`.aab`,
for Google Play) and publishes both on the Releases page; see [docs/RELEASING.md](docs/RELEASING.md).

## Install a release

1. Download `UmuVideoBrowser-x.y.z.apk` and its `.sha256` from the
   [Releases](../../releases) page. (The `.aab` next to it is for Google Play and can't be
   installed directly.)
2. Check the download: `shasum -a 256 -c UmuVideoBrowser-x.y.z.apk.sha256`.
3. Install it with `adb install -r UmuVideoBrowser-x.y.z.apk` (see the adb section below), or open
   the file on the TV with a file manager or downloader app after allowing unknown sources.

The release build has the id `com.umuieme.videowebbrowser`. If an older debug build with that id
is installed, uninstall it first: it was signed with a different key, so Android won't update it.

## Install on a TV with adb

1. On the TV, enable developer options: **Settings → System → About**, select
   **Android TV OS build** 7 times.
2. Turn on **Settings → System → Developer options → USB debugging**
   (required even when you only use Wi-Fi).
3. Connect with one of the methods below, then install:

### Option A – Wireless debugging (pairing code, Android 11+)

1. **Developer options → Wireless debugging** → turn it on.
2. Select **Pair device with pairing code**. The TV shows an `IP:port` and a 6-digit code.
3. On your computer (same network):

   ```bash
   adb pair <TV_IP>:<PAIRING_PORT>      # enter the 6-digit code
   adb connect <TV_IP>:<CONNECT_PORT>   # the IP:port on the main Wireless debugging screen
   ```

   The pairing port and the connect port are different; pairing is needed only once per computer.

### Option B – Network debugging (older TVs)

```bash
adb connect <TV_IP>:5555
```

Accept the "Allow debugging?" prompt on the TV.

### Install and launch

```bash
adb devices                                       # the TV should be listed as "device"
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell monkey -p com.umuieme.videowebbrowser.debug -c android.intent.category.LEANBACK_LAUNCHER 1
```

For the release build, install the release APK instead and launch `com.umuieme.videowebbrowser`
(the same `monkey` command without `.debug`).

Or run the `app` configuration from Android Studio with the TV selected as the device.

## License

[MIT](LICENSE)
