# Releasing

Pushing a tag like `v1.2.3` builds a signed release APK (for sideloading) and a signed App Bundle
(`.aab`, for Google Play) on GitHub Actions and publishes both on the Releases page
(`.github/workflows/release.yml`). Only you create keys, add secrets and push tags.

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
   and an AAB (`0.0.0-ci.N`) and uploads them as a workflow artifact. No Release is created. Don't
   upload a dry-run AAB to Play: its versionCode is 1, and Play never accepts a code twice.

## Cut a release

1. Merge `develop` into `main`.
2. Tag and push (you only; agents never push): `git tag v1.2.3 && git push origin v1.2.3`.

The tag is the version. Tags must be exactly `vMAJOR.MINOR.PATCH` (major 0-999, minor and patch
0-99). versionCode is `major*10000 + minor*100 + patch` (`v1.2.3` is `10203`), so every new tag
must be higher than the last or Android refuses the update.

If the run fails because secrets are missing, add them and use **Re-run all jobs** on that run;
no new tag is needed.

## In-app updates

Installed release APKs find a new version through GitHub's `releases/latest` (design:
[prd/in-app-updates.md](prd/in-app-updates.md)). For a release to be offered:

- it is published, and not a draft or pre-release;
- its tag is a higher `vMAJOR.MINOR.PATCH` than the installed version;
- it has the `.apk` attached, signed with the same key as before.

So a published release reaches users within a day. To pull a bad one, mark it as a pre-release or
delete it; TVs that already updated need a new, higher version. The release notes are shown on the
TV, so PR titles are worth writing for users.

The Gradle property `vwb.updateRepo` sets the repository (a fork should change the default in
`app/build.gradle.kts`). The workflow builds the App Bundle with it empty, because Google Play
doesn't allow apps that update themselves, and fails if the bundle still has the install permission.

## Google Play

The `UmuVideoBrowser-x.y.z.aab` on the Releases page is what you upload in Play Console (Test and
release > create a release > upload). It is signed with the same key as the APK.

Play App Signing is required for App Bundles, and its first-upload choice decides whether Play and
GitHub builds can update each other:

- **Let Google create the app signing key** (the default): your keystore becomes only the
  *upload key*. Play installs are signed with Google's key, so a Play install and a GitHub APK
  can't replace each other (uninstall first, which loses the app's data).
- **Use your own key**: upload this keystore as the app signing key (Play Console offers an export
  tool for it). Play and GitHub builds then share a signature and update each other.

Every upload needs a higher versionCode than the last one Play saw; the tag scheme above already
does that. Play also enforces a minimum targetSdk for new apps and updates: check it against the
app's targetSdk before the first upload.

## Verify

- The Releases page has `UmuVideoBrowser-x.y.z.apk`, `UmuVideoBrowser-x.y.z.aab` and a `.sha256`
  for each.
- `shasum -a 256 -c UmuVideoBrowser-x.y.z.apk.sha256`.
- `apksigner verify --print-certs UmuVideoBrowser-x.y.z.apk` shows your certificate, not
  "Android Debug".
- `keytool -printcert -jarfile UmuVideoBrowser-x.y.z.aab` shows the same certificate.
