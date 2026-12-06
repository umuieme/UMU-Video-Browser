# Fix: D-pad keys stop controlling a full-screen video

## Goal

In D-pad mode, a video playing full screen should always respond to the remote. OK (and
Play/Pause) toggle play/pause, Left/Right skip back or forward, and Up/Down bring back the
player's controls. Today, after the controls auto-hide, the arrows and OK stop working on the
video.

Bug report (Umesh): "when video is playing in full screen with dpad mode, after some time all
controls hides. now I cannot use dpad to make any changes. I should be able to play pause and
press right and left to skip some seconds in the video. also pressing up and down should start
showing the controls"

## Root cause

Full screen has one path only. When a page calls `requestFullscreen()` (on a `<video>`, its
container, or inside an embedded iframe player), WebView calls
`WebChromeClient.onShowCustomView`. `FullscreenVideoState.current` becomes non-null, and
`RemoteInputLayer` calls `controller.enterFullscreen()`, so the mode becomes
`InputMode.FullscreenVideo`. There is no separate "element fullscreen" path in the code. In
`FullscreenVideo`, OK, Left and Right already control the video in both base modes.

The trap comes after **Up or Down**:

1. In `RemoteInputController.videoKeyDown`, Up/Down switch to `InputMode.FullscreenPointer` and
   show the pointer (`PointerVisibility(true)`). Then `showPointerOverVideo()` hovers so the
   player shows its controls. A D-pad user presses Up to see the controls and gets a pointer they
   didn't ask for.
2. The pointer hides itself after `InputTuning.IDLE_HIDE_MS` (5 s, the auto-hide
   `LaunchedEffect` in `RemoteInputLayer`), and the site's controls fade at about the same time.
   **The mode stays `FullscreenPointer`.** Nothing returns it to `FullscreenVideo`. Only Back does
   (`fullscreenPointerBack`), and a D-pad user has no reason to press it.
3. In `FullscreenPointer`, Left/Right move an invisible pointer instead of seeking.
   `InputSession.onClick()` with a hidden pointer only shows the pointer again, so OK never
   toggles play. From the user's side the remote "does nothing" to the video. Only the Play/Pause
   media key still works, because it is handled the same in every mode.

A second, smaller form of the same problem is D-pad mode on a **page-filling player that is not
real full screen**. This is a CSS "full screen", or a player page whose iframe covers the
viewport. The ring sits on the player (`SpatialNavDriver.onPlayer`). OK and Left/Right already
control the video (`InputSession.controlsPlayer`), but Up/Down only try to move the ring. When
nothing else is on screen, the result is `Stay` and nothing happens: the controls never come back.

A possible third cause should be checked on the TV but needs no code here. If the media agent
doesn't know the video, `MediaRouter` falls back to native SPACE/arrow keys, and some players
ignore those once their controls are hidden. The debug log line `... -> NativeKeys
(fullscreen=true)` (tag of `MediaController.TAG`) would show it. Test case F.9 checks for it.

## The rule after the fix

> **While a video is full screen and no pointer is visible, the remote controls the video:**
> OK = play/pause, Left/Right = seek 10 s (held = repeated, as today), Up/Down = show the
> controls. Play/Pause, Fast-forward and Rewind work as before.

- **Up/Down in D-pad mode** wake the controls and stay in video control. They hover over the
  video's centre with a small jiggle, so the site's controls show, and they show the app's OSD
  with play state and time. No pointer appears. See DECISION NEEDED 1.
- **Up/Down in Pointer mode** work as today: the pointer appears over the video, for subtitles
  and quality buttons.
- **When the pointer over a full-screen video fades out (either base mode), the remote returns
  to video control.** If you can see the pointer, the arrows move it. If you can't, they control
  the video. This fixes the trap for pointer users too, and it is the same 5 s timeout they
  already see.
- **Whether the site's own controls are visible doesn't change anything.** We can't tell
  reliably (cross-origin iframes), and "Left/Right navigate the controls when visible" would make
  the same key do different things depending on a fade we don't control. Seek always wins.
  Subtitles and quality go through the pointer: Up/Down in Pointer mode, or switch the site to
  Pointer from the menu.
- **Page-filling player in D-pad mode** (ring on a large player, video known): Up/Down also wake
  the controls and show the OSD, then move the ring as today. If there is another item above or
  below, the ring still goes there (9.40 stays true). If there isn't, you just see the controls.

