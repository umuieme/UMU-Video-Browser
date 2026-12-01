# Milestone 12: Release build & GitHub Releases

> Note: CLAUDE.md's milestone list stops at 11. This plan follows the brief from the /milestone
> orchestrator. Umesh may want to add item 12 to CLAUDE.md himself; agents don't edit it.

## Goal

Pushing a tag such as `v1.2.3` builds a signed, R8-optimized release APK on GitHub Actions and
publishes it on the repo's Releases page with generated notes, so the TV (and anyone reading the
portfolio repo) can install a real release instead of a debug build. The debug build gets its own
application id (`.debug`) and label, so debug and release can be installed side by side. Builds
without a keystore (local `./gradlew assembleDebug lint test`, PR CI) keep working exactly as
today.

## Out of scope

- Play Store publishing, AAB bundles, Play App Signing, in-app update checks, F-Droid.
- Changing app behaviour, UI or features. The only visible change is the debug label and the
  version shown in Settings → About.
- Removing `packageScope` / turning R8 on for the app's own code (DECISION NEEDED 5).
- Pre-release tags (`v1.2.0-rc.1`), changelog files, release branches (DECISION NEEDED 7).
- Bumping GitHub Action majors in `android.yml` beyond what is listed here; new action versions
  stay consistent with the ones `android.yml` already pins (`@v4`).
- targetSdk stays 35. No new Gradle or library dependencies.
- No keystore, password or secret is ever created, committed or printed by the coder. Umesh
  creates the keystore, adds the four GitHub secrets and pushes tags himself. No git commands.

## Technical approach

### Overview

```
git tag v1.2.3 && git push --tags            (Umesh)
        │
        ▼
release.yml  ── job "build" (permissions: contents: read, uses the signing secrets)
        │       1. check the 4 secrets exist → else ::error:: listing the missing names, exit 1
        │       2. scripts/version-from-tag.sh v1.2.3 → name=1.2.3, code=10203
        │       3. decode KEYSTORE_BASE64 → $RUNNER_TEMP/release.jks
        │       4. ./gradlew test assembleRelease -Pvwb.versionName=1.2.3 -Pvwb.versionCode=10203
        │                -Pvwb.requireReleaseSigning=true      (env VWB_KEYSTORE_FILE, ...)
        │       5. apksigner verify + scripts/check-release-apk.sh (R8 kept the bridge)
        │       6. rename to VideoWebBrowser-1.2.3.apk + .sha256, upload-artifact
        ▼
        job "publish" (needs: build, only on tag refs, permissions: contents: write, no secrets)
                download-artifact → gh release create v1.2.3 *.apk *.sha256 --generate-notes --verify-tag
```

### Android concepts involved (short)

- **Signing.** Android refuses to install an APK that isn't signed, and only lets an update
  replace an installed app when both are signed with the same key. Debug builds are signed
  automatically with a per-machine debug key in `~/.android/debug.keystore`. A release key is a
  keystore file (`.jks`, PKCS12) that must be kept forever: lose it and no future APK can update
  the installed app. In Gradle, `signingConfigs { create("release") { storeFile, storePassword,
  keyAlias, keyPassword } }` plus `buildTypes.release.signingConfig = ...` makes
  `assembleRelease` produce `app-release.apk`. Without a signing config AGP still builds, but the
  output is `app-release-unsigned.apk`, which is what we want for PR CI and local builds.
- **versionCode / versionName.** `versionCode` is an integer Android compares to decide whether an
  APK is an upgrade (a lower one is refused as a downgrade); `versionName` is the human string shown
  in Settings → About (`BuildConfig.VERSION_NAME`, already used by `SettingsScreen`).
- **applicationId vs namespace.** `applicationId` is the identity of the installed app (the
  "package name" adb and the launcher see); `namespace` is the Kotlin/Java package for `R` and
  `BuildConfig`. `applicationIdSuffix = ".debug"` changes only the former, so no source file moves
  and `com.umuieme.videowebbrowser.R` / `BuildConfig` stay where they are.
