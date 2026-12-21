# Fix: ad pop-ups and video playback on embed-player sites

Bug report (Umesh): "the website like desicinemas.pk is showing some advertisement popup and also
cannot play the video in there."

Follow-up from Umesh: "brave browser is able to play in desicinemas.pk without opening new tab". So
the player plays **inline in the page**, in a browser that also blocks pop-ups and ads.

Branch: `fix/ad-popups-video-playback`. This is a bug fix, not a milestone. The full pipeline still
applies (coder, reviewer, tester), and `./gradlew assembleDebug lint test` must pass after every step.

Decisions already taken by Umesh (revision 2):
- Ad-list blocks are silent.
- The conservative click shield is included.
- `never-block.txt` is added, starting with `entitlements.jwplayer.com`.
- No per-site "allow ads" switch.
- No `X-Requested-With` change.
- Pop-ups stay a silent block; the earlier "ask for clicked new-tab links" idea is dropped.

## Goal

On pages like desicinemas.pk, the inline player should get the user's click and play, the way it
does in Brave. Ads should not turn into new pages, "wants to open" questions or a player replaced by
an ad. The fix is generic: it improves how the app treats ad domains, pop-ups and invisible
click-catching overlays on any site. Nothing is specific to one site.

## What we know about the site (time-boxed research, treat as uncertain)

- The home page and one movie page loaded without Cloudflare. The fetch tool only returns rendered
  text, so script and iframe sources, `onclick` handlers and `target` attributes could not be seen.
- A movie page shows player options like "Option 01 · Hindi · **Vidmoly** · Low Quality" with a
  **WATCH ONLINE** button that has no plain link. Brave plays the video without a new tab, so the
  button most likely fetches an embed URL and inserts a **cross-origin player iframe** (Vidmoly
  host) into the page. That is the usual pattern of WordPress movie themes.
- Hosts like Vidmoly usually run JW Player with HLS inside the iframe, plus pop-under and overlay ad
  scripts. `vidmoly` is **not** in our ad list. `entitlements.jwplayer.com` (JW Player licence
  check) **is** in the list.
- Brave plays the page with Shields on. Its lists (EasyList and uBlock-style rules) match full URLs,
  have exception rules, and stop pop-under scripts from loading at all. Our list is the
  StevenBlack host list: whole host names, no exceptions, so it can block more and less than Brave
  at the same time.
- No more fetching was done. The causes below come from reading the app's code and from how such
  sites work. Step 5 adds debug logs so the TV session can confirm which causes apply.

## What the app does today (relevant code)

- `WebViewFactory`: JS and DOM storage on, `mediaPlaybackRequiresUserGesture = false`, mixed content
  in compatibility mode, `setSupportMultipleWindows(true)`, `javaScriptCanOpenWindowsAutomatically
  = false`, third-party cookies **on**. These settings are fine for embedded players and stay as
  they are.
- `NavigationPolicy` (pure) has these rules:
  1. A scheme other than http(s) is blocked.
  2. **Any iframe navigation is allowed.**
  3. The home site, the allowlist and allowed-once domains are allowed.
  4. A new window to another site is blocked, with a "Blocked: x" hint.
  5. A server redirect of a load the app started is allowed.
  6. A cross-site navigation after a gesture asks the user ("wants to open").
  7. Everything else is blocked.
- Pop-ups (`BrowserWebChromeClient.onCreateWindow` → `NavigationGuard` → `PopupCatcher`) already
  return a throwaway WebView, so `window.open()` returns a window object, not `null`. However:
  - **The catcher destroys the throwaway WebView right after reading the first URL**, or after 3 s.
    The page then sees its pop-up as `closed === true` almost immediately.
  - **A same-site pop-up is loaded in place** with `loadTrusted`. This happens even when it came
    from a script's `window.open` on the user's click, not from a link. It replaces the page we
    are on, and every server redirect of that load is trusted.
- `AdRequestFilter` / `AdBlocker`: about 76k StevenBlack hosts. They are matched in
  `shouldInterceptRequest` for every sub-resource in any frame, iframe documents included, and
  answered with an empty 200. Only home, allowlisted and allowed-once domains are exempt.
  `shouldInterceptRequest` only sees the first URL of a redirect chain (WebViewClient docs).
  Main-frame and iframe *navigations* are never checked against the list.
