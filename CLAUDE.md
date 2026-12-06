# Video Web Browser – project context

## What this is
A native Android TV browser (Kotlin + Jetpack Compose for TV) focused on watching videos on
websites with a TV remote. Video playback comes first: smooth full-screen video, remote keys
that control the player, and getting past popups and redirects to reach the video. General
browsing (an on-screen pointer, a scroll mode for dialogs and lists, Back closes site popups)
exists to support that. Personal use on my TCL 55QM5K (Google TV, Android TV OS 12). Also a
public portfolio repo, so code quality, README and CI matter.

## Decisions (already made, don't revisit unless I ask)
- Native Kotlin, not Flutter.
- Compose for TV (androidx.tv) for all app UI; the WebView is a classic View hosted via AndroidView.
- Remote keys are handled in Activity.dispatchKeyEvent, not Compose key modifiers.
- Single module, single Activity, MVVM: one ViewModel exposing a StateFlow of UI state.
- Manual dependency injection with a small AppContainer (no Hilt).
- Settings stored with DataStore Preferences.
- Injected JavaScript lives in assets/js/*.js, not inline strings.
- minSdk 28; compileSdk tracks the latest stable Android release (currently 37);
  latest stable library versions; JDK 17; Gradle Kotlin DSL + version catalog.
- targetSdk tracks compileSdk (currently 37), with predictive back opted out via
  android:enableOnBackInvokedCallback="false" on <application>, so KEYCODE_BACK still reaches
  dispatchKeyEvent on all devices. Google calls that opt-out temporary; when a future targetSdk
  ignores it, hold-Back = menu needs a redesign.
- Back is detected in dispatchKeyEvent for hold-to-open-menu, and short presses are forwarded
  to OnBackPressedDispatcher. This depends on the predictive-back opt-out above.
- The repo is generic ("tv-web-shell"): the site URL is set at first run, never hardcoded.
- Only rely on remote keys every remote has: arrows, OK, Back, Play/Pause.
  Hold OK cycles the modes D-pad → Pointer → Scroll → D-pad (short OK or Back in Scroll returns
  to Pointer; the site remembers D-pad/Pointer); hold Back = app menu.


## Planned packages
ui/ (Compose screens, pointer overlay, OSD, menu), browser/ (WebView setup, navigation policy,
fullscreen video; browser/media/ for the media agent bridge), input/ (input mode state machine, pointer physics, input injector),
data/ (SettingsRepository), assets/js/.

## Milestones
1. Skeleton: TV manifest, Gradle config, banner, GitHub repo, CI building the debug APK
2. Full-screen WebView + first-run URL screen + DataStore settings
3. Pointer mode
4. Video playback: fullscreen video, player remote controls, media keys,
   screen-on, DRM permission
5. Navigation policy: popup/redirect/intent:// blocking, domain allowlist,
   ad-domain blocking
6. Scroll mode + Back handling (close site popups, go back, hold Back detection)
7. Settings screen and menu, zoom, desktop UA, D-pad mode, icon and banner
8. Onboarding, sites & home screen: first-run setup (navigation mode, theme, first
   site), Room database, home grid of user-added sites (add/edit/reorder/delete,
   favicon or letter tile), open site → Back returns home, resume last page per site,
   policy trusts the current site (allowlist stays global), migrate old homeUrl,
   Navigation 3
9. D-pad spatial navigation (upgrade of the Milestone 7 D-pad mode): JS spatial
   navigation (clickable detection, directional scoring, highlight ring, auto-scroll,
   modal focus trap, scroll when no candidate), OK = native tap, hold OK switches to
   Pointer, mode remembered per site
10. Address bar, history, bookmarks: URL/search field with suggestions from history
    and bookmarks, history screen (clearable), bookmarks screen; add Back, Forward,
    Refresh, Home, Address bar, Bookmark page, Bookmarks, History and Switch mode to
    the existing menu
11. Settings additions & polish: theme light/dark/system, default navigation mode,
    search engine, force-dark websites, ad blocking toggle, clear
    history/cookies/cache, replay onboarding, consistent themes, dead-code cleanup
12. Release build & GitHub Releases: signed release APK built by GitHub Actions.
    Release signing config read from environment variables (CI) or an untracked
    keystore.properties (local), never committed; without them the release build still
    assembles, unsigned. New release workflow triggered by pushing a `v*` tag (e.g. v1.0.0)
    and by manual run (workflow_dispatch): decode the keystore from GitHub secrets,
    run lint and unit tests, build the release APK, create a GitHub Release for the tag
    with the APK attached and auto-generated notes. versionName comes from the tag and
    versionCode from the tag or run number (local builds keep a default). Verify R8 keeps
    the @JavascriptInterface bridges and that the release APK runs. Debug build gets an
    applicationIdSuffix so debug and release can be installed side by side. Existing CI
    keeps building debug on PRs. README: install from GitHub Releases (sideload on Google
    TV) and how to cut a release; docs/RELEASING.md with one-time keystore creation and
    the secrets to add (KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD).
    I create the keystore, add the secrets and push the tag myself.

## How to work with me
- I'm an experienced Flutter/web developer, newer to native Android. Explain Android-specific
  concepts briefly when they come up (manifest, Gradle, lifecycle, Compose for TV).
- Work in small steps. For each file you create or change, explain what the file or section
  is for and why each important part is there, the way a code walkthrough would. Don't just
  list the changes.
- I do manual testing on the TV at the end, not after each milestone. After each step,
  run ./gradlew assembleDebug lint test and fix failures, but don't ask me to test on
  the TV.
- Keep docs/TESTING.md up to date: for each milestone, add a section with the manual
  test cases for the TV (steps + expected result), so I have one complete checklist for
  final testing.
- Don't add dependencies beyond what the current milestone needs.
- Only the /milestone orchestrator runs git, and only `git add` and `git commit` after a
  milestone passes review and tests. Never push, amend, reset, rebase or force anything.
- Never change signing or secrets without asking first.
- Never change signing or secrets without asking first.
- Don't suggest commit messages unprompted. When I ask, suggest conventional commit
  messages (feat:, chore:, fix:) that I can use.
- Milestones run through /milestone: planner → coder → reviewer → tester. Plans live in
    docs/plans/, progress in docs/PROGRESS.md.
- Exception to the no-git rule: the reviewer may run read-only `git status` and `git diff`.
- Milestone commits go to the `develop` branch. Pushing and PRs happen only through /ship,
  which I run myself. PRs go develop → main, merged by me with a merge commit.

## Testing setup
- UI tests run on the Android TV emulator `TV_API_31` (API 31, Google TV, 1080p),
  started headless if no device is connected. My TCL TV over adb also works.
- Web behaviour is tested with local HTML fixtures in app/src/androidTest/assets,
  never with real websites.