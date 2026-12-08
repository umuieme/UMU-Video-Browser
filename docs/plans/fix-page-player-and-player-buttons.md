# Fix: page-filling players and the player's buttons in D-pad mode

## Bug report (Umesh)

1. "When I play video, it opens in full screen but it is not actually full screen. The fix does
   not work in this condition." Clarified: the site stretches its player over the page as soon
   as playback starts (no Fullscreen API; the page can't be scrolled). After the player's
   controls hide, the D-pad does nothing. Same on the emulator and the TV.
2. "If I click on the fullscreen button then I can only play, pause but cannot move the control
   to other parts" (subtitles, quality, the progress bar).

## Root cause

1. The app gave the remote to the video only in real full screen (`onShowCustomView` →
   `InputMode.FullscreenVideo`) or while the D-pad ring sat on a large player
   (`SpatialNavDriver.onPlayer`). On a page-filling player the ring was on the site's play
   button, which disappears once playback starts. Arrows found nothing ("Stay") and OK tapped
   nothing. The app itself doesn't stretch players: no injected script changes a video's size.
2. The previous fix made Up/Down in D-pad full screen only wake the controls, so a D-pad user
   had no way to reach the player's buttons. They usually sit inside cross-origin iframes the
   ring can't enter.

## Decisions (Umesh)

- A playing video whose player fills the page is treated like full screen, wherever the ring is.
- In D-pad video control, Up/Down wake the controls and put the D-pad ring on the player's own
  buttons (follow-up request: "in the player it's always pointer and never D-pad"). The pointer
  stays only as the fallback: if no buttons are found, a second Up/Down within 3 s
  (`InputTuning.WAKE_POINTER_WINDOW_MS`) brings it up.

## Finding on the real site (checked on the emulator with chrome://inspect)

The player on Umesh's site is in the page itself, not in an iframe: ordinary `<button>`s with
aria-labels (Pause, Back/Forward 10 seconds, Mute, Quality, Subtitles, Server, Settings,
Fullscreen). When idle it adds the class `idle` and fades `.pl-chrome` to `opacity: 0`. The ring
skips invisible elements, so after the fade it found nothing ("Stay, 0 candidates"): the original
"D-pad does nothing". Waking the player (a native hover) brings the buttons back, and the ring
can then reach them.

## Implementation

- `spatial-nav.js` `vwbPagePlayer()`: true when a visible `<video>` or `<iframe>` covers ≥ 75 %
  of the viewport (`VWB_PAGE_PLAYER_MIN_VIEWPORT_SHARE`). A muted looping video (a hero
  background) doesn't count. Called through `PageScripts.pagePlayer()` and
  `SpatialNavDriver.probePagePlayer`.
- `RemoteInputController`: `enterPagePlayer()` / `exitPagePlayer()` / `isPagePlayer`. They reuse
  `FullscreenVideo` / `FullscreenPointer`, so OK, held seeks, waking, the pointer and its fade
  behave exactly as in full screen. Real full screen takes over (`enterFullscreen` clears the
  flag), `exitFullscreen` leaves a page player alone, and turning D-pad mode off ends it.
  `lastWakeAtMs` implements the second-press pointer and is cleared on every mode switch.
- `InputSession`: the agent's active-video reports trigger the probe in D-pad mode, once a
  video has played in the document. Before that, OK still natively taps the site's play button,
  which is the user gesture that starts playback with sound. On entering, the ring is cleared.
  While a page player is active, a main-looper Handler re-checks every
  `PAGE_PLAYER_RECHECK_MS` (1 s), because a paused video sends no reports. A new document, or
  the video going away, exits. Media routing treats a page player as not full screen (no native
  key fallback into the page).
- Player ring (`InputMode.PlayerRing`): after `WakeControls` the session waits 250 ms (the
  controls fade in), asks for the item nearest the bottom-left corner with
  `SpatialNavDriver.showRingAt` (retried once), and enters the mode if one was found. Arrows are
  `SpatialMove`, OK is `SpatialActivate` (native tap); with `SpatialNavDriver.playerControls`
  large players aren't stops, nothing scrolls and nothing is revealed. A Handler tick keeps the
  player awake every second and ends the ring after `IDLE_HIDE_MS` without a key. Back uses the
  pointer's Back step. In real full screen, spatial-nav.js treats the full-screen element as the
  scope (like a popup) and draws the ring inside it, because the top layer hides everything else.
- Back is unchanged: on a page player the pointer step still hides the pointer, and otherwise
  Back is the page's normal Back chain.

## Tests

- Unit: `RemoteInputControllerTest`, second-press pointer and page-player transitions.
- UI: `PagePlayerKeysTest` with fixture `page-player.html` (a player stretched with CSS on
  play), and `FullscreenVideoKeysTest.secondUpWhileTheControlsShowBringsThePointer`.
- UI: `PagePlayerKeysTest.upPutsTheRingOnThePlayersButtons` (fixture control bar).
- Tried on the real site on the emulator: Up → ring on Pause, Right ×5 → Subtitles, OK → the
  Subtitles menu opened.
- Manual: docs/TESTING.md F.11-F.22.

## Dev tooling added on request

- `dev-sites.txt` (gitignored; `dev-sites.example.txt` is the template) → debug-only
  `BuildConfig.DEV_SITES` (Gradle variant API, a Provider, configuration-cache safe) →
  `DevSitesSeeder` adds missing sites at start and skips onboarding. UI tests turn it off
  (`AppContainer.devSitesEnabled`).
- Debug builds call `WebView.setWebContentsDebuggingEnabled(true)` for chrome://inspect.