## Out of scope

- No change to the Back chain, hold-Back menu, `MainActivity.dispatchKeyEvent`, targetSdk or the
  predictive-back opt-out.
- No hold-OK gesture in full screen. OK keeps acting on key DOWN for instant play/pause, and the
  existing test "long OK does nothing in full-screen video modes" stays valid.
- No navigation of the site's own control bar with the arrows. The player's buttons inside an
  iframe are unreachable by design (M9).
- No change to how the media agent finds videos, or to the native-key fallback. If F.9 shows
  `NativeKeys` on Umesh's site, that is a separate fix.
- The ring left on a same-origin control button that fades out. OK already falls back to showing
  the ring again (`SpatialNavDriver.activate` → `showRing`). Not part of this report.
- No new dependencies, no new JavaScript files, no signing or release changes.

## Technical approach

```
remote key → MainActivity.dispatchKeyEvent → KeyRouter → InputSession (RemoteInputLayer)
  → RemoteInputController (pure)
       FullscreenVideo + Up/Down + base D-pad → InputCommand.WakeControls        (new)
       FullscreenVideo + Up/Down + base Pointer → FullscreenPointer + PointerVisibility(true)  (as today)
       fullscreenPointerFaded() in FullscreenPointer → FullscreenVideo           (new)
  → InputSession
       WakeControls → InputInjector.wakeHover(centre of the full-screen view) + OSD "status"
       pointer auto-hide effect → session.onPointerFaded() → controller.fullscreenPointerFaded()
       D-pad SpatialMove Up/Down while controlsPlayer → wakeHover(player centre) + OSD, then spatial.move
```

- **Pure logic in the controller.** It already knows the base mode (`baseMode`). It decides what
  Up/Down mean in full screen and when the pointer gives video control back. That keeps the rule
  unit-testable on the JVM, like every other key decision.
- **Waking the controls.** Players show their controls on `mousemove` over the video. The existing
  `InputInjector.hover` sends a native `HOVER_MOVE`. A second hover at exactly the same spot may
  not produce a new `mousemove` in the page, because Blink can treat it as "no movement". The new
  `wakeHover(x, y)` therefore sends two moves, to (x + 2 px, y) and then back to (x, y), both
  forced past the hover throttle. Native events reach cross-origin iframe players too. The point
  is the centre of the injector's target: the full-screen view in real full screen, or the ring's
  centre on a page-filling player. The centre is safe because it is never on the control bar,
  where resting the mouse would keep the controls visible on some players.
- **App OSD.** A new `OsdEvent.Status` shows "▶ Playing" / "❚❚ Paused" from the live
  `VideoState`, plus the time line that `VideoOsd` already draws. It is shown only when the agent
  knows the video. Without one there is nothing true to show, and the site's controls (woken by
  the hover) are the feedback. It reuses the existing `osd_playing` / `osd_paused` strings, so no
  new resources are needed.
- **Pointer fade → video control.** The auto-hide `LaunchedEffect` in `RemoteInputLayer` already
  sets `state.visible = false`. Right after that it tells the session, and the session asks the
  controller. The controller switches only if it is in `FullscreenPointer` with no arrow or OK
  held. `apply()` then updates `session.mode`, which disables the `fullscreenPointerBack` Back
  step, so the next Back leaves full screen as expected.

Android notes for Umesh:
- `onShowCustomView` is how WebView does HTML full screen. It never resizes itself. It hands us a
  separate View holding the video, and we place it over everything (`FullscreenVideoHost`). Our
  key handling switches on "is that View showing", so it covers `video.requestFullscreen()`,
  `div.requestFullscreen()` and the player in an iframe alike.
- A `LaunchedEffect` is a coroutine tied to a composable. It restarts when its keys change. The
  pointer's auto-hide timer is one, keyed on "activity", so any key press restarts the 5 s.

## Steps

Run `./gradlew assembleDebug lint test` after every step and fix failures.

### 1. OSD "status" event

Files: `ui/video/OsdState.kt`, `ui/video/VideoOsd.kt`, `src/test/.../ui/video/OsdTest.kt`.

- Add `data object Status : OsdEvent` with KDoc: "Up/Down in video control: current play state
  and time, no action".
