# Progress

All twelve milestones are done. Each one was planned, built, reviewed and tested through the
`/milestone` pipeline (see "Built with Claude Code" in the [README](../README.md)); the plans are
in [plans/](plans).

## Overview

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

## Checklist

The `/milestone` orchestrator reads and ticks these lines.

- [x] 1. Skeleton: TV manifest, Gradle config, banner, GitHub repo, CI building the debug APK
- [x] 2. Full-screen WebView + first-run URL screen + DataStore settings
- [x] 3. Pointer mode
- [x] 4. Video playback: fullscreen video, player remote controls, media keys, screen-on, DRM permission
- [x] 5. Navigation policy: popup/redirect/intent:// blocking, domain allowlist, ad-domain blocking
- [x] 6. Scroll mode + Back handling (close site popups, go back, hold Back detection)
- [x] 7. Settings screen and menu, zoom, desktop UA, D-pad mode, icon and banner — hold-Back menu, Settings screen, CSS zoom 50–200 %, desktop UA, D-pad mode, vector icon and banner, first UI tests
- [x] 8. Onboarding, sites & home screen — 3-step onboarding (mode, theme, first site), Room sites table, Home grid with add/edit/move/delete and favicon or letter tiles, per-site resume and Back to Home, policy trusts the current site, home_url migration, Navigation 3, Dark/Light/System theme
- [x] 9. D-pad spatial navigation — JS highlight ring with W3C-style directional scoring, auto-scroll, scroll fallback, modal focus trap, OK = native tap, hold OK switches to Pointer, navigation mode remembered per site (Room v2 migration)
- [x] 10. Address bar, history, bookmarks — URL/search bar with history and bookmark suggestions, typed-URL routing (in place / saved site / unsaved visit), History screen (grouped, clearable), Bookmarks screen, expanded menu (Back, Forward, Refresh, Home, Address bar, Bookmark page, Bookmarks, History, Switch mode), Home header buttons, Room v3
- [x] 11. Settings additions & polish — theme, default navigation mode, search engine (DuckDuckGo default), force-dark websites, ad blocking toggle, clear history/cookies/cache, run setup again, shared side panel and overlay colours, backup rules, six M8/M9 reviewer fixes, dead-code and test cleanup
- [x] 12. Release build & GitHub Releases — tag-triggered release workflow (signed APK, GitHub Release with generated notes, manual dry run), optional signing from env vars or keystore.properties, version from tag, `.debug` app id for debug builds, R8 release-APK check script, PR CI also builds the unsigned release, RELEASING.md, README and TESTING.md updates

## Fixes after the milestones

- [x] Ad pop-ups and inline video playback on embed-player sites (bug report: desicinemas.pk): ad-list-aware navigation policy (silent, iframes included), script pop-ups swallowed with the window kept "open" instead of replacing the page, never-block list for player infrastructure, click shield for invisible overlays, debug block logs. Plan: [plans/fix-ad-popups-video-playback.md](plans/fix-ad-popups-video-playback.md)
- [x] D-pad keys in full-screen video: Up/Down wake the player's controls and keep video control, and the pointer fading out hands the arrows back to the video (OK, Left/Right and Play/Pause no longer go dead).
- [ ] D-pad mode on page-filling players and the player's buttons: a playing video whose player fills the page (the site's own "full screen") gets OK, Left/Right and Up/Down like real full screen; Up/Down put the D-pad highlight on the player's own buttons (subtitles, quality, server, settings), with the pointer as the fallback for players the highlight can't reach. Also: dev-sites.txt for debug builds, page inspection in debug builds.

## Features after the milestones

- [x] In-app updates from GitHub Releases: daily check, Update screen (notes, verified download, Android's installer), Settings rows, left out of debug builds and the Play App Bundle. PRD: [prd/in-app-updates.md](prd/in-app-updates.md)

## Open follow-ups

- [ ] Find an alternative to hold Back = menu in case long-pressing Back stops working. With
  targetSdk 36+ on Android 16+ devices, the app keeps Back in `dispatchKeyEvent` only through the
  predictive-back opt-out (`android:enableOnBackInvokedCallback="false"` in the manifest), and
  Google calls that opt-out temporary. When a future Android or targetSdk ignores it, Back goes to
  `OnBackInvokedCallback` without key DOWN/UP timing, so a long press can no longer be told apart
  from a short one and the menu becomes unreachable. Before that happens: pick another way to open
  the menu that only needs keys every remote has (for example a menu entry reached with a short
  Back on the home screen, or a hold-OK step), and check Back on an Android 16/17 TV emulator
  after every targetSdk raise. Android TV OS 12 devices like the TCL 55QM5K are not affected.
  Checked 2026-12-20 on an API 36 TV emulator: short Back and hold Back = menu both work with the
  opt-out. Not yet checked on an API 37 device.

### Known issues from the develop → main review (2026-12-21)

Not fixed yet; low impact or edge cases, kept here so they aren't lost.

- [ ] `NavigationGuard`: `homeLoad` stays true until `onPageFinished`, so a user-started redirect
  on a slow home page can pass the ad-host block and make that ad host a home domain for the visit.
  Clear `trustedLoad` at the first non-redirect navigation. (Older than this branch.)
- [ ] `NavigationPolicy`: same-site new windows not opened by a link (form `target=_blank`,
  `window.open` buttons) are swallowed on the first OK, with no hint; a second OK opens them.
- [ ] `click-shield.js`: `isCatcher` reads position and opacity only on the element, so an ad
  iframe made invisible or fixed through its wrapper is not shielded.
- [ ] `RemoteInputLayer`: a pass-through on a key UP (page-player OK when the native fallback has
  no target) leaves the key in `passedThrough`, so the next OK goes raw to the WebView.
- [ ] `spatial-nav.js`: `vwbIsPagePlayer` doesn't check reachability, so a site dialog over a
  page-filling player can't be reached with the ring until Back.
- [ ] `DevSites` (debug only): onboarding is marked done even if no dev site was saved.
