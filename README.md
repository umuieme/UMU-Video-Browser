<p align="center">
  <img src="docs/logo/logo.svg" alt="Umu Video Browser logo: a TV remote D-pad around a red play button" width="420">
</p>

<h1 align="center">Umu Video Browser</h1>

<p align="center">
  <b>Watch videos on any website with just your TV remote.</b><br>
  A native Android TV browser that gets you past pop-ups and redirects to a smooth, full-screen video.
</p>

<p align="center">
  <a href="https://github.com/umuieme/UMU-Video-Browser/actions/workflows/android.yml"><img src="https://github.com/umuieme/UMU-Video-Browser/actions/workflows/android.yml/badge.svg" alt="Android CI"></a>
  <a href="https://github.com/umuieme/UMU-Video-Browser/releases/latest"><img src="https://img.shields.io/github/v/release/umuieme/UMU-Video-Browser" alt="Latest release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue" alt="License: MIT"></a>
  <img src="https://img.shields.io/badge/min%20Android-9%20(API%2028)-3DDC84?logo=android&logoColor=white" alt="Min Android 9 (API 28)">
</p>

<!-- Demo GIF: D-pad through a thumbnail row → open a video → full screen → seek.
<p align="center"><img src="docs/screenshots/demo.gif" alt="Demo: D-pad through thumbnails, open a video, full screen, seek" width="720"></p>
-->