- `OsdState.show(Status)` replaces any seek burst. The existing merge only adds Seek to Seek, so
  nothing changes there; just document it.
- `VideoOsd`: `label()` needs the video's playing state for `Status`. Pass `video?.playing` into
  `label`, or handle `Status` inline. Use `osd_playing` when it is true, `osd_paused` when false,
  and no label row when there is no video.
- Tests: `show(Status)` after a seek leaves `event == Status`, `visible`, and bumps `showCount`.
  A seek after `Status` starts a new burst (+10, not added to anything).

Check: unit tests pass. Compose previews still render, if any exist for the OSD.

### 2. `InputInjector.wakeHover`

File: `input/InputInjector.kt`.

- Add `fun wakeHover(x: Float, y: Float)`. It calls `hover(x + WAKE_JIGGLE_PX, y, force = true)`,
  then `hover(x, y, force = true)`. Put `WAKE_JIGGLE_PX = 2f` in the companion, or in
  `InputTuning` if the coder prefers all tunables there. The KDoc says why: the page must see a
  real movement for `mousemove`-based control bars, and the centre is never on the control bar.
- Nothing calls it yet.

Check: builds and lint is clean. Not unit-testable (MotionEvent); covered by the UI test in step 6.

### 3. Controller: Up/Down in D-pad full screen wake the controls

Files: `input/RemoteInputController.kt`, `ui/RemoteInputLayer.kt`,
`src/test/.../input/RemoteInputControllerTest.kt`.

- New `InputCommand.WakeControls` (`data object`) with KDoc: "Full-screen video with D-pad as
  the base mode: Up/Down show the player's controls and the OSD; the mode doesn't change".
- `videoKeyDown`, `RemoteKey.Up, RemoteKey.Down`: if `baseMode == InputMode.DPad`, return
  `KeyResult(true, listOf(InputCommand.WakeControls))`. Otherwise keep the current switch to
  `FullscreenPointer`. Repeats are already dropped at the top of `videoKeyDown`. `videoKeyUp`
  already swallows Up/Down UPs.
- Update the KDoc of `InputMode.FullscreenVideo` ("Up/Down = [FullscreenPointer] in pointer base
  mode, [InputCommand.WakeControls] in D-pad base mode") and `InputMode.DPad`.
- `InputSession.apply`: `InputCommand.WakeControls -> wakeVideoControls()`. The new private
  function computes the centre of `injector.target` (`width / 2f`, `height / 2f`, in view px),
  calls `injector.wakeHover`, and calls `showStatusOsd()`. `showStatusOsd()` runs
  `osd.show(OsdEvent.Status)` only if `media.activeVideo.value != null`.
- Optional, small: `showPointerOverVideo()` (Pointer base) may also use `wakeHover` at the
  pointer instead of `hoverAtPointer(force = true)`, for the same "same position" reason. The
  coder decides; mention it in the walkthrough.
- Tests:
  - D-pad base, full screen: Up DOWN → consumed, `[WakeControls]`, mode stays `FullscreenVideo`.
    Up UP → consumed, no commands. Same for Down. An Up repeat → `ConsumedNoOp`.
  - D-pad base: after Up, Right → `Media(SeekBy(10))`; OK → `Media(TogglePlay)`.
  - Pointer base: the existing test "up or down switches to the pointer, whose stray key up is
    ignored" still passes unchanged.
  - D-pad turned off during full screen (`setDPadMode(false)`) → Up now switches to
    `FullscreenPointer`. Turned on during full screen → Up wakes. The base mode decides at key
    time.

Check: unit tests pass.

### 4. The pointer fading out over a full-screen video returns to video control

Files: `input/RemoteInputController.kt`, `ui/RemoteInputLayer.kt`,
`src/test/.../input/RemoteInputControllerTest.kt`.

- Controller: `fun fullscreenPointerFaded(): List<InputCommand>`. In `FullscreenPointer` with
  `held.isEmpty()` and `okDownAtMs == null` it returns `switchMode(InputMode.FullscreenVideo)`.
  Otherwise it returns an empty list. No `PointerVisibility` is needed: the pointer is already
  hidden. KDoc: the rule "visible pointer = arrows move it; no pointer = arrows control the video".
- `InputSession.onPointerFaded()` calls `apply(controller.fullscreenPointerFaded())`.
- The auto-hide `LaunchedEffect` in `RemoteInputLayer` calls `session.onPointerFaded()` right after
  `state.visible = false`, before the fade animation. Add `session` to the effect's keys, or read
  it inside; it is stable per layer. The other modes are not affected: the controller ignores the
  call outside `FullscreenPointer`.
- Make sure `apply()` runs, so `session.mode` updates and the `fullscreenPointerBack` step turns
  off. After the fade, one Back leaves full screen.
- Tests:
  - Enter full screen (Pointer base), Up → `FullscreenPointer`. `fullscreenPointerFaded()` → mode
    `FullscreenVideo`. Then Left → `SeekBy(-10)`, OK DOWN → `TogglePlay`.
  - The same from D-pad base after the menu switched the base to Pointer, then back.
  - No-op in `Pointer`, `DPad`, `Scroll`, `FullscreenVideo`: empty list, mode unchanged.
  - No-op while an arrow is held in `FullscreenPointer` (the pointer can't fade then anyway; this
    guards the race), and while OK is held.

Check: unit tests pass.

### 5. Page-filling player in D-pad mode: Up/Down wake the controls too

Files: `browser/spatial/SpatialNavDriver.kt`, `ui/RemoteInputLayer.kt`.

- `SpatialNavDriver`: expose `val playerCentre: ViewportPoint?`. It is the ring's centre (the
  `anchor` set in `focus`) while `onPlayer` is true, else null. KDoc explains it is a fraction of
  the viewport.
