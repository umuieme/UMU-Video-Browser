#!/usr/bin/env bash
# Guards a release APK against R8 stripping what the app needs at runtime.
#
#   scripts/check-release-apk.sh path/to/app-release.apk
#
# Checks that the page-to-app bridge (MediaController.onPostMessage) survived R8 and that every
# assets/js/*.js file from the source tree is packaged, then prints the manifest identity.
# Needs apkanalyzer from the Android SDK Command-line Tools.
set -euo pipefail

apk="${1:-}"
[[ -n "$apk" && -f "$apk" ]] || { echo "Usage: $0 <apk> (file not found: '$apk')" >&2; exit 1; }

find_apkanalyzer() {
  if command -v apkanalyzer >/dev/null 2>&1; then
    command -v apkanalyzer
    return
  fi
  local sdk
  for sdk in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
    if [[ -n "$sdk" && -x "$sdk/cmdline-tools/latest/bin/apkanalyzer" ]]; then
      echo "$sdk/cmdline-tools/latest/bin/apkanalyzer"
      return
    fi
  done
  echo "apkanalyzer not found: install Android SDK Command-line Tools" >&2
  exit 1
}

apkanalyzer="$(find_apkanalyzer)"
repo_root="$(cd "$(dirname "$0")/.." && pwd)"

class="com.umuieme.videowebbrowser.browser.media.MediaController"
class_re="${class//./\\.}"
methods="$("$apkanalyzer" dex packages --defined-only "$apk")"
grep -q "[[:space:]]${class_re}\$" <<<"$methods" \
  || { echo "FAIL: $class is missing from the APK" >&2; exit 1; }
grep -q "[[:space:]]${class_re} [^ ]* onPostMessage(" <<<"$methods" \
  || { echo "FAIL: $class.onPostMessage is missing from the APK" >&2; exit 1; }

files="$("$apkanalyzer" files list "$apk")"
for js in "$repo_root"/app/src/main/assets/js/*.js; do
  entry="/assets/js/$(basename "$js")"
  grep -qx "$entry" <<<"$files" || { echo "FAIL: $entry is missing from the APK" >&2; exit 1; }
done

echo "application id: $("$apkanalyzer" manifest application-id "$apk")"
echo "version name:   $("$apkanalyzer" manifest version-name "$apk")"
echo "version code:   $("$apkanalyzer" manifest version-code "$apk")"
echo "check-release-apk: OK"
