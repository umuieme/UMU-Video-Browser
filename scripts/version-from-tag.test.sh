#!/usr/bin/env bash
# Tests for version-from-tag.sh. Exits non-zero on the first failure.
set -euo pipefail

script="$(dirname "$0")/version-from-tag.sh"

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

expect_ok() {
  local tag="$1" name="$2" code="$3" out
  out="$(bash "$script" "$tag" 2>/dev/null)" || fail "'$tag' was rejected"
  [[ "$out" == $'name='"$name"$'\ncode='"$code" ]] || fail "'$tag' gave: $out"
}

expect_rejected() {
  if bash "$script" "$1" >/dev/null 2>&1; then
    fail "'$1' was accepted"
  fi
}

expect_ok v0.1.0 0.1.0 100
expect_ok v1.2.3 1.2.3 10203
expect_ok v1.10.0 1.10.0 11000
expect_ok v12.0.99 12.0.99 120099
expect_ok refs/tags/v2.0.0 2.0.0 20000

for bad in 1.2.3 v1.2 v1.2.3.4 v1.100.0 v01.2.3 v1.2.3-rc.1 v0.0.0 ""; do
  expect_rejected "$bad"
done

# Codes must rise with the version.
previous=0
for tag in v0.0.1 v0.0.99 v0.1.0 v0.99.99 v1.0.0 v1.0.1 v1.1.0 v10.0.0 v999.99.99; do
  code="$(bash "$script" "$tag" | sed -n 's/^code=//p')"
  ((code > previous)) || fail "$tag code $code is not above $previous"
  previous="$code"
done

echo "version-from-tag: all tests passed"