> **Umu Video Browser** is the app name. The repository is
> [UMU-Video-Browser](https://github.com/umuieme/UMU-Video-Browser), and the Android project and
> package use the code name **VideoWebBrowser** (`com.umuieme.videowebbrowser`). They're all the
> same app.

Kotlin + Jetpack Compose for TV, with the site rendered in a full-screen WebView.

Features: smooth full-screen video, remote keys that control the player, blocking the
popups and redirects that get in the way of a video, an on-screen pointer, a scroll mode
for dialogs and lists, an address bar with history and bookmarks. It only relies on keys every remote has (arrows, OK, Back, Play/Pause).
The site URL is chosen at first run; nothing is hardcoded.

All twelve milestones are done; the build history is in [docs/PROGRESS.md](docs/PROGRESS.md).

## Screenshots

Taken on the Android TV emulator (1080p) with [vimeo.com](https://vimeo.com) added as a site.

| First run | Home: your sites |
|-----------|------------------|
| ![First-run setup: choosing pointer or D-pad mode](docs/screenshots/onboarding.jpg) | ![Home screen with the Vimeo site tile](docs/screenshots/home.jpg) |

**D-pad mode on vimeo.com:** the arrows move a highlight ring between links and buttons, OK opens.

![Vimeo in D-pad mode with the highlight ring on the Learn more button](docs/screenshots/dpad-mode.jpg)

<!-- More screenshots to add:
| Full-screen video with the on-screen display | Scroll mode on a dialog |
|----------------------------------------------|-------------------------|
| ![Big Buck Bunny playing full screen with the app's on-screen display](docs/screenshots/video-osd.jpg) | ![Scroll mode scrolling a site dialog](docs/screenshots/scroll-mode.jpg) |

| Hold-Back menu | Blocked pop-up hint |
|----------------|---------------------|
| ![The app menu opened by holding Back](docs/screenshots/menu.jpg) | ![The "Blocked: …" hint after a pop-up was stopped](docs/screenshots/blocked-hint.jpg) |
-->

## How it works

```mermaid
flowchart LR
    Remote["TV remote"] --> Activity["MainActivity<br/>dispatchKeyEvent"]
    Activity --> Modes["Input mode<br/>D-pad / Pointer / Scroll"]
    Modes -->|"native touch, hover,<br/>wheel MotionEvents"| WebView
    Modes -->|"evaluateJavascript"| Spatial["spatial-nav.js"]
    Activity -->|"Play/Pause, seek"| Media["MediaController"]
    Media <-->|"WebMessageListener"| Agent["media-agent.js<br/>in every frame"]
    Agent --- WebView
    Spatial --- WebView
    WebView -->|"navigations,<br/>requests, pop-ups"| Guard["NavigationGuard<br/>policy + ad blocker"]
```

- **Remote input becomes real input.** Pointer clicks, hover and scrolling are sent to the WebView
  as native `MotionEvent`s (touch, hover, wheel), not JavaScript `dispatchEvent`. Chromium treats
  them as a real finger or mouse: the DOM events are trusted, they count as a user gesture (needed
  for `play()` with sound, full screen, the keyboard), and they land inside cross-origin iframes.
  See [InputInjector.kt](app/src/main/java/com/umuieme/videowebbrowser/input/InputInjector.kt).
- **A media agent in every frame.** [media-agent.js](app/src/main/assets/js/media-agent.js) is
  injected with `addDocumentStartJavaScript` into every document and iframe, of any origin, before
  the page's own scripts. It talks to Kotlin through `addWebMessageListener`, where each frame's
  reply proxy is its address, so Play/Pause and seek reach even an embedded cross-origin player.
  See [MediaController.kt](app/src/main/java/com/umuieme/videowebbrowser/browser/media/MediaController.kt).
- **Spatial navigation by the W3C rules.** In D-pad mode,
  [spatial-nav.js](app/src/main/assets/js/spatial-nav.js) finds the clickable elements, scores
  candidates in the pressed direction following the CSS Spatial Navigation draft, keeps the ring
  in view, traps it inside an open site dialog and scrolls when there is nothing to jump to.
- **Pop-ups caught in a throwaway WebView.** WebView doesn't tell you where `window.open()` is
  going, so `onCreateWindow` hands it an off-screen WebView with JavaScript off, reads the first
  URL it's asked to load and cancels it. The view is kept alive off-screen for a while, so the
  page's `window.open()` result still looks open (click-to-play overlays that see a closed window
  just open another ad). The URL goes through the navigation rules; a same-site pop-up opens in
  place only if it is the link you clicked. See [PopupCatcher.kt](app/src/main/java/com/umuieme/videowebbrowser/browser/policy/PopupCatcher.kt).
- **Navigation rules and ad-domain blocking.** A small, unit-tested
  [NavigationPolicy](app/src/main/java/com/umuieme/videowebbrowser/browser/policy/NavigationPolicy.kt)
  decides every navigation: non-http(s) schemes like `intent:` are blocked, iframes are allowed,
  listed ad hosts are blocked silently (with a hint only when a page you approved redirects to one), the current site and the allowlist are trusted, pop-ups to
  other sites are blocked, redirects of
  loads the app started are allowed, and a click to another site asks first. Everything else is
  blocked, with a short "Blocked: …" hint. Requests to known ad domains are dropped in
  `shouldInterceptRequest`.
- **A release workflow with least privilege.** [release.yml](.github/workflows/release.yml) splits
  the work into two jobs: `build` holds the signing secrets but has a read-only token, and
  `publish` has the write token to create the GitHub Release but never sees the secrets. The
  signature, R8 output and App Bundle are verified before anything is published.

### Remote controls

| Key | On a page | Video in full screen |
|-----|-----------|----------------------|
| Arrows | Pointer mode: move the pointer; pushing it against an edge scrolls the page. D-pad mode: jump the highlight between links and buttons | Left/Right seek 10 s (30 s when held). Up/Down: Pointer mode shows the pointer; D-pad mode shows the player's controls with the highlight on its buttons (the pointer if the player's buttons can't be reached) |
| OK | Pointer mode: click under the pointer. D-pad mode: tap the highlighted item | Play/pause; with the highlight on the player's buttons, press the highlighted one |
| Hold OK | Cycles the modes: D-pad → pointer → scroll mode (arrows scroll whatever is under the pointer: dialogs, lists, rows, the page) → D-pad. OK or Back in scroll mode returns to the pointer. The site remembers D-pad or pointer | — |
| Back | Close the site's popup; otherwise previous page; on the first page, back to the home grid (on the grid, press twice to exit) | Hide the pointer or highlight, then leave full screen |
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

## Known limitations

- **DRM quality.** Android System WebView gets Widevine at a lower security level than native
  apps on most TVs, so DRM-protected sites may serve a lower resolution than their native TV app.
- **Cross-origin iframes in D-pad mode.** Injected scripts can't see inside an iframe from another
  domain, so the D-pad ring can't move between the controls of an embedded player; OK just taps the
  player. The media keys (Play/Pause, seek) and the player's own controls still reach it, through the
  media agent and native taps. The pointer works inside iframes as usual.
- **No diagonal pointer movement on some remotes.** Remotes that send only one key at a time can't
  hold two arrows together, so the pointer moves horizontally or vertically, not diagonally.

## Built with Claude Code

This app was built with [Claude Code](https://claude.com/claude-code), using a small agent pipeline
committed in [.claude/](.claude). I'm a Flutter/web developer and was new to native Android, so I
set it up to plan, build and check each milestone in separate steps, with me deciding the direction.

**How the work is split.** The [`/milestone`](.claude/skills/milestone/SKILL.md) skill is an
orchestrator that never writes production code. It runs one milestone at a time through four
subagents, each with its own tools and instructions in [.claude/agents/](.claude/agents):

| Agent | Job | Tools |
|-------|-----|-------|
| [planner](.claude/agents/planner.md) | Turns the milestone into a step-by-step plan in [docs/plans/](docs/plans) | read, search, web, write the plan; no shell |
| [coder](.claude/agents/coder.md) | Implements the approved plan, then fixes review and test findings | read, edit, shell |
| [reviewer](.claude/agents/reviewer.md) | Reviews the diff against the plan and CLAUDE.md; returns APPROVE or CHANGES REQUESTED | read, search, read-only git; **can't edit** |
| [tester](.claude/agents/tester.md) | Runs `assembleDebug lint test`, UI tests on an Android TV emulator, and adds the manual cases to [docs/TESTING.md](docs/TESTING.md) | read, edit, shell |
| [shipper](.claude/agents/shipper.md) | Pushes `develop` and opens the PR into `main`, only when I run [`/ship`](.claude/skills/ship/SKILL.md) | read, shell |

**What I decided.** The architecture and constraints are in [CLAUDE.md](CLAUDE.md) and the agents
treat them as fixed: native Kotlin, Compose for TV, MVVM with manual DI, remote keys handled in
`dispatchKeyEvent`, only the keys every remote has, targetSdk 35 to keep hold-Back working, and
injected JavaScript kept in `assets/js/`. I wrote the milestone list, approved every plan before
coding, answered the "DECISION NEEDED" questions the planner raised, and did the final testing on
my TV. I merge every PR myself.

**How review and testing are enforced.**

- A milestone can't be committed until the reviewer approves and the tester passes. Blocking
  findings go back to the coder, at most three rounds, then it stops and asks me.
- The reviewer has no edit tools, so it can't quietly fix what it's meant to judge.
- Web behaviour is tested against local HTML fixtures in `app/src/androidTest/assets`, never real
  websites.
- Only the orchestrator runs state-changing git (`add`, `commit` on `develop`), after checking that
  no keystore or secret file is staged. Nothing pushes except `/ship`, and nothing amends, resets
  or force-pushes. Signing and secrets are never changed without asking me.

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

**Dev sites.** To skip onboarding and typing addresses after every fresh install (the UI tests
uninstall the app), copy `dev-sites.example.txt` to `dev-sites.txt` (ignored by git) and list
your sites, one per line as `url`, `name | url` or `name | url | dpad`. Debug builds add them at
start; release builds never include them. Debug builds also allow inspecting pages from
`chrome://inspect` over adb.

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

## Credits and notes

- **Ad-domain list:** the adware and malware domains in
  [ad-domains.txt](app/src/main/assets/blocklist/ad-domains.txt) come from the
  [StevenBlack unified hosts](https://github.com/StevenBlack/hosts) list (MIT, © Steven Black).
- **Not affiliated with Vimeo.** The screenshots show [vimeo.com](https://vimeo.com) for
  demonstration only; the app works with any site you add.
<!-- Add with the video screenshots:
- **Video in the screenshots:** *Big Buck Bunny* © 2008 Blender Foundation, [peach.blender.org](https://peach.blender.org),
  licensed under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/).
-->

## License

[MIT](LICENSE)