- **R8.** The release build type already has AGP's new `optimization { enable = true; packageScope
  = setOf("androidx.**", "kotlin.**", "kotlinx.**") }`. With `packageScope`, R8 only shrinks and
  renames those library packages; the app's own `com.umuieme.videowebbrowser.**` code is left as it
  is. `optimization.enable` also turns on resource shrinking.

### Configuration cache

`gradle.properties` has `org.gradle.configuration-cache=true`. All reads of environment variables,
Gradle properties and `keystore.properties` in `app/build.gradle.kts` must go through Gradle's
`providers` API (`providers.environmentVariable(...)`, `providers.gradleProperty(...)`,
`providers.fileContents(...)`), never `System.getenv` or `File.readText`, so Gradle records them
as cache inputs and rebuilds the configuration when they change.

### Versioning

`app/build.gradle.kts` reads:

| Gradle property | Default (local) | Set by release.yml |
|---|---|---|
| `vwb.versionName` | `0.1.0` (today's value) | `1.2.3` from tag `v1.2.3` |
| `vwb.versionCode` | `1` (today's value) | `major*10000 + minor*100 + patch` (`v1.2.3` → `10203`) |

The properties are namespaced (`vwb.`) so they can't clash with Gradle's own `version`. A
`vwb.versionCode` that isn't a positive integer fails configuration with a clear `GradleException`.
The debug build type gets `versionNameSuffix = "-debug"`, so Settings → About tells the two builds
apart.

Tag parsing lives in `scripts/version-from-tag.sh` (bash, no dependencies) so it can be tested on
its own: it accepts only `^v(0|[1-9][0-9]{0,2})\.([0-9]|[1-9][0-9])\.([0-9]|[1-9][0-9])$`
(minor and patch 0–99, major 0–999, so the code stays far below Android's limit of 2100000000),
rejects `v0.0.0` (code 0), and prints `name=…` and `code=…` lines suitable for `$GITHUB_OUTPUT`.
DECISION NEEDED 2 covers tag-derived codes versus `github.run_number`.

### Signing config (env first, then keystore.properties, else unsigned)

```
VWB_KEYSTORE_FILE, VWB_KEYSTORE_PASSWORD, VWB_KEY_ALIAS, VWB_KEY_PASSWORD   (CI)
        │ all four set? ──yes──▶ use them
        no
        ▼
<repo root>/keystore.properties (git-ignored)   storeFile, storePassword, keyAlias, keyPassword
        │ file exists and all four keys set? ──yes──▶ use them (storeFile relative to repo root)
        no
        ▼
no signingConfigs.release → assembleRelease writes app-release-unsigned.apk
        unless -Pvwb.requireReleaseSigning=true → GradleException naming what is missing
