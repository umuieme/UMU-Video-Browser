#!/usr/bin/env bash
# Turns a release tag into an Android version, printed as lines for $GITHUB_OUTPUT.
#
#   scripts/version-from-tag.sh v1.2.3   ->  name=1.2.3
#                                            code=10203
#
# Accepts vMAJOR.MINOR.PATCH (also as refs/tags/vMAJOR.MINOR.PATCH): major 0-999, minor and
# patch 0-99, no leading zeros. versionCode = major*10000 + minor*100 + patch, so it always
# rises with the version. v0.0.0 is rejected because versionCode must be positive.
set -euo pipefail

tag="${1:-}"
tag="${tag#refs/tags/}"

pattern='^v(0|[1-9][0-9]{0,2})\.([0-9]|[1-9][0-9])\.([0-9]|[1-9][0-9])$'
if [[ ! "$tag" =~ $pattern ]]; then
  echo "::error::Tag '$tag' is not vMAJOR.MINOR.PATCH (minor and patch 0-99)" >&2
  exit 1
fi

major="${BASH_REMATCH[1]}"
minor="${BASH_REMATCH[2]}"
patch="${BASH_REMATCH[3]}"
code=$((major * 10000 + minor * 100 + patch))

if ((code == 0)); then
  echo "::error::Tag '$tag' gives versionCode 0; use v0.0.1 or higher" >&2
  exit 1
fi

echo "name=$major.$minor.$patch"
echo "code=$code"