- `InputSession.onSpatialMove`: before the existing logic, if the direction is Up or Down,
  `controlsPlayer` is true, `!isRepeat` and `spatial.playerCentre` is not null, then call
  `injector.wakeHover(c.fx * webView.width, c.fy * webView.height)` and `showStatusOsd()`. After
  that, fall through to `spatial.move(direction, isRepeat)` exactly as today, so the ring still
  leaves the player when there is something above or below.
- Update the KDoc on `InputMode.DPad` and `controlsPlayer`.

Check: builds. Logic is glue only. The pure part (`controlsPlayer` decision) is unchanged. Manual
case F.7.

### 6. UI test with a local full-screen video fixture

Files: `app/src/androidTest/assets/fixtures/fullscreen-video.html` (new),
`app/src/androidTest/java/com/umuieme/videowebbrowser/FullscreenVideoKeysTest.kt` (new).

Fixture (no network, no binary asset):
- `<title>fullscreen-video</title>`.
- A large button `#fs` ("Full screen") centred on the screen: the pointer starts at the centre,
  and the D-pad's first ring goes to the item nearest the top-left anchor. Keep it the item
  nearest the top-left too: nothing else above or left of it.
- `<div id="box">` holding `<video id="v">` (about 320×180) in the bottom-right corner.
- The script builds a silent WAV in memory: 8 kHz, 8-bit mono, 120 s, about 960 KB of 0x80
  bytes with a 44-byte RIFF header. It turns it into a `Blob` and sets
  `v.src = URL.createObjectURL(blob)`. A `<video>` element plays audio-only media, so this gives
  a real, seekable 120 s media element the media agent tracks and controls. No file needed.
- `#fs` click → `box.requestFullscreen(); v.play();`. A native tap is a user gesture, and
  WebView then calls `onShowCustomView`.
- `window.vwbMoves = 0; document.addEventListener('mousemove', () => vwbMoves++, true);` counts
  hover wake-ups.

Test class (extends `BrowserTestHarness`; keys through `pressRemote`, which keeps a real device
id):
- Helper `enterFullscreenDPad()`: `launchOnSite(navigationMode = DPad)`, `loadFixture`, wait for
  WebView focus (like `SpatialNavigationTest.launchDPad`). `pressRemote(DPAD_DOWN)` and wait until
  `activeId() == "fs"`. `pressRemote(DPAD_CENTER)`, then wait until
  `evalJs("!!document.fullscreenElement") == "true"` and `evalJs("v.paused") == "false"`. Wait a
  further ~1 s so the agent's `state` report (activeVideo) has arrived.
- `okAndPlayPauseToggleAndArrowsSeekInDPadFullScreen`: Right twice → `v.currentTime` ≥ 19.
  Left → about 10 lower. OK → `v.paused == true`. `KEYCODE_MEDIA_PLAY_PAUSE` → `false`.
