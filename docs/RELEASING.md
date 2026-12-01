# Releasing

Pushing a tag like `v1.2.3` builds a signed release APK on GitHub Actions and publishes it on the
Releases page (`.github/workflows/release.yml`). Only you create keys, add secrets and push tags.

## How signing works

`app/build.gradle.kts` looks for the four signing values in this order:

1. Environment variables `VWB_KEYSTORE_FILE`, `VWB_KEYSTORE_PASSWORD`, `VWB_KEY_ALIAS`,
   `VWB_KEY_PASSWORD` (what CI uses).
2. The git-ignored `keystore.properties` in the repo root (`storeFile`, `storePassword`,
   `keyAlias`, `keyPassword`; see `keystore.properties.example`).
3. Neither: `assembleRelease` still works and writes `app-release-unsigned.apk`.

A source with only some of the values counts as missing. Gradle may keep these values in its
configuration cache under `.gradle/` (git-ignored); on CI the runner is thrown away.

## One-time setup

1. Create the keystore outside the repo:

   ```bash
   keytool -genkeypair -v -keystore ~/keys/vwb-release.jks -alias vwb \
     -keyalg RSA -keysize 4096 -validity 10000
   ```

   The format is PKCS12, which uses the store password for the key, so `KEY_PASSWORD` is the
   same as `KEYSTORE_PASSWORD`. **Back the file up** (password manager or a second disk). If you
   lose it, no future APK can update an installed copy.
2. Base64-encode it: macOS `base64 -i ~/keys/vwb-release.jks | pbcopy`, Linux
   `base64 -w0 ~/keys/vwb-release.jks`.
3. Add four repository secrets in Settings > Secrets and variables > Actions, or with
   `gh secret set NAME` (reads the value from stdin): `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`,
   `KEY_ALIAS`, `KEY_PASSWORD`.
4. Optional, for a signed local build: copy `keystore.properties.example` to
   `keystore.properties`, fill it in, run `./gradlew assembleRelease`, then
   `scripts/check-release-apk.sh app/build/outputs/apk/release/app-release.apk`.
5. Dry run: Actions > Release > Run workflow (any branch or tag; a manual run never publishes). It builds and signs an APK
   (`0.0.0-ci.N`) and uploads it as a workflow artifact. No Release is created.

## Cut a release

1. Merge `develop` into `main`.
2. Tag and push (you only; agents never push): `git tag v1.2.3 && git push origin v1.2.3`.

The tag is the version. Tags must be exactly `vMAJOR.MINOR.PATCH` (major 0-999, minor and patch
0-99). versionCode is `major*10000 + minor*100 + patch` (`v1.2.3` is `10203`), so every new tag
must be higher than the last or Android refuses the update.

If the run fails because secrets are missing, add them and use **Re-run all jobs** on that run;
no new tag is needed.

## Verify

- The Releases page has `UmuVideoBrowser-x.y.z.apk` and `.sha256`.
- `shasum -a 256 -c UmuVideoBrowser-x.y.z.apk.sha256`.
- `apksigner verify --print-certs UmuVideoBrowser-x.y.z.apk` shows your certificate, not
  "Android Debug".

## First install on the TV: one-time uninstall

Earlier debug builds were installed as `com.umuieme.videowebbrowser` with the debug key. The
release has the same id with your release key, so Android refuses to update it
(`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Uninstall the old build once
(`adb uninstall com.umuieme.videowebbrowser`) and re-add your sites; that deletes its sites,
history and bookmarks. Debug builds now use `com.umuieme.videowebbrowser.debug`, so this won't
happen again.