```

- A small private function in `app/build.gradle.kts` (e.g. `releaseSigningValues(): SigningValues?`)
  returns the four values or `null`; a half-configured source (say three env vars) is treated as
  missing and named in the error, never silently mixed with the other source.
- The error message lists missing *names* only, never values.
- `requireReleaseSigning` exists so a tag build can't quietly publish an unsigned APK if, for
  example, an env var name is mistyped. The workflow's own secret check (below) gives the
  friendlier message first; the Gradle check is the backstop.
- `.gitignore` already ignores `*.jks`, `*.keystore`, `keystore.properties`, `*.apk`, `*.aab`;
  nothing to add. A committed `keystore.properties.example` (placeholder values, no secrets)
  documents the format.

### R8 and the JavaScript bridge

Checked in the code:

- There is **no `@JavascriptInterface`** and no `addJavascriptInterface` anywhere. The only
  page → app bridge is `MediaController`, which implements `WebViewCompat.WebMessageListener` and
  is registered with `WebViewCompat.addWebMessageListener(webView, "vwbMedia", ...)`. Every other
  page call is `evaluateJavascript` with a callback lambda, parsed with `org.json` (a platform
  class). No reflection on app classes (`Class.forName`, `getIdentifier`) exists.
- `onPostMessage` is called through the `WebMessageListener` interface from `androidx.webkit`, so
  R8 sees the call and keeps it even if app code were in scope. And today the app package is
  outside `packageScope`, so R8 doesn't touch it at all. AGP's default rules (included by the new
  DSL unless `keepRules.includeDefault = false`) already keep `@JavascriptInterface` methods, in
  case one is added later.
- Room 3 and DataStore ship their own consumer keep rules; the injected JS is in `assets/`, which
  R8 and resource shrinking don't touch.

So **no keep rules are planned**. Instead a check guards it: `scripts/check-release-apk.sh <apk>`
uses `apkanalyzer` (Android SDK cmdline-tools; present on GitHub's Ubuntu runners) to assert that
the APK's dex still defines `com.umuieme.videowebbrowser.browser.media.MediaController` with an
`onPostMessage` method, that `assets/js/media-agent.js` (and the other `assets/js/*.js` files
listed in the script) are in the APK, and prints the manifest's application id, versionName and
versionCode. If a future change (dropping `packageScope`) makes this fail, the fix is a narrow
rule in `app/src/main/keepRules/webview-bridge.keep` (AGP 9.3+ location for keep rules).

`packageScope` needs `android.r8.gradual.support=true` in `gradle.properties` according to the
Android docs ("Optimize specified packages with packageScope"). The property isn't there today, so
step 1 first checks whether `assembleRelease` builds at all and adds the property only if AGP 9.5.3
asks for it.

### Release workflow

`.github/workflows/release.yml`:

- **Triggers:** `push: tags: ['v*']` and `workflow_dispatch` (DECISION NEEDED 6: dispatch is a
  dry run that builds and uploads the signed APK as a workflow artifact, no Release).
- **Permissions:** top level `contents: read`. Only the `publish` job gets `contents: write`, and
  that job never sees the signing secrets; the `build` job that holds the secrets has a read-only
  token. This is the least-privilege split.
- **Concurrency:** `group: release-${{ github.ref }}`, `cancel-in-progress: false` (never kill a
  half-published release).
- **Actions:** `actions/checkout@v4`, `actions/setup-java@v4` (temurin 17), `gradle/actions/setup-gradle@v4`,
  `actions/upload-artifact@v4`, `actions/download-artifact@v4`, matching `android.yml`.
- **Secret check:** secrets can't be used in `if:` expressions, so the step maps them to `env:` and
  a bash loop reports every empty one: `::error title=Missing signing secrets::Add KEY_ALIAS,
  KEY_PASSWORD in Settings → Secrets and variables → Actions (see docs/RELEASING.md)` then `exit 1`.
- **Version:** tag builds run `scripts/version-from-tag.sh "$GITHUB_REF_NAME" >> "$GITHUB_OUTPUT"`;
  an invalid tag fails here with the expected format in the message. Dispatch builds use
  `vwb.versionName=0.0.0-ci.${{ github.run_number }}` and the default code.
- **Keystore:** `echo "$KEYSTORE_BASE64" | base64 --decode > "$RUNNER_TEMP/release.jks"` (RUNNER_TEMP
  is wiped after the job), then `VWB_KEYSTORE_FILE=$RUNNER_TEMP/release.jks` and the other three env
  vars for the Gradle step only.
- **Build:** `./gradlew test assembleRelease -Pvwb.versionName=… -Pvwb.versionCode=…
  -Pvwb.requireReleaseSigning=true`. (`assembleRelease` also runs `lintVitalRelease`.)
- **Verify:** `apksigner verify --print-certs` (latest `$ANDROID_HOME/build-tools/*`) on
  `app/build/outputs/apk/release/app-release.apk` — referencing the exact signed file name means
  an unsigned build fails here too — then `scripts/check-release-apk.sh`. The printed certificate
  SHA-256 lets Umesh confirm it's his key.
- **Package:** copy to `VideoWebBrowser-<name>.apk`, write `VideoWebBrowser-<name>.apk.sha256`
  (`sha256sum`), upload both as artifact `release-apk` (`if-no-files-found: error`).
- **Publish (tag refs only, `if: startsWith(github.ref, 'refs/tags/v')`):** download the artifact
  and run `gh release create "$GITHUB_REF_NAME" VideoWebBrowser-*.apk* --repo "$GITHUB_REPOSITORY"
  --title "$GITHUB_REF_NAME" --generate-notes --verify-tag` with `GH_TOKEN: ${{ github.token }}`.
  The `gh` CLI is preinstalled on GitHub runners, so no third-party release action is needed
  (DECISION NEEDED 3). If the release already exists, `gh` fails with a clear message.
- If a tag build fails because secrets were missing, Umesh adds them and uses **Re-run all jobs**
  on that run; re-runs read the current secrets, so no new tag is needed.

### Debug applicationIdSuffix

`buildTypes.debug { applicationIdSuffix = ".debug"; versionNameSuffix = "-debug" }` plus
`app/src/debug/res/values/strings.xml` overriding `app_name` with `VideoWebBrowser Debug` (a build
type source set overrides `main` resources of the same name; `resValue` would clash with the
existing string). Consequences checked in the repo:

| Area | Effect |
|---|---|
| `R`, `BuildConfig`, sources | Unchanged (namespace stays `com.umuieme.videowebbrowser`). `BuildConfig.APPLICATION_ID` changes but isn't used. |
| androidTest | Test APK becomes `com.umuieme.videowebbrowser.debug.test`; AGP sets the instrumentation target automatically. Tests use `targetContext` and never hardcode the id, so nothing changes. One full `connectedDebugAndroidTest` run confirms it. |
| Backup rules, manifest, providers | No `${applicationId}` or hardcoded authorities anywhere; backup rules use relative domains. Backups are kept per id, so debug and release back up separately. |
| Data (DataStore, Room, favicons, WebView cookies) | Per installed app. Debug and release no longer share sites, history or logins. |
| **The TV's current install** | Today's debug builds are installed as `com.umuieme.videowebbrowser` with the debug key. The release APK uses that same id with the release key, so Android refuses it (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) until the old debug install is uninstalled, which deletes its sites, history and bookmarks. DECISION NEEDED 1. |
| Docs | README and TESTING.md commands that use the package name (`monkey -p`, `pm clear`, `run-as`, `bmgr`) need `.debug` for debug builds. |

## Steps

Each step ends with `./gradlew assembleDebug lint test` passing (CLAUDE.md), plus the listed check.

### 1. Baseline the release build

- Files: none expected; `gradle.properties` only if needed.
- Run `./gradlew assembleRelease` on the current code. If AGP reports that `packageScope` needs
  `android.r8.gradual.support=true`, add that line to `gradle.properties` with a comment pointing to
  the "Optimize specified packages with packageScope" doc. If R8 reports missing classes or other
  errors, stop and report them (don't add broad `-dontwarn`/`-keep` rules).
- Check: `app/build/outputs/apk/release/app-release-unsigned.apk` exists. Note its size and the
  debug APK's size in the hand-off for the reviewer.

### 2. Version name and code from Gradle properties

- Files: `app/build.gradle.kts`.
- Read `vwb.versionName` / `vwb.versionCode` with `providers.gradleProperty(...)`, defaults
  `0.1.0` / `1`; validate the code (positive `Int`) with a `GradleException` that names the
  property and the bad value. Add `versionNameSuffix = "-debug"` to a new `debug { }` block.
  Comment both: where the values come from (release.yml) and why the suffix exists.
- Check: `./gradlew assembleDebug -Pvwb.versionName=9.8.7 -Pvwb.versionCode=90807`, then
  `apkanalyzer manifest version-name|version-code app/build/outputs/apk/debug/app-debug.apk`
  shows `9.8.7-debug` / `90807`. `-Pvwb.versionCode=abc` fails with the clear message. Without
  properties the values are `0.1.0-debug` / `1`.

### 3. Debug application id and label

- Files: `app/build.gradle.kts` (`applicationIdSuffix = ".debug"` in `debug { }`, with a comment
  on why: side-by-side install, separate data), new `app/src/debug/res/values/strings.xml`
  (`app_name` = `VideoWebBrowser Debug`, with a comment that it overrides `main`).
- Check: `apkanalyzer manifest application-id` on the debug APK prints
  `com.umuieme.videowebbrowser.debug`; `aapt2 dump badging` (or apkanalyzer resources) shows the
  debug label. Run the full instrumented suite once on `TV_API_31`:
  `./gradlew connectedDebugAndroidTest` passes unchanged. Lint has no new warnings about the
  duplicate string (build-type override is the supported pattern).

### 4. Optional release signing

- Files: `app/build.gradle.kts`, new `keystore.properties.example` (repo root; placeholders only,
  comment that the real file is git-ignored and see docs/RELEASING.md).
- Add the env → `keystore.properties` → unsigned resolution described above, using `providers`
  (`fileContents(rootProject.layout.projectDirectory.file("keystore.properties")).asText` parsed
  with `java.util.Properties`). Create `signingConfigs.release` and assign it to
  `buildTypes.release` only when values are found. Read `vwb.requireReleaseSigning` and throw
  a `GradleException` listing the missing names when it is `true` and nothing complete was found.
  Short comments explaining each source and why unsigned is the fallback.
- Check (all with `--configuration-cache`, which is on by default):
  - No env, no file: `./gradlew assembleRelease` → `app-release-unsigned.apk`; `assembleDebug
    lint test` unaffected.
  - `./gradlew assembleRelease -Pvwb.requireReleaseSigning=true` → fails, message lists the four
    names.
  - Throwaway keystore created **outside the repo** in the session scratch/temp dir with
    `keytool -genkeypair` and dummy passwords, passed via the four `VWB_*` env vars →
    `app-release.apk`; `apksigner verify --print-certs` succeeds. Same with a temporary
    `keystore.properties` pointing at it, deleted afterwards. Nothing from this check is left in
    the repo (confirm `keystore.properties` is gone and no `.jks` was created inside it).
  - Three of four env vars set → treated as missing (unsigned, or the clear error with
    `requireReleaseSigning`).

### 5. Tag → version script

- Files: new `scripts/version-from-tag.sh` (executable, `set -euo pipefail`, usage comment), new
  `scripts/version-from-tag.test.sh` (plain bash asserts, exits non-zero on the first failure).
- Script: argument is the tag (`v1.2.3` or `refs/tags/v1.2.3`); prints `name=1.2.3` and
  `code=10203`; on an invalid tag prints `::error::Tag 'x' is not vMAJOR.MINOR.PATCH (minor and
  patch 0-99)` to stderr and exits 1.
- Check: `bash scripts/version-from-tag.test.sh` passes. Cases: `v0.1.0`→`100`, `v1.2.3`→`10203`,
  `v1.10.0`→`11000`, `v12.0.99`→`120099`, `refs/tags/v2.0.0`→`20000`; rejected: `1.2.3`, `v1.2`,
  `v1.2.3.4`, `v1.100.0`, `v01.2.3`, `v1.2.3-rc.1`, `v0.0.0`, empty. Ordering check: the code of
  each case in a sorted list increases.

### 6. Release APK check script (R8 guard)

- Files: new `scripts/check-release-apk.sh <apk>` (executable).
- Finds `apkanalyzer` on `PATH`, else in `$ANDROID_HOME`/`$ANDROID_SDK_ROOT`
  `cmdline-tools/latest/bin`; if missing, exits 1 with "install Android SDK Command-line Tools".
  Asserts with `apkanalyzer dex packages --defined-only` that `MediaController` and its
  `onPostMessage` method are present; asserts with `apkanalyzer files list` that each
  `assets/js/*.js` file currently in `app/src/main/assets/js/` is in the APK (read the list from
  the source dir so new scripts are covered); prints application id, version name and code.
- Check: run it on the step-1/4 release APK → passes. Run it on a deliberately wrong path → clear
  error. (No need to simulate R8 stripping.)

### 7. Release workflow

- Files: new `.github/workflows/release.yml` as described in "Release workflow", with a header
  comment explaining triggers, the two jobs and why permissions are split.
- Check: `actionlint` if available locally (it isn't a project dependency; skip if absent and say
  so), plus a careful read against the Done-when list. The real run is a manual case (12.1) that
  Umesh triggers by pushing a tag.

### 8. PR CI: build the unsigned release too (DECISION NEEDED 4)

- Files: `.github/workflows/android.yml`.
- Change the build step to `./gradlew assembleDebug assembleRelease lint`, then add steps:
  `bash scripts/version-from-tag.test.sh` and `bash scripts/check-release-apk.sh
  app/build/outputs/apk/release/app-release-unsigned.apk`. No secrets, permissions stay
  `contents: read`, the debug APK artifact and lint report stay as they are.
- Check: steps 1–6 already prove the commands work locally; read the YAML diff.

### 9. docs/RELEASING.md

- New file for Umesh, written as a checklist:
  1. Create the keystore once (outside the repo), e.g.
     `keytool -genkeypair -v -keystore ~/keys/vwb-release.jks -alias vwb -keyalg RSA -keysize 4096 -validity 10000`;
     note PKCS12 uses the store password for the key, so `KEY_PASSWORD` = `KEYSTORE_PASSWORD`.
     Back it up (password manager / second disk): losing it means no future update can install
     over the current one.
  2. Base64: macOS `base64 -i ~/keys/vwb-release.jks | pbcopy`; Linux `base64 -w0 file`.
  3. Add the four repository secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
     `KEY_PASSWORD`) in Settings → Secrets and variables → Actions, or with `gh secret set NAME`
     (reads the value from stdin, not the command line).
  4. Optional local signed build: copy `keystore.properties.example` to `keystore.properties`,
     fill it in, `./gradlew assembleRelease`, `scripts/check-release-apk.sh …`.
  5. Dry run: Actions → Release → Run workflow (downloads a signed APK artifact, no Release).
  6. Cut a release: on `main` after merging develop, `git tag v1.2.3 && git push origin v1.2.3`
     (Umesh only; agents never push). Version rules: the tag is the version; versionCode =
     `major*10000+minor*100+patch`; every new tag must be higher.
  7. If the run fails on missing secrets: add them, then Re-run all jobs.
  8. Verify: Releases page has the APK and `.sha256`; `apksigner verify --print-certs` shows the
     expected certificate.
- Also a short "How it works" paragraph (env vs keystore.properties vs unsigned) and a note on
  the one-time uninstall of the old debug install (DECISION NEEDED 1).

### 10. README

- Files: `README.md`.
- Status: twelve milestones, add row 12. New **Install a release** section above the adb section:
  download `VideoWebBrowser-x.y.z.apk` from GitHub Releases, `adb install -r` it (or open it with a
  file manager / downloader app on the TV after allowing unknown sources), check the `.sha256`.
- Build section: add `./gradlew assembleRelease` (unsigned without a keystore; signed with
  `keystore.properties`), mention the debug build is `com.umuieme.videowebbrowser.debug` labelled
  "VideoWebBrowser Debug" and can sit next to the release.
- CI paragraph: PR CI also builds the unsigned release; tags `v*` publish a signed release, link
  docs/RELEASING.md. Fix the debug `monkey -p` command to use `.debug` and add the release one.

### 11. docs/TESTING.md

- Setup section: two package names (release `com.umuieme.videowebbrowser`, debug
  `com.umuieme.videowebbrowser.debug`); note that commands in older sections use the release id
  and need `.debug` when testing a debug build.
- New "Milestone 12: Release build" section with the manual cases listed below.

## Manual test cases for docs/TESTING.md (Milestone 12)

| # | Steps | Expected result |
|---|-------|-----------------|
| 12.1 | Add the four secrets, push tag `v0.2.0` (or the first real version). | The Release workflow passes; the Releases page has `v0.2.0` with generated notes, `VideoWebBrowser-0.2.0.apk` and its `.sha256`. |
| 12.2 | Delete one secret (or use a fork without them) and run the workflow from Actions. | The run fails at the secret check, naming the missing secret; nothing is published. Restore it and Re-run all jobs → passes. |
| 12.3 | `shasum -a 256 -c` the downloaded `.sha256`; `apksigner verify --print-certs` the APK. | Checksum OK; the certificate is your release key, not "Android Debug". |
| 12.4 | Uninstall the old debug-signed `com.umuieme.videowebbrowser` from the TV, `adb install` the release APK. | Installs; the launcher shows the banner and "VideoWebBrowser"; onboarding runs. |
| 12.5 | Settings → About. | Version `0.2.0` (no `-debug`). |
| 12.6 | Release build smoke test: add a video site, play a video full screen, Play/Pause, Left/Right seek, Back leaves full screen. | All work as in the debug build (proves R8 kept the media bridge). |
| 12.7 | Release build: pointer, hold OK through D-pad and scroll modes, hold Back menu, address bar search, a blocked pop-up toast, ad blocking on a site with ads. | Same behaviour as the debug build; no crash. |
| 12.8 | Install a debug build from Android Studio. | Appears next to the release as "VideoWebBrowser Debug", with its own empty data; the release keeps its sites. |
| 12.9 | Tag `v0.2.1`, install it with `adb install -r` over 12.4. | Upgrade succeeds; sites, history, bookmarks and settings are kept. |
| 12.10 | `adb install -r` the older `v0.2.0` APK over `v0.2.1`. | Refused as a downgrade (`INSTALL_FAILED_VERSION_DOWNGRADE`). |

## Risks and open questions

1. **DECISION NEEDED: the TV's existing debug install and its data.**
   (a) *Recommended:* accept a one-time reset. Uninstall the old debug-signed
   `com.umuieme.videowebbrowser` before installing the first release, and re-add the sites
   (a few tiles; logins need signing in again anyway). Documented in RELEASING.md and case 12.4.
   (b) Try `adb shell bmgr backupnow` before uninstalling and hope restore works on the release.
   Android checks signatures on restore, so this probably won't work; not worth planning for.
   (c) Give the release a different id instead of the debug. That breaks the convention and the
   release would still start empty.
2. **DECISION NEEDED: versionCode scheme.** *Recommended:* from the tag
   (`major*10000+minor*100+patch`): reproducible, always increases with the version, re-running a
   workflow gives the same code. Alternative: `github.run_number`. Always increases too, but
   isn't tied to the version, jumps with dispatch dry runs, and resets if the workflow is renamed.
3. **DECISION NEEDED: how to create the Release.** *Recommended:* the preinstalled `gh` CLI
   (`gh release create --generate-notes --verify-tag`): no third-party action holding a write token.
   Alternative: `softprops/action-gh-release@v2`, popular but third-party and needs pinning.
4. **DECISION NEEDED: build the unsigned release in PR CI (step 8).** *Recommended:* yes. R8,
   resource shrinking and `lintVitalRelease` problems show up on the PR instead of on a tag
   build. The cost is roughly one to two extra minutes per run. Alternative: release builds only
   on tags (drop step 8).
5. **DECISION NEEDED: R8 scope.** *Recommended:* keep `packageScope` (libraries only) for this
   milestone. It is the low-risk setting already chosen, and remote debugging on the TV is slow.
   The check script guards the bridge for when it changes. Alternative: remove `packageScope` now
   for full-app R8. That gives a smaller and faster APK, but means auditing every
   JSON/enum/Room/reflection path and running the whole TV checklist on a release build. Note the
   docs say `packageScope` is meant as a transition step; a later milestone could finish it.
6. **DECISION NEEDED: what `workflow_dispatch` does.** *Recommended:* a dry run that builds and
   uploads a signed APK artifact (`0.0.0-ci.N`, code 1) and never creates a Release. It's the safe
   way to test the secrets. Alternatives: a `tag` input that publishes an existing tag (more power,
   more ways to get it wrong), or no dispatch at all.
7. **DECISION NEEDED: tag format.** *Recommended:* strict `vMAJOR.MINOR.PATCH` only; anything
   else fails clearly. Pre-releases (`-rc.N`, `--prerelease`) can come later if wanted.
8. **Risk: `android.r8.gradual.support`.** The docs list it as required for `packageScope`, and
   it isn't set. Step 1 settles this by building. If AGP 9.5.3 builds without it, leave it out and
   note that in the hand-off.
9. **Risk: losing the keystore** means installed copies can't be updated (uninstall and lose data).
   RELEASING.md tells Umesh to back it up; nothing in the repo can help.
10. **Risk: configuration cache and secrets.** Values read through `providers` end up in Gradle's
    configuration cache entry under `.gradle/` (encrypted by Gradle, git-ignored). On CI the
    runner is thrown away. Locally that's acceptable; mention it in RELEASING.md.
11. **Open: GitHub Environment for secrets.** Repository secrets are enough for a personal repo.
    A protected `release` environment (tags only) is stricter but adds setup. Not planned unless
    Umesh wants it.

## Done when

- [ ] `./gradlew assembleDebug lint test` passes with no keystore and no `keystore.properties`.
- [ ] `./gradlew assembleRelease` without signing produces `app-release-unsigned.apk`; with
      `-Pvwb.requireReleaseSigning=true` it fails, naming the missing values (names only).
- [ ] With the four `VWB_*` env vars or a `keystore.properties` (throwaway keystore outside the
      repo), `assembleRelease` produces a signed `app-release.apk` that `apksigner verify` accepts.
- [ ] All config reads use `providers`; the configuration cache stays enabled and works.
- [ ] `-Pvwb.versionName` / `-Pvwb.versionCode` set the manifest versions; defaults are
      `0.1.0` / `1`; a bad code fails clearly; debug versionName ends in `-debug`.
- [ ] Debug APK id is `com.umuieme.videowebbrowser.debug`, label "VideoWebBrowser Debug";
      `connectedDebugAndroidTest` passes on `TV_API_31`.
- [ ] `scripts/version-from-tag.test.sh` passes; `scripts/check-release-apk.sh` passes on the
      release APK and confirms `MediaController.onPostMessage` and the `assets/js` files.
- [ ] `release.yml`: triggers `v*` tags and `workflow_dispatch`; top-level `contents: read`;
      only the publish job has `contents: write` and it has no secrets; actions pinned at `@v4`
      like `android.yml`; secret check fails clearly naming missing secrets; publishes the APK
      and `.sha256` with `gh release create --generate-notes --verify-tag` on tags only.
- [ ] `android.yml` still builds the debug APK, runs lint and uploads both artifacts (plus step 8
      if DECISION 4 is accepted).
- [ ] No keystore, password, `keystore.properties` or APK is in the repo; only
      `keystore.properties.example` with placeholders.
- [ ] `docs/RELEASING.md` exists (keytool, base64, secrets, dry run, tag, re-run, verify,
      backup warning, one-time uninstall); README has the release install and build sections and
      the `.debug` package; `docs/TESTING.md` has the Milestone 12 section and updated Setup.
