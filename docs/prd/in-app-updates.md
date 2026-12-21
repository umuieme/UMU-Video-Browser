# PRD: in-app updates from GitHub Releases

## Problem

The app is sideloaded from GitHub Releases, so nothing tells you a new version exists. Updating
means noticing the release, getting the APK onto the TV again and opening it with a file manager,
all with a remote.

## Goal

The app notices a newer GitHub release by itself, asks once, and on "Update now" downloads the APK
and hands it to Android's installer. Everything works with the arrows, OK and Back.

## Not in scope

- Silent or background updates. You always choose, and Android always asks for confirmation.
- Pre-releases, downgrades, choosing a version, delta downloads.
- Notifications while the app is closed.
- Updating Google Play installs or debug builds (see Builds).

## What the user sees

1. **Automatic check.** On start, at most once every 24 hours, the app asks GitHub for the latest
   release. No result, no network or an error: nothing is shown.
2. **Prompt.** If a newer version exists, the Update screen opens on Home. It never interrupts
   setup or a page: if a site is already open, it waits until you are back on Home. It shows the
   new and the installed version, the release notes, and **Update now** / **Later**. Later has the
   focus, so an OK meant for a site tile is harmless.
3. **Later** (or Back) closes it. The next automatic check, a day later, asks again.
4. **Update now** downloads with a progress percentage. Back or Cancel stops it. Then Android's
   installer opens. The first time, Android also asks to allow this app to install apps.
5. **Settings > About** has *Check for updates* (says "latest version", "version x is available",
   or that the check failed) and *Check automatically*, on by default. When an update is available,
   OK on the first row opens the Update screen.
6. If the download fails, the screen says so and offers **Try again**.

## Requirements

| # | Requirement |
|---|-------------|
| R1 | Newer means a higher `MAJOR.MINOR.PATCH` than the installed one, compared as numbers (1.10.0 > 1.9.0). |
| R2 | Only published, non-prerelease releases with an `.apk` file count (`releases/latest`). |
| R3 | A failed automatic check is silent and is tried again on the next start. |
| R4 | The download is checked against the size and SHA-256 GitHub reports; a mismatch is deleted, never installed. |
| R5 | The APK must have this app's id and a higher versionCode before the installer opens. Android itself refuses an APK signed with another key. |
| R6 | Opening the Update screen over a page keeps the page and its video position. |
| R7 | Leaving the Update screen stops the download, so the installer never appears over a video. |
| R8 | A complete download is reused if you cancelled Android's installer and try again; it is deleted once the app is up to date. |
| R9 | No new library dependencies. |

## Builds

| Build | Updater |
|-------|---------|
| Release APK (GitHub) | On |
| App Bundle (Google Play) | Off, and without the install permission: Play forbids apps that update themselves |
| Debug | Off: its app id ends in `.debug`, so a release APK can't replace it |

The Gradle property `vwb.updateRepo` (`owner/repo`) decides this; empty means off. A fork sets its
own repository there.

## Privacy

The check is an anonymous HTTPS request to `api.github.com`. It sends no device, site or user data
beyond what any request reveals (the IP address), and *Check automatically* turns it off.

## Design

New package `update/`:

- `AppVersion`, `ReleaseParser`: pure version comparison and release JSON parsing.
- `UpdateSource` / `GitHubUpdateSource`: the release request and the verified download.
- `UpdateInstaller` / `SystemUpdateInstaller`: checks the APK, opens Android's installer through a
  FileProvider. The system installer screen is used rather than a PackageInstaller session because
  it ends with an **Open** button; a session would just close the app when the update lands.
- `AppUpdater`: the state (`UpdateStatus`) and the once-a-day rule.

`BrowserViewModel` merges the status into `AppUiState`. The Update screen is an `AppOverlay` over a
page and an `AppRoute` from Home, like Settings.

## Rollout

Versions up to 1.1.0 have no updater, so the first release with it is installed by hand once.