- `media-agent.js` runs in every frame, including cross-origin player iframes. It only observes and
  controls `<video>` and is not a cause.

## Likely causes, re-ranked

**(b) The inline player doesn't play in our WebView but does in Brave**

1. **The ad list blocks something the player needs.** This could be the player library, its
   licence check (`entitlements.jwplayer.com`), the embed or redirect host the WATCH ONLINE click
   loads into the iframe, or the HLS/CDN host. StevenBlack's adware and malware hosts often include
   pirate-video CDNs and redirectors, and have no exceptions. A blocked iframe document becomes an
   empty page, so the player area stays blank. A blocked script or playlist makes the player fail
   quietly. Brave's exception rules let these through. F.45 (turn Block ads off) confirms this, and
   the step 5 logs name the hosts. The fix is the never-block list, extended from that evidence.
2. **A script pop-up to the same site replaces the video page.** Ad scripts on the page often call
   `window.open(<same-site URL>)` on the first click, for example the current page or an ad landing
   path on the site, and then redirect. Brave puts such a pop-up in a background tab, or never runs
   the script, so the video page stays. We load it **in place**, so the click on WATCH ONLINE or
   play throws away the page with the player. When the pop-up is the current URL ("tab-under"), the
   page reloads and the player resets. **Fix:** a same-site pop-up opens in place only when it is
   the link the user actually clicked (WebView hit test). Script pop-ups are swallowed silently, and
   a pop-up of the current page is ignored (DECISION 7).
3. **The swallowed pop-up looks closed at once, so the click-to-play overlay re-arms.** Many players
   and pop-under overlays work like this: on click, `w = window.open(ad)`; if `w` exists and stays
   open, remove the overlay and play; if `w` is `null` or `w.closed`, keep the overlay and try again
   on the next click. Our catcher destroys the window within a moment, so `w.closed` becomes true
   and every click just "opens" another ad. The user sees a video that never starts. **Fix:** keep
   the swallowed window "open" off-screen, parked at `about:blank` with every navigation cancelled,
   until the next pop-up, the next page or a time limit. To the page, the pop-up succeeded. Brave
   gives a similar result. We keep returning a window instead of `false`, because `false` makes
   `window.open()` return `null`, and many scripts then fall back to navigating the page or the
   iframe to the ad.
4. **The first click is eaten by an invisible overlay.** A transparent full-size `<a target=_blank>`
   or iframe sits over the player. When its ad host is listed, the iframe becomes an empty
   transparent frame that catches every click. **Fix:** the click shield.
5. **The player iframe is navigated to an ad.** Rule 2 allows a script in the player iframe to set
   `location` to an ad page, which replaces the player. **Fix:** block iframe navigations to listed
   ad hosts. The block covers script navigations only, not server redirects, because the redirect
   hop may be the player's own CDN and `shouldInterceptRequest` never saw redirect hops before.