- `upAndDownWakeTheControlsAndKeepVideoControl`: read `vwbMoves`. Up → wait until `vwbMoves`
  increased. Right → `currentTime` increases by about 10 (so no pointer took the arrows). Down →
  `vwbMoves` increases again.
- `videoControlStillWorksAfterTheControlsHide` (the bug report): Up, then
  `awaitMainLooper(IDLE_HIDE_MS + FADE_OUT_MS + 500)`. Right → seeks, OK → pauses.
- `pointerFadingOutReturnsToVideoControl` (Pointer base): launch with `NavigationMode.Pointer`,
  `pressRemote(DPAD_CENTER)` clicks `#fs` at the centre, wait for full screen and playback. Up
  (pointer shows). Wait past the pointer's idle hide, polling with `waitUntil` so the compose
  clock advances (see the harness note on `LaunchedEffect` delays). Right → `currentTime`
  increases by about 10 instead of the pointer moving. Then one Back → `document.fullscreenElement`
  is null (the fade turned the pointer Back step off).
- Back at the end of each test leaves full screen, so the next test starts clean. `@After`
  already closes the Activity.

Check: `./gradlew connectedDebugAndroidTest` on `TV_API_31` (started headless if no device), at
least this class and `SpatialNavigationTest`. If audio playback of the blob is refused on the
emulator image, `v.play()` rejects and `paused` stays true. The coder then sets `v.muted = true`
in the fixture; muted playback is always allowed.

### 7. Docs

Files: `docs/TESTING.md`, `docs/PROGRESS.md`.

- Add the "Bug fixes" section below (after "Review fixes before the first release").
- Mark the superseded expectations, the way older cases are marked (`*Changed by F.x*`):
  - 4.11 / 4.12 / 4.13: add "*The pointer also returns to video control by itself when it fades,
    see F.5.*"
  - 7.27 and 9.27: "Up = pointer over the video" → "*Changed by F.3: in D-pad mode Up/Down show
    the controls; the pointer is used in Pointer mode.*"
  - 9.40: "*Now also shows the player's controls first, see F.7.*"
- `PROGRESS.md`: add a short "Fixes after the milestones" list with one line for this fix. Don't
  touch the milestone checklist lines the orchestrator ticks.

Check: the docs read correctly; `assembleDebug lint test` still passes.

## Manual TV cases for docs/TESTING.md

```markdown
## Bug fixes

### D-pad keys in full-screen video

Use a video site in **D-pad mode** (menu > Switch mode if needed), plus one site in Pointer mode
for F.5. (UI) = also covered by FullscreenVideoKeysTest.

| # | Steps | Expected result |
|---|-------|-----------------|
| F.1 | D-pad mode: start a video and put it full screen (the player's full-screen button, or OK on a player that goes full screen itself). Don't touch the remote until the player's controls have hidden (about 5–10 s). Press OK. (UI) | The video pauses, with the "❚❚ Paused" OSD. OK again plays. |
| F.2 | Same, controls hidden: press Right, then Left. Hold Right for 3 s. (UI) | Right/Left skip 10 s forward/back with the OSD; holding seeks repeatedly and speeds up, as in 4.7–4.9. |
| F.3 | Same, controls hidden: press Up, then wait and press Down. (UI) | Each press brings back the player's controls (and the app's OSD with Playing/Paused and the time). No pointer appears. |
| F.4 | Right after F.3, while the controls are still showing, press Right and OK. | Right still skips 10 s and OK still pauses: the arrows never move into the player's control bar. |
| F.5 | Pointer mode: video full screen, press Up (pointer appears), then leave the remote alone until the pointer fades. Press Right, then OK. (UI) | Right seeks 10 s and OK pauses, without first showing the pointer. One Back leaves full screen. |
| F.6 | D-pad mode, full screen: press Play/Pause on the remote with the controls hidden. | Toggles play/pause, as before. |
| F.7 | D-pad mode on a player page that fills the screen without real full screen (ring on the player, video playing). Wait for the controls to hide, press Up. | The player shows its controls and the OSD appears. If the page has items above the player, the ring moves to them as before (9.40). |
| F.8 | D-pad mode, full screen: hold Back, menu > Switch mode (to Pointer), close the menu, press Up. | The pointer appears over the video (for subtitles/quality). Back hides it; Back again leaves full screen, back in Pointer mode. |
| F.9 | With `adb logcat` running on a debug build, repeat F.1 on your own site. | The log shows `TogglePlay -> Agent (fullscreen=true)`. If it shows `NativeKeys` instead, note the site: the agent doesn't see its video (separate fix). |
| F.10 | D-pad mode, full screen, controls hidden: press Back. | Full screen closes; you're back in D-pad mode with the ring, as in 9.27. |
```

