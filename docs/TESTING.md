# Manual TV test plan

Manual test cases to run on the TV (TCL 55QM5K, Google TV, Android TV OS 12) before release.
Automated checks (`./gradlew assembleDebug lint test`) run on every change and in CI; this file
covers what only a real TV and remote can verify.

## Setup

- Install the debug build from Android Studio, or with `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
- Package names: release `com.umuieme.videowebbrowser`, debug `com.umuieme.videowebbrowser.debug`.
  Commands in the older sections use the release id; add `.debug` when testing a debug build.
- Reset to first-run state: `adb shell pm clear com.umuieme.videowebbrowser` (add `.debug` for debug).
- Logcat (debug builds): `adb logcat -s VWB-Calibration`, or in Android Studio `package:mine tag:VWB-Calibration`.

---

## Milestone 1: Skeleton

| # | Steps | Expected result |
|---|-------|-----------------|
| 1.1 | Open the Google TV home screen and go to Apps. | The app is listed, with its banner (not a generic icon). |
| 1.2 | Launch the app from the launcher. | The app opens in landscape with no white flash. |

## Milestone 2: First-run setup, full-screen WebView, settings

### First run and setup screen

| # | Steps | Expected result |
|---|-------|-----------------|
| 2.1 | `pm clear`, then launch the app. | "Choose your website" screen. The URL box has a highlighted border and shows "Press OK to type". The keyboard is **not** open. *Superseded by 8.1-8.10 (first run is now onboarding).* |
| 2.2 | From 2.1, press Down, then Up. | Focus moves to "Open", then back to the URL box. The keyboard never opens by itself. *Superseded by 8.1-8.10.* |
| 2.3 | With the URL box focused, press OK. | The on-screen keyboard opens with a URL layout. *Superseded by 8.5.* |
| 2.4 | Type `example.com` and press the keyboard's Go/Done key. | The keyboard closes and the site opens full screen. *Superseded by 8.7.* |
| 2.5 | During 2.4, watch the top of the screen. | A thin coloured progress bar appears while the page loads, then disappears. Background stays black (no white flash). *Superseded by 8.7.* |
| 2.6 | While typing, press Back once, then Back again. | First Back closes the keyboard (text kept). Second Back leaves the field; the box stays highlighted. *Superseded by 8.5.* |
| 2.7 | While typing with the keyboard closed (after one Back), press OK. | The keyboard reopens. *Superseded by 8.5.* |
| 2.8 | Type a URL, press Back to close the keyboard, press Down and then OK on "Open". | The site opens. *Superseded by 8.7.* |

### Invalid input

| # | Steps | Expected result |
|---|-------|-----------------|
| 2.9 | Leave the box empty and press "Open". | Red message: "Enter a website address." *Superseded by 8.6.* |
| 2.10 | Enter `youtube` and submit. | "That doesn't look like a website address…" *Superseded by 8.6.* |
| 2.11 | Enter `ftp://example.com` and submit. | "Only http and https addresses are supported." *Superseded by 8.6.* |
| 2.12 | After any error, type one more character. | The error disappears. *Superseded by 8.6.* |
| 2.13 | Enter `  example.com  ` (spaces around it) and submit. | Accepted and opens `https://example.com`. *Superseded by 8.7.* |

### Relaunch and lifecycle

| # | Steps | Expected result |
|---|-------|-----------------|
| 2.14 | With a site open, press Home, wait a few seconds, reopen the app. | Same page, same scroll position, no reload. |
| 2.15 | Play a video, press Home. | Audio and video stop. |
| 2.16 | Force-stop the app (Settings › Apps), then launch it. | The saved site opens directly; no setup screen. |
| 2.17 | Look at the screen edges while browsing. | No status or navigation bars; the page uses the full screen. |

### Errors

| # | Steps | Expected result |
|---|-------|-----------------|
| 2.18 | Turn off Wi-Fi, force-stop and relaunch the app. | "Couldn't load this page" with a `net::ERR_…` detail; "Retry" is focused. |
| 2.19 | Turn Wi-Fi back on and press Retry. | The page loads normally. |
| 2.20 | `pm clear`, set up `https://nothing.invalid`. | The error panel appears (`net::ERR_NAME_NOT_RESOLVED`). |
| 2.20a | On that error panel, press Right. | Focus moves from Retry to "Change site". |
| 2.20b | Press OK on "Change site". | The setup screen opens with `https://nothing.invalid` already in the field. *Superseded by 8.30-8.34 (Change site is now Home and the site editor).* |
| 2.20c | Press Back on that setup screen (keyboard closed, not editing). | Returns to the browser, which tries the saved URL again (error panel again). *Superseded by 8.30-8.34.* |
| 2.20d | Open "Change site" again, enter a working URL and press Open. Then force-stop and relaunch. | The new site loads, and it is still the one opened after the relaunch. *Superseded by 8.30-8.34.* |
| 2.20e | Open "Change site", press OK on the field, press Back once, then Back again. | The first Back closes the keyboard / stops editing; the second returns to the browser. *Superseded by 8.30-8.34.* |
| 2.20f | Change site to `https://expired.badssl.com`. | "Couldn't load this page" with "…certificate isn't valid for the TV's current date…"; no black screen, and the page is never shown. |
| 2.20g | Change site to `https://untrusted-root.badssl.com`. | Error panel with "…certificate isn't trusted…". |
| 2.21 | (Optional, emulator only) Disable "Android System WebView" and launch. | "Web browser component unavailable" with Retry; no crash. |

### Back (basic history and exit; the full Back chain is tested in Milestone 6)

| # | Steps | Expected result |
|---|-------|-----------------|
| 2.22 | Open a link on the site, then press Back. | Returns to the previous page. |
| 2.23 | On the first page, press Back once. | Toast: "Press Back again to exit". The app stays open. *Superseded by 8.16 (exit is now a double Back on Home).* |
| 2.24 | Press Back twice within 2 seconds. | The app exits. *Superseded by 8.16.* |
| 2.25 | Press Back once, wait more than 2 seconds, press Back once. | Toast shown again; the app does not exit. *Superseded by 8.16.* |

### Calibration log (debug build)

| # | Steps | Expected result |
|---|-------|-----------------|
| 2.26 | With the Logcat filter above, load any page. | A line like `{"innerWidth":…,"innerHeight":…,"devicePixelRatio":…} url=…` per page load. Note the values for Milestone 3. |

## Milestone 3: Pointer mode

Notes:
- Use the physical remote. Key events from `adb shell input keyevent` carry the virtual-keyboard
  device id, which the app deliberately passes through, so they don't move the pointer.
- Long-press OK toggles scroll mode (tested in Milestone 6).
- Good test pages: a site with a CSS hover menu (most news/shop sites), a video page whose player
  hides its controls until hovered, and a page with a search box.

### Movement