6. **The host refuses WebView.** It may detect the `; wv` user-agent token or the `X-Requested-With`
   header, neither of which Brave sends. There are no code changes for this (Umesh's decision 6).
   The "Desktop site" setting removes `; wv` and serves as a diagnostic (F.46).
   `X-Requested-With` can't be turned off, because androidx.webkit 1.15 cancelled its removal.

Ruled out or unlikely:
- **The player opening in a new tab.** Brave plays it inline.
- **Sandboxed iframes.** They behave the same in Brave.
- **WebView settings.** Cookies, autoplay, storage and mixed content are already right.
- **Pop-ups needing a user gesture.** WebView and Brave both require one.

**(a) Ad "pop-ups" the user sees**

1. **The "wants to open" dialog for ad domains.** A script-driven top-level navigation on a click
   has a gesture, so rule 6 asks, even for listed ad domains. **Fix:** a silent `AdDomain` block.
2. **"Blocked: <ad domain>" hints on every click.** Listed domains become silent. Unlisted
   cross-site pop-ups keep the hint (M5).
3. **Same-site script pop-ups replacing the page.** See b2.
4. **Visible in-page ad boxes.** Back already tries to close site pop-ups (M6). Hiding visible ads
   with element rules is **out of scope**.

## Out of scope

- Cosmetic, element-hiding ad filtering (EasyList-style rules) and visible-banner removal.
- Asking about clicked `target=_blank` links to other sites. Cross-site pop-ups stay a block with a
  hint (M5 rule 4).
- A per-site "allow ads on this site" switch. The global "Block ads" switch from M11 stays the
  escape hatch.
- User-agent changes and removing `X-Requested-With`.
- Changing the ad list source or `scripts/update-blocklist.sh`.
- Anything site-specific: no domain of desicinemas, Vidmoly or any other site appears in code or
  tests.
- New dependencies. None are needed.

## Technical approach

The data flow stays as it is: WebView callbacks → `NavigationGuard` (Android glue) →
`NavigationPolicy` / `AdBlocker` (pure, unit-tested) → `PolicyListener` (`PolicyUiState`) → Compose
dialog and hint. The changes:

1. **Ad-list-aware navigation policy.**
   - `NavigationGuard` computes `adHost = adBlockingEnabled && adBlocker.isBlocked(host,
     exemptDomains)` and passes it in `NavigationRequest`.
   - New `NavigationPolicy` rule right after the scheme rule: `adHost` → `Block(AdDomain)` for main
     frame, new window and redirects alike. Two exceptions:
     - a server redirect of the app's own home load (`loadSite`/`reloadSite`/`loadInSite`), so a
       saved site whose start URL redirects to a listed CDN still opens;
     - an iframe server redirect, so the iframe keeps today's behaviour for redirects (cause b5).
   - `AdDomain` blocks are silent: logged, no hint.
   - The rule follows the "Block ads" switch; with ads allowed, the M5 policy is unchanged.
   - `shouldOverrideUrlLoading` "may be called for subframes" (WebViewClient docs). The guard already
     receives iframe navigations; only rule 2 ignores them today.
2. **Pop-ups swallowed the way Brave appears to handle them** (causes b2 and b3).
   - In `onCreateWindow`, the guard reads `opener.hitTestResult` on the main thread. It is set by
     the last touch, and our pointer and D-pad OK both inject real touch events.
     - `SRC_ANCHOR_TYPE` carries the link's href in `extra`.
     - `SRC_IMAGE_ANCHOR_TYPE` only says "an image link was touched".
   - The captured pop-up URL is marked `fromLinkClick` in either case:
     - the URL matches the anchor href (pure `PopupLinkMatch.isLinkClick`), or
     - the hit was an image link.
   - New policy for a new window, after the ad rule:
     - Same site, from a link click → `Allow`, opened in place as today (5.2 keeps working). A
       pop-up of the page already showing is ignored (`PopupLinkMatch.isSamePage`).
     - Same site, not from a link click → `Block(ScriptPopUp)`, silent. The page stays.
     - Other site → `Block(PopUp)` with the hint, as today.
   - `PopupCatcher` keeps the swallowed window **open**:
     - After reading the first URL, the throwaway WebView is parked, not destroyed. JavaScript stays
       off, it is never attached, and every later navigation is cancelled without reporting again.
     - It is destroyed when the next pop-up arrives (at most one parked at a time), when the main
       frame starts a new document, on `release()`, or after `PARK_LIMIT_MS` (60 s).
     - The existing 3 s timeout still disposes a catcher that never captured a URL.
     - The page sees `w.closed === false`, and assignments to `w.location` go nowhere.
3. **Never-block list** (cause b1): `assets/blocklist/never-block.txt`, starting with
   `entitlements.jwplayer.com`. `AdBlocker` checks it first, matching the host and its parents. It is
   loaded with the block list in `AppContainer`.
4. **Click shield** (cause b4): `assets/js/click-shield.js`.
   - It is a document-start script in every frame (`"*"`, like the media agent). A `ClickShield`
     holder modelled on `PageZoom` installs it only while "Block ads" is on and switches it off with
     `ScriptHandler.remove()`.
   - It hides **invisible click catchers** with `display:none !important; pointer-events:none
     !important` and a `data-vwb-shielded` marker. It never removes nodes, because scripts may check
     that they exist.
   - An element counts as a catcher only if **all** of these hold:
     - it is an `<a href>` that is `target=_blank` or points to another origin, or it is an
       `<iframe>`;
     - its computed `position` is `fixed` or `absolute`;
     - it covers at least 50 % of the viewport, or at least 80 % of a visible `<video>`/`<iframe>`
       in the same document;
     - it is visually empty. For `<a>`: opacity ≤ 0.1, or a transparent background with no
       background image, no visible text and no sized `img`/`video`/`canvas`/`svg` descendant. For
       `<iframe>`: opacity ≤ 0.1 only (cross-origin content can't be inspected);
     - it doesn't contain a `<video>`.
   - It scans on `DOMContentLoaded` and on DOM mutations (debounced about 250 ms).
   - A capture-phase `click` listener handles a catcher that appeared since the last scan: it calls
     `preventDefault()` and `stopImmediatePropagation()` and hides the element. That click opens
     nothing, and the next click reaches the player.
   - Player control layers are `<div>`s and visible banners have content, so neither is touched.
   - Style follows the media agent: an IIFE, natives captured first, no globals.
5. **Debug diagnostics** (debug builds only, tag `VWB-Policy`):
   - `ad-blocked <host>`, logged the first time per page (a concurrent set, cleared in
     `onPageStarted`);
   - every navigation decision with frame type and reason, for example `iframe allow <url>` or
     `blocked AdDomain (iframe) <url>`;
   - every pop-up and what happened to it: `popup <url> link=<bool> -> opened in place | swallowed
     ScriptPopUp | blocked PopUp | ignored same page`.

   With this, the TV session (F.49) shows what actually happens on the failing page.

## Steps

### 1. Policy: `AdDomain`, `ScriptPopUp`, link-click pop-ups (pure)

- `browser/policy/NavigationPolicy.kt`:
  - New `BlockReason.AdDomain` (a listed ad host, silent) and `BlockReason.ScriptPopUp` (a same-site
    pop-up a script opened, not a clicked link; silent).
  - New `NavigationRequest` fields:
    - `adHost: Boolean = false` (computed by the guard);
    - `homeLoad: Boolean = false` (a load of the user's own site is redirecting);
    - `fromLinkClick: Boolean = false`.
  - New rule 1b, after the scheme check:
    `if (adHost && !(isRedirect && (homeLoad || !isMainFrame && !fromNewWindow))) → Block(AdDomain, domain)`.
  - Rule 3 for new windows: same site with `fromLinkClick` → `Allow`; same site without it →
    `Block(ScriptPopUp, domain)`.
  - Update the rule list in the KDoc.
- New `browser/policy/PopupLinkMatch.kt` (pure):
  - `isLinkClick(popupUrl, anchorHref)`;
  - `isSamePage(popupUrl, currentUrl)`.

  Both normalize the same way: http(s) only, lowercase scheme and host, fragment dropped, an empty
  path treated as `/`.
- Tests:
  - `NavigationPolicyTest`: add `adHost`/`homeLoad`/`linkClick` columns and these rows:
    - a main-frame gesture to an ad → `Block(AdDomain)` (it was `Ask`);
    - a new window to an ad → `Block(AdDomain)`;
    - an iframe script navigation to an ad → `Block(AdDomain)`;
    - an iframe redirect to an ad host → `Allow`;
    - an iframe to a non-ad host → `Allow`;
    - a trusted non-home redirect to an ad → `Block(AdDomain)`;
    - a home-load redirect to an ad host → `Allow`;
    - a non-http ad URL → `UnsupportedScheme`;
    - a same-site new window with a link click → `Allow`;
    - a same-site new window without one → `Block(ScriptPopUp)`;
    - an allowlisted new window: the same two cases;
    - a cross-site new window, link or not → `Block(PopUp)`.

    Update existing rows that assumed every same-site new window is `Allow`: give them `linkClick =
    true`, so the meaning stays the same.
  - New `PopupLinkMatchTest`: equal URLs, fragment ignored, trailing slash, host case, null anchor,
    `javascript:` anchor, different query → false, null current URL.
- Check: `./gradlew test`.

### 2. Guard: ad check and silent blocks

- `NavigationGuard.kt`:
  - Add a private `isAdHost(url)`: `UrlParts.parse` for the host, then `adBlockingEnabled &&
    adBlockerHolder.adBlocker?.isBlocked(host, exemptDomains) == true`.
  - Use it in `shouldOverride`, which now covers iframes too, and in `onNewWindowUrl`.
  - `homeLoad = trustedLoad?.isHome == true`.
  - `onBlockedDecision`: for `AdDomain` and `ScriptPopUp`, only `debugLog`, with no
    `listener.onBlocked`.
- Check: the unit tests from step 1; the UI tests in step 7 cover the wiring.

### 3. Pop-ups: hit test, same-page ignore, parked window

- `NavigationGuard.onCreateWindow`:
  - Before `popupCatcher.catchWindow`, read `opener.hitTestResult`. Store `pendingAnchorHref`
    (`extra` for `SRC_ANCHOR_TYPE`) and `pendingImageLink` (`type == SRC_IMAGE_ANCHOR_TYPE`).
  - In `onNewWindowUrl`: `fromLinkClick = pendingImageLink || PopupLinkMatch.isLinkClick(url,
    pendingAnchorHref)`. Clear both fields, then decide.
  - On `Allow`, if `PopupLinkMatch.isSamePage(url, webView?.url)`, only log ("ignored same page").
    Otherwise use `loadTrusted` as today.
  - Debug-log every pop-up outcome (approach §5).
  - In `onPageStarted`, call `popupCatcher.releaseParked()`.
- `PopupCatcher.kt`:
  - After `capture`, call `park()` instead of `dispose()`. Parking removes the 3 s timeout and
    schedules `PARK_LIMIT_MS = 60_000` disposal. The `Catch` client keeps returning true from
    `shouldOverrideUrlLoading` and ignores `onPageStarted` once captured.
  - `catchWindow` still disposes the previous catcher or parked window first.
  - Add `releaseParked()`. `release()` disposes everything.
  - Update the class KDoc: why the window is kept open (scripts that check `w.closed` would
    otherwise re-arm their click overlay).
- No JVM test (WebView classes). Covered by UI test 6.
- Check: `./gradlew assembleDebug lint test`.

### 4. Never-block list

- New asset `app/src/main/assets/blocklist/never-block.txt`, in the same format as the block list.
  The header explains why each entry is there. First entry: `entitlements.jwplayer.com`.
- `AdBlocker.kt`:
  - `AdBlocker(domains, neverBlock: Set<String> = emptySet())`.
  - `isBlocked` returns false first if any of `hostAndParents(host)` is in `neverBlock`.
  - `parse(reader, expectedSize, neverBlock)`, plus a `parseList(reader)` helper.
- `AppContainer.loadAdBlocklist`: read the file. If it is missing, log it and use an empty set; it
  must not break loading. Pass the set to `parse`.
- `AdBlockerTest`:
  - a never-block host isn't blocked even when listed;
  - its subdomain isn't blocked;
  - a sibling on the same listed parent is still blocked;
  - the default keeps the old behaviour.
- Check: `./gradlew test`.

### 5. Debug diagnostics

- `NavigationGuard`:
  - `blockedHostsOnPage = ConcurrentHashMap.newKeySet<String>()`. In `shouldBlockRequest`, when
    `blocked && BuildConfig.DEBUG && blockedHostsOnPage.add(host)`, log `ad-blocked $host`. Clear
    the set in `onPageStarted`.
  - In `shouldOverride`, debug-log every decision with `main`/`iframe` and the reason, including
    allowed iframe navigations, which show the player host.
- Every log goes inside `BuildConfig.DEBUG` / `debugLog {}`, so release builds do no string
  building.
- Check: `./gradlew assembleDebug lint`.

### 6. Click shield

- New `app/src/main/assets/js/click-shield.js`, implementing approach §4. Header comment: what it
  hides, what it never touches, every frame. It must work at document start: observe `document` and
  scan on `DOMContentLoaded`.
- New `browser/ClickShield.kt`, modelled on `PageZoom`:
  - `setEnabled(webView, enabled)` adds the document-start script with `setOf("*")` when enabled
    and `DOCUMENT_START_SCRIPT` is supported, and removes the handler when disabled. It is
    idempotent.
  - `release()`.
  - No `evaluateJavascript`. The change applies from the next load, like the ad list.
- `PageScripts.kt`: add `val clickShield by lazy { read("js/click-shield.js") }`, a raw script.
- `ui/BrowserScreen.kt`:
  - `remember(creationAttempt) { ClickShield(pageScripts) }`.
  - Call `setEnabled(webView, browserSettings.adBlocking)` right after the WebView is created, before
    the first load, and again from the existing `SideEffect`.
  - Call `release()` next to `pageZoom.release()`.
- `PageScriptsTest`: the asset path resolves through the fake reader.
- Check: `./gradlew assembleDebug lint test`.

### 7. UI tests with local fixtures

- `ui/UiTags.kt`: add `LEAVE_SITE_DIALOG` and `POLICY_HINT`. Apply them in `PolicyUi.kt` on the
  dialog's root `Box` and on the hint `Text`.
- `BrowserTestHarness`: add `useTestAdList(vararg domains)`. It waits until
  `container.adBlockerHolder.adBlocker != null`, so the real async load can't overwrite the test
  list, then sets `AdBlocker(domains.toSet())`. The `.test` hosts never resolve, so nothing reaches
  the network.
- New fixtures in `app/src/androidTest/assets/fixtures/`. Each `<title>` equals the file name, and
  all links point at `*.test`.
  - `ad-nav.html`:
    - `#adNav` is a button that sets `location.href='https://ads.test/landing'`;
    - `#otherLink` is `<a href="https://other.test/page">`.
  - `ad-popup.html`:
    - `#blankLink` is `<a target="_blank" href="https://other.test/watch">`;
    - `#openBtn` calls `window.open('https://popup.test/ad')`;
    - `#adBlank` is `<a target="_blank" href="https://ads.test/x">`;
    - `#keepBtn` runs `var w = window.open('https://popup.test/keep'); setTimeout(function () {
      document.title = 'closed:' + (w === null ? 'null' : w.closed); }, 1500)`.
  - `ad-iframe-nav.html`: an iframe with `srcdoc` `<body data-marker="player">` whose script sets
    `location.href='https://ads.test/x'` after 300 ms.
  - `click-shield.html`:
    - `#player`: a 640×360 `div` with a `<video>` and a transparent full-size `div.controls`;
    - `#catcher`: a fixed full-viewport transparent `<a target="_blank" href="https://ads.test/x">`;
    - `#banner`: a fixed visible `<a>` with an opaque background and text;
    - a script appends a transparent `#lateCatcher` after 500 ms.
- New `AdDefenceTest : BrowserTestHarness`. It uses D-pad mode (`launchOnSite(navigationMode =
  NavigationMode.DPad)`), so OK is a real native tap with a gesture and a hit-test result, then
  `useTestAdList("ads.test")` and `loadFixture(...)`.
  1. `adNavigationIsBlockedWithoutAsking`: OK on `#adNav`, wait 1 s. Expect no dialog, no hint, and
     the title unchanged.
  2. `crossSiteLinkStillAsks` (control): OK on `#otherLink` shows the dialog. Back closes it, and the
     page is unchanged.
  3. `crossSiteTargetBlankIsBlockedWithHint`: OK on `#blankLink` shows no dialog, and the hint
     contains `other.test`.
  4. `scriptPopupIsBlockedWithHint`: OK on `#openBtn` shows no dialog, and the hint contains
     `popup.test`.
  5. `adTargetBlankIsSilent`: OK on `#adBlank` shows no dialog and no hint.
  6. `swallowedPopupStaysOpen`: OK on `#keepBtn`, then wait until the title is `closed:false`.
  7. `iframeCannotBeNavigatedToAnAd`: after 1.5 s, the iframe's `contentDocument.body.dataset.marker
     == 'player'` (the `srcdoc` frame is same-origin, so the parent can read it).
  8. `clickShieldHidesInvisibleCatchersOnly`: `#catcher` and `#lateCatcher` get `data-vwb-shielded`
     and computed `pointer-events: none`. `#banner`, `div.controls` and the `<video>` are untouched.
  9. `clickShieldOffWhenAdsAllowed`: set Block ads off before launch. After loading, `#catcher` has
     no marker after 1 s.

  Same-site pop-up cases can't be built in the harness: the fixture origin isn't home, because the
  site URL is about:blank. Unit tests cover them, plus F.47 and F.48.
- Check: `./gradlew connectedDebugAndroidTest` on `TV_API_31`, including the full existing suite.

### 8. Docs

- `docs/TESTING.md`:
  - Add a `## Bug fixes` section at the end if it is missing. If another fix branch already added
    one, append to it.
  - Add the subsection below.
  - Notes on existing cases:
    - **5.1:** "the click shield and the parked pop-up may make the first click play";
    - **5.2:** "a same-site pop-up opens in place only from a clicked link; script pop-ups are
      swallowed (F.47–F.48)".
- `docs/PROGRESS.md`: add a `## Fixes after the milestones` list after the Checklist if it is
  missing, with the line below.
- `README.md`: update only if it describes the pop-up rules.

## docs/TESTING.md: section to add

```markdown
## Bug fixes

### Ad pop-ups and video playback on embed-player sites (fix/ad-popups-video-playback)

Debug build. Keep `adb logcat -s VWB-Policy VWB-Media` running. Use a movie page on desicinemas.pk
(or any similar site with an embedded third-party player). Brave on the same page is the reference.

| # | Steps | Expected result |
|---|-------|-----------------|
| F.40 | Open a movie page, pick a player option (e.g. "Option 01") and press WATCH ONLINE. | The player appears inline on the same page, like in Brave. The page is not replaced or reloaded and no "wants to open" dialog appears. |
| F.41 | Click the player's play button (first click), then again if needed. | The video starts on the first or second click and keeps playing. The player area never turns into an ad page or a blank frame. Logcat shows any pop-up as `swallowed ScriptPopUp` or `blocked PopUp`/`AdDomain`. |
| F.42 | With the video playing, go full screen; use OK/Play-Pause, Left/Right, Back. | Same as 4.6-4.14: plays full screen, the remote controls it, Back leaves full screen. |
| F.43 | On the movie page, click several empty areas, the logo and the player border. | The page stays. No ad page and no "wants to open" dialog for ad domains. At most a "Blocked: <domain>" hint for unlisted cross-site pop-ups. |
| F.44 | If a visible in-page ad box (banner, interstitial, "allow notifications") covers the page, press Back once. | Back closes it (M6 close-modal). If it doesn't, note what the box looks like; visible-ad hiding is a separate feature. |
| F.45 | If F.41 failed: Settings > Block ads off, reload the movie page (menu > Refresh), try to play. Turn Block ads back on afterwards. | If the video plays with Block ads off, the ad list blocks something the player needs: copy the `ad-blocked <host>` lines from the failing run for never-block.txt. |
| F.46 | If F.41 failed with Block ads off too: Settings > Desktop site on, reload, try to play. Turn it off afterwards. | If it plays now, the host refuses WebView's mobile user agent; report it (follow-up decision). |
| F.47 | On your home site, click a same-site link that opens in a new tab (5.2). | It opens in place with no hint; Back returns. |
| F.48 | On a page of your home site whose ads open a same-site page on click (or a site that "opens itself in a new tab"), click once. | The page stays; nothing reloads. Logcat: `swallowed ScriptPopUp` or `ignored same page`. |
| F.49 | During F.40-F.43, read logcat. | `iframe allow <player url>` shows the player host; `ad-blocked <host>` lists each blocked host once per page; `popup … ->` lines show what happened to each pop-up. Save the log if anything still fails. |
| F.50 | On the w3schools `window.open` demo and `target=_blank` demo (M5 notes), click "Try it". | Both are blocked with the "Blocked: <domain>" hint; no dialog (5.3 unchanged). |
| F.51 | Open the cross-origin iframe test page (4.18) and play its video. | It plays; nothing on the player is hidden. |
| F.52 | Browse a normal site for a few minutes with Block ads on (menus, search, a login). | Nothing that worked before is hidden or unclickable. |
```

## docs/PROGRESS.md: line to add

```markdown
## Fixes after the milestones

- Ad pop-ups and inline video playback on embed-player sites (bug report: desicinemas.pk): ad-list-aware navigation policy (silent, iframes included), script pop-ups swallowed with the window kept "open" instead of replacing the page, never-block list for player infrastructure, click shield for invisible overlays, debug block logs. Plan: [plans/fix-ad-popups-video-playback.md](plans/fix-ad-popups-video-playback.md)
```

## Risks and open questions

1. **DECISION NEEDED (new, 7): same-site pop-ups that a script opened.** M5 loads every same-site
   pop-up in place.
   - **Recommended:** open in place only when the pop-up is the link the user clicked (hit test, any
     image link counts). Swallow script pop-ups silently, and ignore a pop-up of the current page.
     This keeps the video page when ad scripts `window.open` a same-site URL on the first click,
     which is the most likely difference from Brave after over-blocking.
   - Option B: keep M5 (all same-site pop-ups open in place) and only ignore same-page pop-ups.
     This is simpler, but an ad's same-site pop-up still replaces the player page.
   - Cost of A: a same-site `target=_blank` link whose hit test is missed (rare, e.g. a script that
     calls `window.open` from a non-link button for real navigation) does nothing instead of
     opening. The F.49 log shows such cases.
2. **Parked pop-up window.** One detached WebView with JS off lives up to 60 s or until the next
   page. That is small, but it is the same renderer. `onRenderProcessGone` in `Catch` already
   handles a renderer crash. If a page opens pop-ups in a loop on every click, each new one replaces
   the parked one, so there is never more than one.
3. **Whether the page actually checks `w.closed`.** This is not proven for this site. Parking is
   cheap and is the behaviour pages expect, and UI test 6 checks it.
4. **`shouldOverrideUrlLoading` for iframes** "may" be called. UI test 7 confirms the common case. A
   frame that loads a listed host without the callback still gets an empty document, as today.
5. **Over-blocking stays possible beyond `entitlements.jwplayer.com`.** The never-block list grows
   only from F.45/F.49 evidence. Until then, Block ads off (Settings) is the workaround.
6. **Click shield false positives.** A site with a deliberately transparent full-page link (rare)
   would lose it. Block ads off restores it.
7. **Hit-test reliability.** A stale result can only *miss* a match, which swallows a same-site
   pop-up (see 1). It never opens a script pop-up, because a non-image match needs the exact href.
8. **No proof that the site follows these patterns.** The research could not see scripts. If
   F.40-F.43 still fail, the F.49 log decides the next step.

## Done when

- [ ] Navigations, pop-ups and non-home redirects to listed ad domains are blocked silently while
      Block ads is on. Iframe script navigations to listed hosts are blocked too; iframe redirects
      and home-load redirects are not. With Block ads off, the M5 policy is unchanged.
- [ ] A same-site pop-up opens in place only from a clicked link. Script pop-ups are swallowed
      silently, a same-page pop-up is ignored, and cross-site pop-ups are still blocked with a hint.
      No pop-up ever asks.
- [ ] A swallowed pop-up stays "open" for the page (`w.closed === false`) until the next pop-up, the
      next page or 60 s.
- [ ] `never-block.txt` exists, and its hosts and their subdomains are never blocked.
- [ ] `click-shield.js` hides only invisible positioned `<a>`/`<iframe>` catchers, in every frame,
      only while Block ads is on.
- [ ] Debug logcat shows `ad-blocked <host>`, each policy decision with its frame type, and each
      pop-up outcome. Release builds log nothing new.
- [ ] Unit tests (NavigationPolicyTest, PopupLinkMatchTest, AdBlockerTest, PageScriptsTest) and
      AdDefenceTest 1-9 pass, and the full existing suite passes on TV_API_31 with local fixtures
      only.
- [ ] `./gradlew assembleDebug lint test` passes.
- [ ] docs/TESTING.md has the Bug fixes section with F.40-F.52 and the notes on 5.1 and 5.2.
      docs/PROGRESS.md has the "Fixes after the milestones" line.
- [ ] No site-specific code, no new dependencies, no Room, signing, secrets or release changes.