## Risks and open questions

1. **DECISION NEEDED: what Up/Down do in D-pad full screen.**
   - **(Recommended) Wake the controls only.** The player's controls and the app's OSD show, and
     the remote stays in video control. This is what the bug report asks for, and Left/Right keep
     seeking straight after. The pointer over the video is still one step away: hold Back > Switch
     mode, then Up (F.8). That also switches the site to Pointer, which it remembers.
   - (B) Keep today's behaviour, where Up/Down show the pointer and the controls, and only add the
     fade-return (step 4). Smaller change, but for 5 s after Up the arrows move a pointer instead
     of seeking, which is the confusion in the report. Switching to B is a one-line change in
     step 3, plus the TESTING.md notes.
   - (C) Recommended option plus hold OK in full screen = temporary pointer. OK would then have to
     act on key UP (to tell short from long), and the "long OK does nothing in full screen" rule
     (6.14) would change. Not recommended for a bug fix. It could come later if subtitles in
     D-pad mode turn out to matter.
2. **The fade-return also changes Pointer mode slightly.** If the user stops for 5 s in a
   player's subtitle menu, the next Left/Right seeks instead of moving the pointer. Down or Up
   brings the pointer back at the same spot. This is deliberate: the pointer is invisible at that
   point, and the "visible pointer = arrows move it" rule is easy to predict. No decision needed
   unless Umesh disagrees.
3. **Hover may not wake every player.** Players that show controls only on `click`/`touch`, not
   `mousemove`, won't react to Up/Down. Tapping the video would usually toggle play, which is
   worse, so we don't. The app's OSD still gives play state and time.
4. **The jiggle and mouse position.** After a wake the mouse rests at the video centre. Players
   that hide controls only on `mouseleave` would keep them up. Most hide on idle. If one doesn't,
   the fallback is to finish the wake with a hover at the bottom-right corner. Leave this until
   it is seen on the TV.
5. **UI test media.** The in-memory WAV relies on the emulator's WebView playing a blob URL in a
   `<video>`. If it's refused, use `muted = true` (step 6). If full screen through
   `requestFullscreen` doesn't trigger `onShowCustomView` on the emulator image, keep the
   controller unit tests and mark the UI tests `@Ignore` with a reason. Report that to the
   orchestrator rather than testing against a real site.
6. **Agent not knowing the video** (F.9). Out of scope here. If F.9 shows `NativeKeys` on
   Umesh's site, plan a follow-up for the media agent (for example videos in closed shadow roots).

## Done when

- [ ] In D-pad full screen, OK and Play/Pause toggle play/pause, and Left/Right seek, whether or
      not the player's controls are showing (unit + UI tests, F.1–F.4, F.6).
- [ ] In D-pad full screen, Up/Down wake the player's controls (native hover jiggle at the video
      centre) and show the OSD, and the mode stays `FullscreenVideo` (unit + UI tests, F.3).
- [ ] In either base mode, the pointer over a full-screen video fading out returns to video
      control, and the next Back leaves full screen (unit + UI tests, F.5).
- [ ] Pointer-mode Up/Down over full-screen video still show the pointer (existing test, F.8).
- [ ] D-pad ring on a page-filling player: Up/Down wake the controls and OSD, and the ring still
      moves when there is somewhere to go (F.7).
- [ ] `RemoteInputControllerTest` and `OsdTest` cover the new paths. `FullscreenVideoKeysTest`
      passes on `TV_API_31` with the local fixture only.
- [ ] `./gradlew assembleDebug lint test` passes. No new dependencies, no new JS files, no
      changes to `MainActivity`, Back handling, signing or release config.
- [ ] `docs/TESTING.md` has the "Bug fixes" section (F.1–F.10), and the superseded cases (4.11–4.13,
      7.27, 9.27, 9.40) are annotated. `PROGRESS.md` lists the fix.