| # | Steps | Expected result |
|---|-------|-----------------|
| 3.1 | Open the site and wait for it to load. | A white arrow pointer with a dark outline is in the centre of the screen. Easy to see from the couch. |
| 3.2 | Tap Right once quickly (press and release). | The pointer moves a tiny step (about the width of the arrow's tail). Several taps give precise small steps. |
| 3.3 | Hold Right for about 2 seconds. | After a short pause the pointer starts slowly, speeds up smoothly over about a second, then glides fast. No stutter. |
| 3.4 | Hold Left, Up and Down in turn. | Same behaviour in every direction. |
| 3.5 | Hold Up, then press and hold Right as well. | The pointer moves diagonally up-right at the same speed as a straight move. **Remote limitation:** many TV remotes report only one key at a time; if the pointer just switches to moving right, that is the remote, not the app. |
| 3.6 | Hold an arrow until the pointer reaches the screen edge; keep holding. | The pointer stops with its tip at the edge and never leaves the screen. (Since Milestone 6 the page also scrolls in that direction; see 6.13.) |
| 3.7 | Hold an arrow, then release it. | The pointer stops immediately; it does not drift. |
| 3.8 | Hold an arrow and press Home while holding; release; reopen the app. | The pointer is not moving on return. |

### Click and hover

| # | Steps | Expected result |
|---|-------|-----------------|
| 3.9 | Move the pointer onto a link and press OK. | A short white ring pulses at the tip and the link opens. |
| 3.10 | Move the pointer over a menu that opens on mouse hover. | The menu opens while the pointer is over it, without pressing OK. |
| 3.11 | On a video page, move the pointer over the paused player. | The player's controls appear. |
| 3.12 | Click the player's play button (or the video itself). | The video starts playing, with sound. |
| 3.13 | Click the site's fullscreen button on the player, if it has one. | The video goes full screen (details in Milestone 4). |
| 3.14 | Click a text field (e.g. the search box). | The on-screen keyboard opens. |
| 3.15 | Type a word with the keyboard and submit (Go/Search key). | The text appears in the field and the search runs. |
| 3.16 | With the keyboard open, use the arrows. | The arrows move within the keyboard, not the pointer. |
| 3.17 | Press Back to close the keyboard, then move the pointer and click the field again. | The pointer moves normally after the keyboard closes; clicking reopens the keyboard. |
| 3.18 | Hold OK for about 1 second, then release. | No click happens; scroll mode starts (ring around the pointer, see 6.1). Press OK to leave it. |
| 3.19 | Click a link and wait for the new page to load. | The pointer is still where it was before the page changed (not re-centred). |

### Auto-hide

| # | Steps | Expected result |
|---|-------|-----------------|
| 3.20 | Leave the remote alone for 5 seconds. | The pointer fades out smoothly. Any open hover menu stays open. |
| 3.21 | After 3.20, press any arrow. | The pointer reappears instantly at the same place and moves. |
| 3.22 | After 3.20, press OK once. | The pointer reappears but nothing is clicked. A second OK clicks. |
| 3.23 | Keep holding an arrow for longer than 5 seconds. | The pointer never fades while moving. |

### Other screens keep normal focus navigation

| # | Steps | Expected result |
|---|-------|-----------------|
| 3.24 | `pm clear`, launch the app. | Setup screen: no pointer; Up/Down move focus between the URL box and "Open" as in 2.2. |
| 3.25 | On the setup screen, highlight "Open" with a valid URL and press OK. | The site opens; the OK release does **not** click anything on the new page. |
| 3.26 | Trigger a load error (as in 2.18). | Error panel with no pointer; Retry is focused and OK presses it. |
| 3.27 | After Retry succeeds. | The pointer is back, at the position it had before the error. |
| 3.28 | On any page without a popup, press Back. | Back behaves exactly as in 2.22–2.25. |

## Milestone 4: Video playback

Notes:
- Use the physical remote (see Milestone 3 notes about `adb shell input`).
- Debug log of which path handled a media command: `adb logcat -s VWB-Media`. Lines look like
  `TogglePlay -> Agent (fullscreen=true)`; `NativeKeys` = key fallback, `PassThrough` = key left to the page.
  The first line after launch says whether the agent was installed or is unsupported by this WebView.
- Test pages:
  - **Plain HTML5 video (same origin):** `https://www.w3schools.com/html/html5_video.asp`
  - **Cross-origin iframe player:** `https://www.w3schools.com/html/html_youtube.asp` (embedded YouTube), or any news article with an embedded YouTube/Vimeo player.
  - **DRM (Widevine):** `https://shaka-player-demo.appspot.com`, pick a Widevine asset (e.g. "Angel One (multicodec, multilingual, Widevine)").
  - **Your own site** (the one set at first run): repeat the full-screen and key tests there.

### Enter and exit full screen

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.1 | On a video page, start the video and click the player's full-screen button with the pointer. | The video fills the screen, no system bars. The pointer disappears. The video does **not** pause when you release OK. |
| 4.2 | In full screen, press Back. | Full screen closes; the page is shown as before, the pointer works, the page did not navigate back. |
| 4.3 | Enter full screen again, move the pointer over the video (Up), click the player's exit-full-screen button. | Full screen closes. Arrows move the pointer normally afterwards. |
| 4.4 | Enter and exit full screen five times quickly (button, Back, button, Back...). | No black screen, no frozen video, no crash. After the last exit the page responds normally. |
| 4.5 | On the page (not full screen), press Back. | Normal browsing Back (history / "Press Back again to exit"), as in 2.22–2.25. |

### Video control in full screen

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.6 | In full screen, press OK. | The video pauses; the OSD at the bottom shows "❚❚ Paused" and current / total time. Press OK again: plays, OSD shows "▶ Playing". |
| 4.7 | Press Right once. | Jumps forward about 10 s; OSD shows "+10 s" and the new time. |
| 4.8 | Press Left once. | Jumps back about 10 s; OSD shows "−10 s". |
| 4.9 | Hold Right for about 4 seconds, then release. | Steps of 10 s every ~0.4 s, then after ~2 s steps of 30 s. The OSD total keeps growing ("+40 s", "+70 s"...). Seeking stops immediately on release. |
| 4.10 | Leave the remote alone after an action. | The OSD disappears after about 2 s. It never steals focus (OK still toggles play right after it shows). |

### Pointer over the full-screen video

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.11 | In full screen, press Up (or Down). | The pointer appears where it was; the player shows its controls. *The pointer also returns to video control by itself when it fades, see F.5.* |
| 4.12 | Move the pointer to the player's settings/CC button and click; change subtitles or quality. | The menus open and the change applies. Arrows move the pointer (they do not seek) while it is shown. *The pointer also returns to video control by itself when it fades, see F.5.* |
| 4.13 | Press Back once. | The pointer hides; you're back in video control (OK = play/pause, Left/Right = seek). Full screen stays. *The pointer also returns to video control by itself when it fades, see F.5.* |
| 4.14 | Press Back again. | Full screen closes. |

### Media keys

If your remote has no separate media keys, a Bluetooth keyboard or the Google TV phone remote app with a play/pause button works too.

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.15 | On a page with a playing inline (not full-screen) video, press Play/Pause. | The video pauses, OSD shows "❚❚ Paused" and the time. Press again: plays. |
| 4.16 | In full screen, press Play/Pause, then (if available) Fast-forward and Rewind. | Play/pause toggles; FF/Rewind seek ±10 s with OSD. |
| 4.17 | (If available) With the video playing press Play: nothing changes. Press Pause twice. | Play never pauses; Pause never resumes a paused video. |

### Cross-origin iframe

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.18 | Open the iframe test page; start the embedded video by clicking it. | It plays. |
| 4.19 | Press Play/Pause (inline). | The embedded video pauses and resumes; OSD shows time / duration. Logcat shows `-> Agent`. |
| 4.20 | Click the embedded player's full-screen button; test OK, Left/Right, Up + Back, Back. | Same behaviour as 4.6–4.14. |

### Page without video (fallback)

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.21 | On a page with no video (e.g. `https://example.com`), press Play/Pause. | Nothing happens: no scrolling, no OSD, no crash. Logcat shows `-> PassThrough`. |
| 4.22 | On a page with a long article and no video, press Play/Pause several times. | The page does **not** scroll. |

### Screen stays on only while playing

Set the TV's screensaver to its shortest delay first (Settings › System › Ambient mode / Screensaver › Start after). To check without waiting: `adb shell dumpsys window windows | grep -E "mCurrentFocus|KEEP_SCREEN_ON"`.

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.23 | Play a video (inline or full screen) longer than the screensaver delay; don't touch the remote. | The screensaver never starts. `dumpsys` shows `KEEP_SCREEN_ON` for the app's window. |
| 4.24 | Pause the video and wait past the delay. | The screensaver starts normally. `KEEP_SCREEN_ON` is gone while paused. |
| 4.25 | Let a video play to its end and wait. | The screensaver starts after the delay. |

### DRM

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.26 | On the Shaka demo, play a Widevine asset. | It plays (no "permission" or EME error). Expect limited resolution: WebView normally gets software Widevine (L3), so commercial services usually cap at SD–720p and may refuse some titles. |
| 4.27 | Open a page that asks for the camera or microphone (e.g. `https://webcamtests.com`). | Access is denied silently; the app does not crash or show a prompt. |

### Renderer crash (optional, emulator only)

| # | Steps | Expected result |
|---|-------|-----------------|
| 4.28 | With a page open on an emulator: `adb root`, then `adb shell pkill -f sandboxed_process`. | "This page stopped working" with Retry focused; the app does not crash. Retry loads the page in a new WebView. |

## Milestone 5: Navigation policy and ad blocking

Notes:
- Policy decisions (debug build): `adb logcat -s VWB-Policy`. Lines look like
  `blocked NoGesture: https://…`, `blocked PopUp: …`, `blocked UnsupportedScheme: intent://…`.
- Ad blocking (debug build): `adb logcat -s VWB-AdBlock`. At launch: `Loaded 76104 ad domains in … ms`.
  After each page: `blocked N ad requests on <url>` (in the `VWB-Policy` tag).
- "Home site" below means the site set at first run. Reset the allowlist with `pm clear` (this also
  clears the home site).
- Handy pages for the generic cases: `https://www.w3schools.com/jsref/tryit.asp?filename=tryjsref_win_open`
  (window.open on click), `https://www.w3schools.com/tags/tryit.asp?filename=tryhtml_a_target`
  (target=_blank), and any page with an `intent://` or Play Store link.

### Pop-ups

| # | Steps | Expected result |
|---|-------|-----------------|
| 5.1 | On a video page of the home site whose first click opens an ad pop-up, click the play button. | No new page appears; the video page stays. Hint at the top: "Blocked: <ad domain>" for about 2.5 s. Logcat: `blocked PopUp`. A second click plays the video. The click shield and the parked pop-up may make the first click play. |
| 5.2 | Click a link on the home site that opens in a new tab (target=_blank) to another page **of the same site**. | The page opens in place of the current one (no hint). Back returns to the previous page. A same-site pop-up opens in place only from a clicked link; script pop-ups are swallowed (F.47-F.48). |
| 5.3 | On the w3schools window.open demo, click "Try it" (it opens a cross-site page). | Nothing opens; hint "Blocked: w3schools.com" (or the target's domain). No question is asked for pop-ups. |
| 5.4 | Leave a page open that tries to open pop-ups on a timer (many ad-heavy sites do). | Nothing ever opens and no hint appears (WebView drops script-only pop-ups before the app sees them). |

### Redirects

| # | Steps | Expected result |
|---|-------|-----------------|
| 5.5 | On a page of the home site that redirects to an ad by script after a few seconds (no click), wait. | The page stays; hint "Blocked: <domain>". Logcat: `blocked NoGesture`. |
| 5.6 | Click a home-site link that goes through a cross-site tracking redirect (link → `tracker.example` → target). | The redirect hop is blocked with a hint (`blocked Redirect`), or the dialog asks about the first hop's domain (5.8). Never lands silently on another site. |
| 5.7 | Set the home URL to a site that redirects to another domain on load (e.g. `http://` → `https://www.` of a different TLD), relaunch. | The site loads normally (trusted redirect of the app's own load), and links within the landed site open without asking. |

### Ask before leaving the site

| # | Steps | Expected result |
|---|-------|-----------------|
| 5.8 | Click a link to another site (e.g. a "Contact us on Facebook" link). | Dialog: "facebook.com wants to open" with Allow once / Always allow / Block. **Block** is focused. The pointer disappears while the dialog is open. |
| 5.9 | In the dialog, press Left/Right several times. | Focus moves between the three buttons; arrows don't move a pointer or reach the page. Up/Down don't leave the dialog. |
| 5.10 | Press OK on Block. | The dialog closes; the page didn't change. The pointer is back where it was and works. |
| 5.11 | Click the link again, press Back. | Same as Block: dialog closes, page unchanged, the app does not navigate back or exit. |
| 5.12 | Click the link again, choose **Allow once**. | The other site opens. Links within it open without asking. Back returns to the home site. |
| 5.13 | Force-stop and relaunch; click the same link. | The dialog appears again (allow once lasts only for this app session). |
| 5.14 | Choose **Always allow**. Force-stop, relaunch, click the link. | The site opens without asking. Its ads are no longer blocked either (allowlisted domains are exempt). |
| 5.15 | While a dialog is open, wait for a page script to trigger another cross-site click navigation (hard to force; skip if not reproducible). | The first dialog stays; the second is blocked with a hint. |
| 5.16 | With a video playing inline, click a cross-site link and choose Block. | The video keeps playing; OK/Play-Pause still control it after the dialog closes. |

### Other schemes and downloads

| # | Steps | Expected result |
|---|-------|-----------------|
| 5.17 | Click an `intent://` link (e.g. an "Open in app" banner) and a Play Store (`market://`) link. | Nothing happens: no error page, no Play Store, no hint. Logcat: `blocked UnsupportedScheme`. |
| 5.18 | Click a `tel:` or `mailto:` link. | Nothing happens. |
| 5.19 | Click a download link (an `.apk`, `.zip` or `.pdf`, or a fake "Download player" button). | Nothing downloads; hint "Download blocked". |
| 5.20 | Open a page that asks for your location (e.g. `https://browserleaks.com/geo`). | No prompt; the page reports that location is denied/unavailable. |

### Video players and Milestone 4 regression

| # | Steps | Expected result |
|---|-------|-----------------|
| 5.21 | Open the cross-origin iframe test page (4.18) and play the embedded video. | It loads and plays; no hint. Play/Pause works and Logcat `VWB-Media` shows `-> Agent` (the media agent is unaffected). |
| 5.22 | On your own site, play a video, enter full screen, use OK, Left/Right, Up + Back, Back. | Same behaviour as 4.6–4.14. |
| 5.23 | Play the Widevine asset on the Shaka demo (4.26). | It plays. |

### Ad blocking

| # | Steps | Expected result |
|---|-------|-----------------|
| 5.24 | Launch the app and check Logcat `VWB-AdBlock`. | `Loaded … ad domains in … ms` appears within a second or two of launch. |
| 5.25 | Load an ad-heavy page of the home site. Compare with the same page in a build from Milestone 4 (or in the TV's other browser). | Fewer or no banner ads; the page becomes usable noticeably faster. Empty gaps where ads were are normal. `blocked N ad requests` with N > 0. |
| 5.26 | Browse the home site normally for a few minutes: menus, search, logins, video pages. | Everything the site itself needs still works (the home domain is never blocked, even if listed). |
| 5.27 | Watch memory: `adb shell dumpsys meminfo com.umuieme.videowebbrowser` (Java Heap). | Roughly 6 MB more Java heap than in Milestone 4 (the ad list), constant over time. |

## Milestone 6: Scroll mode and Back handling

Notes:
- Use the physical remote (see Milestone 3 notes about `adb shell input`). Short Back presses from
  `adb shell input keyevent KEYCODE_BACK` do work for the Back chain cases.
- Scroll target log (debug build): `adb logcat -s VWB-Scroll`. One line per scroll gesture:
  `target Point|Modal|Page at Vec2(...)`, or `pointer (no answer)` if the page didn't answer in time.
- Test pages:
  - **Site dialog with a scrolling body:** Bootstrap's demo, `https://getbootstrap.com/docs/5.3/components/modal/`,
    "Scrolling long content" → "Launch demo modal". Most sites' cookie/consent dialogs also work.
  - **Horizontal thumbnail row:** your own site's rows, or any streaming/shop site with carousels.
  - **Cross-origin embedded page:** `https://www.w3schools.com/html/html_iframe.asp` ("Try it" pages
    embed scrollable iframes), or an embedded map/document on any site.
  - **Popup closed only by Escape:** `https://www.w3schools.com/howto/howto_css_modals.asp` has a modal
    with a × button (button path); for an Escape-only popup, use a site whose search overlay or
    lightbox has no close button (many image galleries).

### Scroll mode

| # | Steps | Expected result |
|---|-------|-----------------|
| 6.1 | On any page, hold OK for about half a second. | Scroll mode starts while OK is still held: a white ring with four small arrows appears around the pointer tip. Releasing OK does **not** click. |
| 6.2 | In scroll mode, leave the remote alone for 10 seconds. | The ring and pointer stay visible (no auto-hide in scroll mode). |
| 6.3 | Press OK. | Scroll mode ends (ring gone), nothing is clicked. Arrows move the pointer again. |
| 6.4 | Enter scroll mode again, then hold OK again. | Scroll mode ends on the press (toggle). Releasing OK does not click or re-enter scroll mode. |
| 6.5 | Enter scroll mode, press Back. | Scroll mode ends; the page does **not** go back. |
| 6.6 | In scroll mode on a long page, tap Down once, then Up once. | Each tap scrolls about a third of the screen, smoothly, then stops. |
| 6.7 | Hold Down for 3 seconds. | First the tap step, then after a short pause continuous scrolling that speeds up smoothly over about a second. Stops immediately on release. |
| 6.8 | Compare: five quick taps vs. a 2-second hold. | Taps give predictable equal steps; the hold covers much more distance. |
| 6.9 | Open the Bootstrap scrolling modal. Put the pointer **over** the dialog's text, enter scroll mode, scroll Down/Up. | The dialog's content scrolls, not the page behind it. Logcat: `target Point`. |
| 6.10 | Same dialog, pointer **outside** it (on the dark backdrop), scroll Down. | The dialog's content scrolls anyway. Logcat: `target Modal`. |
| 6.11 | On a horizontal thumbnail row, put the pointer on the row, enter scroll mode, tap and hold Right, then Left. | The row scrolls sideways in the pressed direction, not the page. (If it scrolls the opposite way, note it: one constant `HSCROLL_SIGN` flips it.) |
| 6.12 | Pointer over an embedded cross-origin page/iframe that can scroll; scroll mode, Down. | The embedded page scrolls. When it reaches its end, further scrolling continues on the outer page (scroll chaining). |
| 6.13 | Pointer mode (no ring): hold Down until the pointer hits the bottom edge; keep holding. | The page scrolls down, starting gently and speeding up. Same for the top edge (Up), and Left/Right on pages that scroll sideways. Releasing stops it. |
| 6.14 | Enter full screen video, hold OK. | Nothing changes (no scroll mode over full-screen video); OK toggles play/pause as before. |
| 6.15 | While a video is playing inline, enter scroll mode and press Play/Pause. | The video pauses/resumes (media keys work in scroll mode). |

### Back order

Back goes through these steps, highest first; each press does only the first one that applies:
scroll mode → pointer over full-screen video → full screen → site popup → page history → exit.

| # | Steps | Expected result |
|---|-------|-----------------|
| 6.16 | Open the Bootstrap demo modal. Enter scroll mode. Press Back four times slowly, starting on a page you navigated to from another page. | 1st: scroll mode ends (modal stays). 2nd: the modal closes (its close button). 3rd: the previous page. 4th (on the first page): "Press Back again to exit". *4th press: no history now goes Home (8.19).* |
| 6.17 | In full screen video with the pointer shown (Up), press Back three times. | 1st: pointer hides (video control). 2nd: full screen closes. 3rd: normal page Back (popup / history). |
| 6.18 | On the w3schools modal page, open the modal and press Back. | The modal closes (× button); the page does not navigate. |
| 6.19 | Open a popup that has no close button and only closes with Escape; press Back. | The popup closes (native Escape). |
| 6.20 | Find a popup that ignores Back completely (fake close button, or no reaction to Escape). Press Back, then Back again within 2 seconds. | 1st: nothing visible happens (the attempt failed). 2nd: the page goes back in history (or the exit toast on the first page). Back never stays stuck on the popup. |
| 6.21 | Same popup, press Back, wait more than 3 seconds, press Back. | The second press tries closing again (a slow second press counts as a new attempt). A quick third press then goes back. |
| 6.22 | On a page with no popup, press Back. | History back immediately (no visible delay). |
| 6.23 | On the first page, press Back twice within 2 s. | Exit, as in 2.24. *Superseded by 8.16.* |
| 6.24 | With the "leave site" dialog open (5.8), press Back. | The dialog closes as Block (it is above the whole chain). |
| 6.25 | On a load error panel (2.18), press Back. | History back if there is a previous page, otherwise the exit toast. *Superseded by 8.19, 8.29 (no history goes to Home).* |
| 6.26 | Open a text field's keyboard (3.14), press Back. | The keyboard closes; the page does not go back. |

### Hold Back

| # | Steps | Expected result |
|---|-------|-----------------|
| 6.27 | On a page, hold Back for about a second. | The app menu opens while Back is still held (see 7.1). The page does **not** go back, and no popup is closed. |
| 6.28 | With the menu open, press arrows and OK. | They move focus in the menu (7.2), not the pointer. |
| 6.29 | Hold Back on the setup screen (`pm clear` first). | Nothing happens; the app does not exit (see 7.10). *Superseded by 8.1 (hold Back on onboarding).* |
| 6.30 | Hold Back for 5 seconds. | The menu opens once; releasing does nothing else. |
| 6.31 | Tap Back quickly several times on a page with history. | Each tap is one normal Back (no menu). |

## Milestone 7: Menu, Settings, zoom, desktop site, D-pad mode, icon and banner

Notes: use the physical remote. Hold Back = about one second. Cases covered by UI tests are
marked (UI); still run them once on the TV for feel.

UI tests: `app/src/androidTest/.../MenuAndSettingsTest.kt` (8 tests, fixtures in
`app/src/androidTest/assets/fixtures`). They check behaviour, not looks. Not covered by them, so
check by eye on the TV: the pointer actually disappearing in D-pad mode (7.24), that Back is not
sent to the page, panel layout and focus highlight, scrolling feel, video behind the menu, real
sites. Injected test keys always arrive with the virtual keyboard's device id, so the D-pad test
hands its keys directly to the Activity; only the physical remote proves the real device path.

### Menu

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.1 | On a page, hold Back about a second. (UI) | A menu panel slides in on the right while Back is still held; the page stays visible on the left. "Reload" is highlighted. The page doesn't go back. *Superseded by 10.1: the menu has more rows and Refresh is highlighted.* |
| 7.2 | Press Down/Up through the menu, then Left and Right. | Focus moves through Reload, Home page, Zoom, Desktop site, D-pad mode, Settings. Left/Right only move inside the zoom row; focus never leaves the panel and the pointer doesn't appear. *Superseded by 10.2 (new rows, new order).* |
| 7.3 | Press Back. (UI) | The menu closes; the pointer works as before at the same position. |
| 7.4 | Open the menu, hold Back again. (UI) | The menu closes. |
| 7.5 | Play a video inline, open the menu. | The video keeps playing behind the panel; the screen doesn't dim. Close the menu: OK/Play-Pause control the video again. |
| 7.6 | In full-screen video, hold Back. | The menu opens over the video. Back closes it; full screen stays; OK = play/pause, Left/Right = seek again. |
| 7.7 | Open a link on the site, then menu → Home page. | The home page loads; the menu closes. *Superseded by 8.27 (now Site start page).* |
| 7.8 | Menu → Reload. | The page reloads; the menu closes. *"Reload" is now "Refresh", see 10.4.* |
| 7.9 | Trigger a load error (Wi-Fi off), turn Wi-Fi on, menu → Reload. | The page loads (same as Retry). |
| 7.10 | `pm clear`, launch, hold Back on the setup screen. (UI) | Nothing happens; the app doesn't exit. *Superseded by 8.1.* |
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
| 7.24 | *Superseded by 9.1–9.3: D-pad mode no longer passes keys to the site.* Menu → D-pad mode on, close the menu. (UI) | The pointer disappears. Arrows move the site's own highlight (or scroll the page if the site has none); OK activates the highlighted item. |
| 7.25 | *Superseded by 9.1–9.3.* In D-pad mode, hold OK. | No scroll mode; the site gets the OK key. |
| 7.26 | In D-pad mode, press Play/Pause on a page with a video. | The video pauses/resumes with the on-screen display, as in pointer mode. On a page with no video the key goes to the page. |
| 7.27 | In D-pad mode, start a video full screen. | OK = play/pause, Left/Right = seek, Up = pointer over the video, as in 4.6–4.14. Back leaves full screen and you are back in D-pad mode (no pointer). *Changed by F.3: in D-pad mode Up/Down show the controls; the pointer is used in Pointer mode.* |
| 7.28 | In D-pad mode, press Back on a page. | Normal Back chain (site popup, history, exit toast). |
| 7.29 | *Superseded by 9.5–9.7: the menu toggle is per site now.* Turn D-pad mode off from the menu. | The pointer reappears where it was and works. |
| 7.30 | *Superseded by 9.5–9.7.* Turn D-pad mode on, force-stop and relaunch. | The app starts in D-pad mode. |

### Settings

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.31 | Menu → Settings. (UI) | A full-screen Settings page; the first row is highlighted. The video page behind it is not reloaded. *The first row is now Theme, see 11.1.* |
| 7.32 | Move through all rows with Up/Down. | Focus moves row by row; the list scrolls to keep the focused row visible. |
| 7.33 | Toggle Desktop site and D-pad mode, change zoom here. | Same effects as from the menu; the menu shows the same values afterwards. *The D-pad row in the menu is now "Switch mode", see 10.18; in Settings it is now the "Default navigation mode" row, see 11.5.* |
| 7.34 | "Change site". | The setup screen opens prefilled with the current URL (as in 2.20b). Back returns to the browser. *Superseded by 8.18 (removed).* |
| 7.35 | Choose "Always allow" for a site (5.14), then open Settings. | The domain is listed under Always-allowed sites. |
| 7.36 | Select it, choose Remove. (UI) | It disappears from the list. Clicking a link to that site asks again (5.8). |
| 7.37 | Select a domain, choose Keep (or press Back on the confirm). | Nothing is removed. |
| 7.38 | Press Back on Settings. (UI) | The menu is shown with "Settings" highlighted. Back again returns to the page, which never reloaded. |
| 7.39 | About row. | Shows the version (0.1.0). |

### Icon and banner

| # | Steps | Expected result |
|---|-------|-----------------|
| 7.40 | Google TV home → Apps (and the favourites row). | The new banner (play mark + "UMU VIDEO BROWSER") is shown sharp, nothing cut off at the edges. |
| 7.41 | Settings → Apps → See all apps. | The new round/adaptive icon is shown, not the Android robot. |

## Milestone 8: Onboarding, sites and home screen

Notes: start with `adb shell pm clear com.umuieme.videowebbrowser` for the onboarding cases.
For the migration cases, install the Milestone 7 build first (or keep your current install), then
install this build over it without clearing. Cases covered by UI tests are marked (UI); still run
them once on the TV for feel.

Automated coverage (`SitesAndHomeTest`, `SiteDaoTest`, plus JVM unit tests): onboarding choices,
Back through the steps and validation (8.1-8.8), migration and relaunch (8.42, 8.44), Home focus
restore after Back (8.15), double Back to exit (8.16), Settings button and hold Back on Home
(8.17-8.18), history-then-Home Back order (8.19), resume open and save (8.23, 8.26 logic),
Site start page and All sites (8.27-8.28), add, duplicate, edit, delete, keep and move (8.30-8.37).
Hold OK is simulated with the tile's long-click action in UI tests, so the real 1-second hold feel
is still worth one manual pass (8.32). Note for 8.19 in automation: a page loaded over the site's
first page keeps that first page in history, so it takes one extra Back before Home.

### Onboarding

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.1 | `pm clear`, launch. (UI) | "How do you want to use the remote?" with two large choices, Pointer and D-pad. Pointer is highlighted. "Step 1 of 3". |
| 8.2 | Move between the choices with Left/Right (or Up/Down), choose D-pad. | The step shows D-pad selected and moves to the Theme step. |
| 8.3 | On Theme, highlight and choose Light. | The onboarding screen turns light immediately. Choose Dark: it turns dark again. Choose Light and continue. |
| 8.4 | On Theme, press Back. (UI) | Back to step 1 with D-pad still selected. |
| 8.5 | On "Add your first site", press OK on the address field. | The keyboard opens with a URL layout; the field never opens the keyboard just by getting focus. |
| 8.6 | Enter `youtube`, Open. (UI) | "That doesn't look like a website address…"; you stay on the step. |
| 8.7 | Enter your site's address, leave Name empty, Open. (UI) | The site opens full screen in D-pad mode (no pointer); *now with the highlight ring, see 9.8*. |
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
| 8.22 | Hold Back inside a site. | The menu opens (as in 7.1). *Menu contents: see 10.1.* |
| 8.23 | Open a site, go to a deep page (e.g. a video page), press Back until Home. Open the same tile again. (UI) | The deep page opens, not the start page. |
| 8.24 | On a single-page site that changes the URL without reloading, move to another page, go Home, reopen. | The page you were last on opens. |
| 8.25 | Inside a site, follow a link to another site with "Allow once" (5.8), then go Home and reopen the tile. | The last page **on your site** opens, not the other site. |
| 8.26 | Force-stop the app while on a deep page; relaunch; open that tile. | The deep page opens. |
| 8.27 | Menu → Site start page. (UI) | The site's start address loads (not the resumed page). |
| 8.28 | Menu → All sites. (UI) | Home; the tile you came from is focused. *"All sites" is now "Home", see 10.5.* |
| 8.29 | Open a site whose URL fails (e.g. Wi-Fi off). | Error panel with Retry and **All sites**; All sites returns Home. |

### Add, edit, move, delete

| # | Steps | Expected result |
|---|-------|-----------------|
| 8.30 | Home → Add site; enter an address; leave Name empty; Save. (UI) | Back on Home, the new tile is focused and named after the domain. |
| 8.31 | Add the same address again. (UI) | "This site is already in your sites"; nothing added. |
| 8.32 | Hold OK on a tile. | An options panel on the right: Open, Edit, Move, Delete. Focus stays in the panel; Back closes it. |
| 8.33 | Options → Edit; change the name; Save. (UI) | The tile shows the new name. |
| 8.34 | Options → Edit; change the address to a different site; Save; open it. | The new address opens (the old resume page is forgotten); the old icon is replaced by a letter until the new site's icon loads. |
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
| 8.45 | With Light chosen in onboarding, open the menu on a site and open Settings. | Menu panel and Settings are light and readable. The pointer and the video on-screen display keep their usual look over video. *The theme can now also be changed in Settings, see 11.2 to 11.4.* |
| 8.46 | `pm clear`, choose System in onboarding. | The app follows the TV's system setting (on most TVs this means light). *Also reachable from Settings, see 11.4.* |

## Milestone 9: D-pad spatial navigation

Notes: use the physical remote. Good test pages: a news or video site with many links and
thumbnails, a site with a cookie/consent popup, a long article, a page with an embedded
(iframe) video player, and a search box. Cases covered by UI tests are marked (UI). Still run
them once on the TV for feel.

### Switching modes

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.1 | Open a site in Pointer mode. Menu → D-pad mode on, close the menu, press Down. (UI) | The pointer disappears. A ring highlights the link or button nearest to where the pointer was (the top-left corner if you never moved it). Nothing is clicked. *"Menu → D-pad mode on" is now "Menu → Switch to D-pad" (the menu closes by itself).* |
| 9.2 | Press the arrows around the page. (UI) | The ring jumps to the nearest item in that direction and slides smoothly. On grids and lists it moves row by row and column by column, never diagonally across the page. |
| 9.3 | Hold OK about a second on a highlighted item. (UI) | Pointer mode: the pointer appears at the centre of that item, the ring disappears, nothing is clicked. Holding longer doesn't start scroll mode. |
| 9.4 | Now in Pointer mode, hold OK. | Scroll mode, as in 6.x. Pointer behaviour is unchanged. |
| 9.5 | Switch site A to D-pad. Go Home, open site B (never switched). Then open A again. (UI) | B opens with the pointer. A opens in D-pad mode. *"Menu → D-pad mode on" is now "Menu → Switch to D-pad".* |
| 9.6 | Force-stop and relaunch, open A. | Still D-pad mode. |
| 9.7 | Settings → "D-pad by default" on. Add a new site and open it. (UI) | The new site opens in D-pad mode. A and B keep the modes you chose for them. *"D-pad by default" is now the Default navigation mode row, see 11.5.* |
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
| 9.22 | Highlight an embedded player from another site (iframe) and press OK. | The player gets a tap in its centre (usually starts playing). Its inner buttons need the pointer (hold OK). A large player that is playing is controlled with OK and Left/Right instead, see 9.37–9.40. |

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
| 9.27 | Start a video full screen from D-pad mode. | OK = play/pause, Left/Right = seek, Up = pointer over the video (4.6–4.14). Back leaves full screen, and you're in D-pad mode with the ring where it was. *Changed by F.3: in D-pad mode Up/Down show the controls; the pointer is used in Pointer mode.* |
| 9.28 | Press Play/Pause in D-pad mode on a page with a video. | The video pauses and resumes with the on-screen display (as 7.26). |
| 9.29 | Hold Back in D-pad mode. | The menu opens and the arrows move in the menu. Close it, and the ring is still there and moves again. *"Menu → D-pad mode on" is now "Menu → Switch to D-pad".* |
| 9.30 | Zoom 150 % (menu), then navigate and press OK. | The ring lines up with the items, and OK opens the highlighted one. |
| 9.31 | Desktop site on, navigate and press OK. | Same as 9.30. |
| 9.32 | A site with its own TV/keyboard navigation (e.g. a "TV" version of a video site). | The ring navigates its links and buttons. If that is awkward on a site, hold OK for the pointer. |

### Fixes after Milestone 11 (ring look and Up/Down order)

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.33 | In D-pad mode, move the ring over header links, buttons, thumbnails and plain clickable boxes. | Only the white ring shows, the same on every item. No yellow (or site-coloured) focus border around links or buttons, before or after the white ring arrives. |
| 9.34 | Move the ring away from a link that it highlighted, then point at that link with the pointer (hold OK). | The link looks like it did before (the site's own styling is back). |
| 9.35 | On a search page with a wide search field above a row of tabs and a dropdown, highlight the field and press Down. | The ring goes to the left-most item of the row below (the first tab), not to the field's clear (✕) button and not to the wide dropdown. Right from the field reaches the clear button. |
| 9.36 | On a grid of thumbnails, press Down and Up a few times from different columns. | The ring always moves straight down or up within the same column. From a wide item (a header, a banner) it goes to the left-most item of the next row. Repeating the same presses gives the same result every time. |
| 9.37 | In D-pad mode, open a movie and press Play so the player page fills the screen. Press an arrow. | The ring is on the player. |
| 9.38 | With the ring on the player and the video not started yet, press OK. | The player gets a tap in its centre and the video starts (as 9.22). |
| 9.39 | With the ring on the playing player: press OK, then OK again. Press Right and Left. Hold Right. | OK pauses and resumes, with the on-screen display. Right/Left seek 10 s forward/back. Holding seeks repeatedly at the full-screen pace. The ring stays on the player. |
| 9.40 | With the ring on the player, press Up or Down. | The ring leaves the player to the page's other items (header, back link), if there are any. *Now also shows the player's controls first, see F.7.* |
| 9.41 | On a heavy page (many thumbnails), press arrows quickly a few times. | Every press moves the ring, even when the page is slow. Holding an arrow doesn't run on after you let go. |

### Hold OK cycles the three modes (replaces 9.4 and the "OK leaves scroll mode" parts of 6.x)

| # | Steps | Expected result |
|---|-------|-----------------|
| 9.42 | In D-pad mode, hold OK. | Pointer mode, the pointer at the highlighted item (as 9.3). |
| 9.43 | In Pointer mode, hold OK. | Scroll mode (as 6.x). Keep holding: it stays in scroll mode, it doesn't go on to D-pad. |
| 9.44 | In scroll mode, release OK, then hold OK again. | D-pad mode: the pointer disappears, and the next arrow shows the ring near where the pointer was. Nothing is clicked. |
| 9.45 | After 9.44, go Home and open the site again. | It opens in D-pad mode. |
| 9.46 | In scroll mode, press OK briefly. Enter scroll mode again and press Back. | Both return to Pointer mode, with no click. |

## Milestone 10: Address bar, history, bookmarks

Notes: use the physical remote and real sites. Searching used the fixed engine of that milestone; it is now the Search engine setting (DuckDuckGo by default), see 11.6.
Cases covered by UI tests are marked (UI). Still run them once on the TV for feel. Typed text with a
space, such as `javascript: x`, is a search (no address has spaces), not an error; only
`javascript:x` without a space shows the "Only http and https" error.

Automation: the (UI) cases above are `AddressBarHistoryBookmarksTest` (case numbers there follow the
plan, 1 to 15), plus `HistoryDaoTest`, `BookmarkDaoTest` and `AppDatabaseMigrationTest` for the
database. They use `.test` hosts and local fixtures only, so no UI test types a search; 10.11 stays
manual. Fixture pages are loaded with `historyUrl` = the base URL, so WebView reports the same
URL for the page as for a real site (with `null` WebView says `about:blank` and titles never reach
the history row). Typed `.test` addresses end on the error panel, so the UI tests assert on the back
stack, the WebView instance and the database, not on page content. Still manual because feel
matters: the on-screen keyboard over the suggestions (10.13, 10.14), long menu scrolling (10.2),
real sites and video (10.6, 10.10, 10.29).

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
| 10.11 | Type `cats`, Go. | DuckDuckGo results for "cats" open (the engine is a setting now, see 11.6). Clicking a result asks before leaving. |
| 10.12 | Type `javascript:alert(1)`, Go. (UI) | "Only http and https addresses are supported."; nothing opens. |
| 10.13 | Type a few letters of a page you visited or bookmarked. (UI) | Under "Go to …" or "Search DuckDuckGo for …", up to eight matching pages appear while you type, bookmarks first. |
| 10.14 | Close the keyboard (Back), press Down to a suggestion, OK. (UI) | That page opens. |
| 10.15 | Open the address bar and don't type. | Your bookmarks and recently visited pages are listed. |
| 10.16 | In the address bar, press Back until it closes. (UI) | First Back closes the keyboard; the next returns to the menu with "Address bar" highlighted. The page behind was not reloaded (a playing video keeps its position). |
| 10.17 | Home → "Search or type address", type a site address, Go. (UI) | It opens; Back to the start → Home. |

### Switch mode

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.18 | On a Pointer site, menu → Switch to D-pad. (UI) | The menu closes; the pointer is gone; the first arrow press shows the ring (9.1). Reopen the menu: the row now says "Switch to pointer". |
| 10.19 | Menu → Switch to pointer. (UI) | The menu closes; the pointer appears; the site remembers Pointer next time (9.5). |
| 10.20 | On a page opened from the address bar that isn't a saved site, switch mode, go Home, open it again from History. | The mode change applied while you were there; the reopened visit starts with the default mode again. |

### Bookmarks

| # | Steps | Expected result |
|---|-------|-----------------|
| 10.21 | On a page, menu → Bookmark page. (UI) | The menu stays open and the row now reads "Remove bookmark". |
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

## Milestone 11: Settings additions and polish

Notes: use the physical remote and real sites. Cases covered by UI tests are marked (UI). Still run
them once on the TV for feel. For 11.21 to 11.25 compare against the Milestone 10 build if in doubt.
The search engine for new installs and installs that never chose one is **DuckDuckGo**.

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
| 11.6 | Settings → Search engine (DuckDuckGo is selected on a fresh install) → pick each engine in turn. Address bar, type `cats`, Go. (UI for the label) | The action row says "Search <engine> for “cats”"; that engine's results open. |
| 11.7 | Open a choice row, press Back. (UI) | The options close and nothing changes. |

### Ad blocking and force dark

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.8 | Settings → Block ads off. Open an ad-heavy page of a site, Refresh. | Ads load again (Logcat `VWB-Policy`: `blocked 0 ad requests`). Pop-ups and redirects to other sites are still blocked or asked about (5.x). |
| 11.9 | Block ads on again, Refresh. | Ads are gone again; `blocked N ad requests` with N > 0. |
| 11.10 | Settings → Force dark websites on, over a light site without its own dark mode (e.g. a plain article page). | After Back to the page it reloads dark (light text on a dark background); images and video look normal. |
| 11.11 | Force dark on, a site that has its own dark theme. | The site's own dark theme is used (not an inverted look). |
| 11.12 | Force dark off. | The light site from 11.10 is light again after the reload. Sites with their own dark theme stay dark (every page is told "dark preferred"). |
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
| 11.24 | D-pad mode on a page whose whole body is clickable, and on a page with a small chat bubble in a corner. (UI) | The first arrow highlights a real link or button, not the whole page; the ring can leave the chat bubble and reach the page. Cookie popups that are modal or cover a large part of the screen still keep the ring inside (9.23). |
| 11.25 | D-pad mode, highlight an item, hold OK. (UI) | The pointer appears directly at the item; it never flashes at its old place first. |

### Upgrade and backup

| # | Steps | Expected result |
|---|-------|-----------------|
| 11.26 | Install this build over the Milestone 10 build (no `pm clear`). | Same sites, history, bookmarks and theme. Default navigation mode matches the old "D-pad by default"; the search engine is DuckDuckGo; ad blocking on; force dark off. |
| 11.27 | `adb shell bmgr backupnow com.umuieme.videowebbrowser`, then uninstall, reinstall and `adb shell bmgr restore` (optional, needs a Google account on the TV). | Sites, history, bookmarks, favicons and settings return; you are signed out of sites (WebView data is not backed up). |

## Milestone 12: Release build

Notes: needs the four GitHub secrets from [docs/RELEASING.md](RELEASING.md).

| # | Steps | Expected result |
|---|-------|-----------------|
| 12.1 | Add the four secrets, push tag `v0.2.0` (or the first real version). | The Release workflow passes; the Releases page has `v0.2.0` with generated notes, `UmuVideoBrowser-0.2.0.apk`, `UmuVideoBrowser-0.2.0.aab` and a `.sha256` for each. |
| 12.2 | Delete one secret (or use a fork without them) and run the workflow from Actions. | The run fails at the secret check, naming the missing secret; nothing is published. Restore it and Re-run all jobs: passes. |
| 12.3 | `shasum -a 256 -c` the downloaded `.sha256`; `apksigner verify --print-certs` the APK. | Checksum OK; the certificate is your release key, not "Android Debug". |
| 12.4 | `adb install` the release APK on the TV. | Installs; the launcher shows the banner and "Umu Video Browser"; onboarding runs. |
| 12.5 | Settings > About. | Version `0.2.0` (no `-debug`). |
| 12.6 | Release build smoke test: add a video site, play a video full screen, Play/Pause, Left/Right seek, Back leaves full screen. | All work as in the debug build (proves R8 kept the media bridge). |
| 12.7 | Release build: pointer, hold OK through D-pad and scroll modes, hold Back menu, address bar search, a blocked pop-up toast, ad blocking on a site with ads. | Same behaviour as the debug build; no crash. |
| 12.8 | Install a debug build from Android Studio. | Appears next to the release as "Umu Video Browser Debug", with its own empty data; the release keeps its sites. |
| 12.9 | Tag `v0.2.1`, install it with `adb install -r` over 12.4. | Upgrade succeeds; sites, history, bookmarks and settings are kept. |
| 12.10 | `adb install -r` the older `v0.2.0` APK over `v0.2.1`. | Refused as a downgrade (`INSTALL_FAILED_VERSION_DOWNGRADE`). |
| 12.11 | `keytool -printcert -jarfile UmuVideoBrowser-0.2.0.aab`, then upload the AAB to an internal testing track in Play Console and install from Play on the TV (optional, needs a Play developer account). | Same certificate as the APK (12.3); Play accepts the bundle; the app installs, shows the banner and plays a video like 12.6. |

## In-app updates

Notes: needs a **release** build older than the latest GitHub release, signed with the release key.
With `keystore.properties` in place:
`./gradlew assembleRelease -Pvwb.versionName=1.0.1 -Pvwb.versionCode=10001`, then `adb install -r`
it over a version not newer than that. To repeat the automatic check within a day, use the Settings row.

| # | Steps | Expected result |
|---|-------|-----------------|
| U.1 | Start the old build with at least one site. | On the grid, "Version x is available" opens with the notes and both versions; **Later** is focused. |
| U.2 | Press OK (Later). Close the app and start it again. | Back on the grid with the tile focused. No second prompt on the same day. |
| U.3 | Settings > About > Check for updates, OK. | The row says the version is available; OK opens the Update screen. Back returns to that row. |
| U.4 | Update now, first time. | Progress in percent, then Android says the app may not install unknown apps yet. Settings > allow the app: Android asks "Do you want to update this app?". |
| U.5 | Cancel in Android's dialog, then Update now again. | Back on the Update screen; the second time the dialog comes without a new download. |
| U.6 | Confirm the update, then Open. | "App installed"; the app shows the new version in Settings > About. Sites, history, bookmarks and logins are kept. |
| U.7 | Check for updates on the newest version. | "You have the latest version". |
| U.8 | Turn Wi-Fi off, Check for updates. Then start the app with Wi-Fi off. | The row says it couldn't check. At start nothing is shown. |
| U.9 | Update now, and turn Wi-Fi off during the download. Turn it on, Try again. | "Couldn't be downloaded or installed" with Try again focused; the second try works. |
| U.10 | Play a video on a page, hold Back > Settings > Check for updates > open the Update screen, press Back until the page shows. | The page and the video position are kept. |
| U.11 | Update now, press Back during the download, open a site and wait. | The download stops; Android's installer never appears over the page. |
| U.12 | Turn Check automatically off, and start the app the next day. | No prompt. |
| U.13 | Debug build: Settings > About. | No update rows. |

Checked on the emulator (API 36) 2026-12-21: U.1, U.3 to U.6, from a local 1.0.1 to the published 1.1.0.
U.10 and U.11 are covered by `AppUpdateTest` with a fake download.

## Review fixes before the first release

| # | Steps | Expected result |
|---|-------|-----------------|
| R.1 | Open a saved site, follow a link to another site and pick "Allow once"; let that page load fully. Go Home. | The site's tile still shows its own icon, not the other site's. |
| R.2 | Open a site whose start page redirects to another domain (e.g. `site.com` → `cdn-site.tv`). Menu > Site start page, then open a link on the redirected domain. | The link opens without the "another site" question, and Home > the tile resumes on that page. |
| R.3 | Same site as R.2, turn off Wi-Fi, open a page on the redirected domain so it fails, turn Wi-Fi on, Retry. | The page loads; links on that domain still open without being asked about. |
| R.4 | On a page that changes its URL by itself (e.g. a video page that adds a timestamp), open the address bar and wait a few seconds without typing. | The suggestions keep showing recent history and bookmarks; they don't switch to matches for the old URL. |
| R.5 | Menu > Zoom in, press OK twice quickly (from 100%). | Zoom moves two steps, not one. |
| R.6 | Push a release tag (with 12.1). | The Release workflow log shows the `lint` task running before `assembleRelease`. |
| R.7 | Set the TV's date a year ahead (or use a site with an expired certificate), open a saved site and click a link on it. Go Home and open the site again. | The certificate error panel shows; reopening the site starts on its start page (or last good page), not on the failed one; History doesn't list the failed page. |
| R.8 | Play a video full screen, press the TV Home button, come back to the app, press Back. Repeat in scroll mode. | Back leaves full screen (or scroll mode) first; it doesn't go back a page or return Home. |
| R.9 | D-pad mode: highlight a large player, then let the page go to another page with a video (next episode, or Back to a page with a preview). Press Left/Right and OK before any arrow. | Left/Right and OK act on the page (move/tap), not on the video. |
| R.10 | On the emulator (needs `adb root`; the TV won't allow it): browse a few pages deep into a site. Kill the WebView renderer: find its pid with `adb shell ps -A \| grep sandboxed_process`, then `adb shell kill <pid>`. Press Retry on the panel. | The page you were on reloads, not the site's start page. |
| R.11 | Address bar: type `cat videos` with the on-screen keyboard and press Go. | The keyboard has a space bar; a search for "cat videos" opens. Typing an address like `example.com` still opens it. |
| R.12 | Open a page, menu > Settings > Clear history, close Settings and reload the page (menu > Refresh). Open History. | The page is listed again. |
| R.13 | Site editor and onboarding: on a text field with the keyboard closed, press OK, then Down and Up; Left/Right while editing. | OK reopens the keyboard; Down/Up move to the next/previous row; Left/Right move the cursor. Same in the address bar. |

## Bug fixes

### D-pad keys in full-screen video

Use a video site in **D-pad mode** (menu > Switch mode if needed), plus one site in Pointer mode
for F.5. (UI) = also covered by FullscreenVideoKeysTest.

| # | Steps | Expected result |
|---|-------|-----------------|
| F.1 | D-pad mode: start a video and put it full screen (the player's full-screen button, or OK on a player that goes full screen itself). Don't touch the remote until the player's controls have hidden (about 5-10 s). Press OK. (UI) | The video pauses, with the "❚❚ Paused" OSD. OK again plays. |
| F.2 | Same, controls hidden: press Right, then Left. Hold Right for 3 s. (UI) | Right/Left skip 10 s forward/back with the OSD; holding seeks repeatedly and speeds up, as in 4.7-4.9. |
| F.3 | Same, controls hidden: press Up, then wait more than 3 s and press Down. (UI) | Each press brings back the player's controls (and the app's OSD with Playing/Paused and the time). No pointer appears. *A second Up/Down within 3 s shows the pointer, see F.14.* |
| F.4 | Right after F.3, while the controls are still showing, press Right and OK. | Right still skips 10 s and OK still pauses: the arrows never move into the player's control bar. |
| F.5 | Pointer mode: video full screen, press Up (pointer appears), then leave the remote alone until the pointer fades. Press Right, then OK. (UI) | Right seeks 10 s and OK pauses, without first showing the pointer. One Back leaves full screen. |
| F.6 | D-pad mode, full screen: press Play/Pause on the remote with the controls hidden. | Toggles play/pause, as before. |
| F.7 | D-pad mode on a player page that fills the screen without real full screen (ring on the player, video playing). Wait for the controls to hide, press Up. | The player shows its controls and the OSD appears. If the page has items above the player, the ring moves to them as before (9.40). *A player covering at least 75 % of the page now gets the remote like full screen, see F.11.* |
| F.8 | D-pad mode, full screen: hold Back, menu > Switch mode (to Pointer), close the menu, press Up. | The pointer appears over the video (for subtitles/quality). Back hides it; Back again leaves full screen, back in Pointer mode. |
| F.9 | With `adb logcat` running on a debug build, repeat F.1 on your own site. | The log shows `TogglePlay -> Agent (fullscreen=true)`. If it shows `NativeKeys` instead, note the site: the agent doesn't see its video (separate fix). |
| F.10 | D-pad mode, full screen, controls hidden: press Back. | Full screen closes; you're back in D-pad mode with the ring, as in 9.27. |

### Page-filling players and the player's buttons in D-pad mode

Some sites stretch their player over the whole page as soon as a video starts, without real
full screen (it looks full screen, but the page can't be scrolled). Use such a site in
**D-pad mode** for F.11-F.13 and F.15-F.17, and any site with a full-screen button for F.14.
(UI) = also covered by PagePlayerKeysTest or FullscreenVideoKeysTest. F.18-F.22: the highlight on the player's own buttons.

| # | Steps | Expected result |
|---|-------|-----------------|
| F.11 | D-pad mode: highlight the video's play button and press OK. The player fills the page. Wait until its controls hide. Press OK, then Right, then Left. (UI) | OK pauses/plays and Right/Left skip 10 s, with the OSD, exactly like in full screen (F.1, F.2). |
| F.12 | Same page, controls hidden: press Up once. (UI) | The player shows its controls and the OSD. *The highlight now also goes on the player's buttons, see F.18.* |
| F.13 | Same page: make the site shrink or close its player (its own close/minimise button via F.14's pointer, or Back if the site closes the player on Back). Wait 1-2 s, then press the arrows. (UI) | The ring is back and the arrows move it around the page; Right/Left no longer seek. |
| F.14 | D-pad mode, real full screen or a page-filling player whose buttons the highlight can't reach (a player inside another site's iframe): press Up, then within 3 s press Up (or Down) again. Move the pointer to the subtitles/quality button or the progress bar and press OK. (UI) | The first press shows the controls, the second brings up the pointer over the video. OK clicks the button under the pointer (the menu opens / the video jumps). |
| F.15 | Right after F.14, leave the remote alone until the pointer fades. Press Right, then OK. | Right seeks 10 s and OK pauses: the arrows control the video again. |
| F.16 | F.14 again, then press Back while the pointer shows. | The pointer hides and the arrows control the video. In real full screen a second Back leaves full screen; on a page-filling player it hands the arrows back to the page (F.23). |
| F.18 | D-pad mode, page-filling player with its own buttons (bingebang.sx and similar): controls hidden, press Up. (UI) | The controls appear and the white highlight is on the play/pause button (bottom-left). |
| F.19 | Right after F.18: press Right a few times, then OK on Subtitles (or Quality, Server, Settings). (UI) | The highlight moves along the control bar without the page shifting; OK opens that menu. The arrows then move through the menu's items, and OK picks one. |
| F.20 | With the highlight on the player's buttons, stop pressing keys for 5 s, then press Right and OK. | The highlight goes and the controls fade; Right seeks 10 s and OK pauses: video control again. While you keep pressing keys the controls stay visible. |
| F.21 | F.18, then Back. (UI) | The highlight goes; Right seeks. A second Back hands the arrows back to the page (F.23), or leaves real full screen. |
| F.22 | D-pad mode: press the player's full-screen button (real full screen), wait for the controls to hide, press Up, then Right and OK. | The highlight is on the player's buttons inside the full-screen view (it is visible, not hidden behind it) and OK presses them. |
| F.23 | D-pad mode, a site whose player fills the page while it plays (laid over it, or covering nearly all of the screen): play the video, then press Back once (no pointer or highlight showing). Press Down a few times, wait 5 s, hold Back to open the menu and close it, press Back again. | The first Back keeps the page and the video: the ring is back and Down moves it (and scrolls) to the items below the player, e.g. the episode list. The player doesn't take the arrows again while it keeps filling the page, even after waiting, scrolling a little or opening the menu. The second Back is the page's normal Back. Reloading the page, playing another video, or the player shrinking for a few seconds lets it take the arrows again. |
| F.24 | D-pad mode, a page-filling player inside another site's iframe, with site links in a strip around it: controls hidden, press Up. | The controls appear; the highlight never lands on a site link outside the player. A second Up brings up the pointer (F.14). |
| F.25 | D-pad mode, a page with a small inline video and an invisible full-page ad frame over it (Block ads on): play the small video. | The arrows keep moving the ring on the page; Right/Left don't start seeking the small video. |
| F.17 | D-pad mode on a page with a muted background video that fills the page (a landing page's hero banner), if you know one. | The ring moves over the page as usual: a muted, looping background video doesn't take the remote. |

## Bug fixes

### Ad pop-ups and video playback on embed-player sites (fix/ad-popups-video-playback)

Debug build. Keep `adb logcat -s VWB-Policy VWB-Media VWB-Popup VWB-AdBlock` running. Use a movie page on desicinemas.pk
(or any similar site with an embedded third-party player). Brave on the same page is the reference.

| # | Steps | Expected result |
|---|-------|-----------------|
| F.40 | Open a movie page, pick a player option (e.g. "Option 01") and press WATCH ONLINE. | The player appears inline on the same page, like in Brave. The page is not replaced or reloaded and no "wants to open" dialog appears. |
| F.41 | Click the player's play button (first click), then again if needed. | The video starts on the first or second click and keeps playing. The player area never turns into an ad page or a blank frame. Logcat shows any pop-up as `swallowed ScriptPopUp` or `blocked PopUp`/`AdDomain`. |
| F.42 | With the video playing, go full screen; use OK/Play-Pause, Left/Right, Back. | Same as 4.6-4.14: plays full screen, the remote controls it, Back leaves full screen. |
| F.43 | On the movie page, click several empty areas, the logo and the player border. | The page stays. No ad page and no "wants to open" dialog for ad domains. At most a "Blocked: <domain>" hint for unlisted cross-site pop-ups. An invisible full-page link or frame over the player is the click shield's job (F.53); it never hides anything you can see. |
| F.44 | If a visible in-page ad box (banner, interstitial, "allow notifications") covers the page, press Back once. | Back closes it (M6 close-modal). If it doesn't, note what the box looks like; visible-ad hiding is a separate feature. |
| F.45 | If F.41 failed: Settings > Block ads off, reload the movie page (menu > Refresh), try to play. Turn Block ads back on afterwards. | If the video plays with Block ads off, the ad list blocks something the player needs: copy the `ad-blocked <host>` lines from the failing run for never-block.txt. |
| F.46 | If F.41 failed with Block ads off too: Settings > Desktop site on, reload, try to play. Turn it off afterwards. | If it plays now, the host refuses WebView's mobile user agent; report it (follow-up decision). |
| F.47 | On your home site, click a same-site link that opens in a new tab (5.2). | It opens in place with no hint; Back returns. |
| F.48 | On a page of your home site whose ads open a same-site page on click (or a site that "opens itself in a new tab"), click once. | The page stays; nothing reloads. Logcat: `swallowed ScriptPopUp` or `ignored same page`. |
| F.49 | During F.40-F.43, read logcat. | `ad-blocked <host>` lists each blocked host once per page; `popup … ->` lines show what happened to each pop-up. Save the log if anything still fails. |
| F.50 | On the w3schools `window.open` demo and `target=_blank` demo (M5 notes), click "Try it". | Both are blocked with the "Blocked: <domain>" hint; no dialog (5.3 unchanged). |
| F.51 | Open the cross-origin iframe test page (4.18) and play its video. | It plays; nothing on the player is hidden. The shield leaves a visible or fading-in player frame clickable (F.53). |
| F.52 | Browse a normal site for a few minutes with Block ads on (menus, search, a login). | Nothing that worked before is hidden or unclickable. Visible banners, menus and player controls stay clickable (the shield only hides invisible catchers). |
| F.53 | Click shield. On the movie page, press OK on the empty page area and on the player area before pressing WATCH ONLINE, then press WATCH ONLINE and press OK on the player as soon as it appears (also while it is still fading in). | An invisible full-page link does nothing (no new page, no hint) and the next click reaches the page. A transparent frame laid over the page is click-through until it fades in; once the player is visible it is clickable and its play button works. |
| F.54 | Parked pop-up. Click the player or the page so that an ad tries to open a pop-up (logcat `popup <url> link=false -> blocked PopUp` or `swallowed ScriptPopUp`, or `blocked AdDomain`). Click again several times. | Each pop-up is swallowed: the page stays, the player keeps working and the click is never answered with another ad page. A "Blocked: <domain>" hint shows only for unlisted cross-site pop-ups. The page sees its pop-up window as still open for a while; opening another page or waiting a minute frees it (no crash, no slowdown after many clicks). |
| F.56 | A player frame that starts invisible and fades in only after more than 20 s (a long pre-roll, or a slow network): press OK on it once it shows. | It is clickable within about 2 s of becoming visible; its play button works. |
| F.57 | A page with a full-size picture link (a carousel slide or poster) whose picture is a CSS background, e.g. a "featured" banner on a streaming site's home page. | The picture stays visible and clickable; the click shield doesn't hide it. |
| F.58 | Allow once a link to another site whose server redirect goes through a listed ad/tracking host. Then press OK on a link that points straight at a listed host. | Allow once: the page stays and the "Blocked: <domain>" hint shows, naming the listed host. The direct link: the page stays and the "Blocked: <domain>" hint names the listed host; no question. A page that sends itself to a listed host when you click elsewhere stays silent. |
| F.59 | After tapping a thumbnail (an image link) on the home site, wait on the page while its scripts run (a page that opens same-site windows from a timer, if you know one). | The page you are on is never replaced by a page you didn't click. Logcat: `swallowed ScriptPopUp`. Clicking an image link that opens in a new tab still opens it in place (F.47). |
| F.55 | Never-block list. With Block ads on, load a page whose player uses JW Player (its licence check is `entitlements.jwplayer.com`). Read logcat. | `entitlements.jwplayer.com` never appears in an `ad-blocked <host>` line, even though the ad list contains it, and the player starts. With Block ads on, other listed hosts still show up in `ad-blocked` lines. |
| F.60 | On your home site, press OK on a button (not a link) that opens a page of the same site in a new tab, if you know one. Press OK on it again within 10 s. | The first press does nothing (logcat `swallowed ScriptPopUp`). The second press opens the page in place (logcat `repeated after a click -> opening`); Back returns. |
| F.61 | D-pad mode, a page with a large inline player under a header and an episode list below (not laid over the page): play the video, then press Down. | The ring moves to the items below the player; Right/Left with the ring off the player don't seek. The player doesn't take the arrows by itself. |
| F.62 | D-pad mode, a site whose player fills the page with a custom player (not an iframe): play the video. | The arrows go to the video: Right seeks, OK pauses (F.23 first part). |
| F.63 | D-pad mode, a player filling the page has the arrows (F.23): hold OK. Then, after Back, press Up to put the ring on the player's buttons (F.18) and hold OK there. | Holding OK switches to the pointer (like hold OK in D-pad mode), shown where it last was, and the site now opens in pointer mode. A short OK still plays/pauses, on release. In real full screen, OK still plays/pauses as soon as it is pressed. |
| F.64 | D-pad mode: put the ring on an item in the middle of a page with a player, let the player take the arrows (F.23), press Up to reach its buttons, then Back twice. Press Down. | The ring starts again near the item it was on before, not at the player's bottom-left controls. |
| F.65 | Block ads on, the movie page (F.40): press OK on the player area a few seconds after the page loads, and again after WATCH ONLINE. | No ad page opens, also when an ad frame stretches itself over the page after loading (logcat shows no `popup` line for it, and the player gets the click). |
| F.66 | A player frame that the page itself keeps click-through until you close an overlay: close the overlay, then press OK on the player. | The player gets the click after the overlay is gone, and not before. |
| F.67 | D-pad mode, real full screen of a player with its own buttons: open a small menu of the player (quality, subtitles), then move with the arrows. | The ring stays visible on the player's buttons and menu items, and OK presses what the ring is on. (Checked on the emulator 2026-12-21.) |
| F.68 | D-pad mode, a page with a full-width 16:9 player under a header and an episode list below: play the video, move the ring onto the player so the page scrolls the header away, wait a few seconds, press Down. | The ring moves to the episode list; the player doesn't take the arrows. (Checked on the emulator 2026-12-21.) |
| F.69 | A player filling the page has the arrows (F.23): press OK to pause, and hold Right to seek, while the site's controls appear or resize the player, several times. | Every OK press pauses or plays and a held seek keeps seeking; none is lost. Holding OK still switches to the pointer. |
| F.70 | Block ads on, an ad page with an invisible full-page link over the player (F.40): press OK on the player several times. | No ad page opens and no "Blocked: <domain>" hint shows. |
