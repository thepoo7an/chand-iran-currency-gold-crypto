#!/usr/bin/env bash
# Verify a downloaded `store` APK before it is uploaded to Cafe Bazaar / Myket.
#
# Why this exists: the store build is deliberately not a GitHub release asset (it has no in-app updater),
# it only ever exists as a workflow artifact named `nerkhnama-store-release`. Whoever uploads it by hand
# gets no automatic check, and the two mistakes that matter are silent:
#   * uploading the `github` flavor, which declares REQUEST_INSTALL_PACKAGES and updates itself - Bazaar and
#     Myket reject such apps, and it is a review failure, not a crash;
#   * uploading an APK signed by a different key than the release, which strands every store user when a
#     later GitHub APK is installed on top.
#
# This script reproduces the checks the release workflow already runs (`Verify the store APK (signed, cannot
# self-update)`) plus the versionCode cross-check the release checklist asks for, so the same answer can be
# had on a laptop without the CI run's context.
#
# Usage:
#   scripts/verify-store-apk.sh <store.apk> [--version-code N] [--version-name X] [--cert-sha256 HEX]
#
# Defaults:
#   --version-name     version.txt in the repository root, when it exists
#   --cert-sha256      $CERT_SHA256 (the release workflow's pinned repository variable)
#
# Requires `aapt2` and `apksigner` from an Android SDK build-tools directory (ANDROID_HOME / ANDROID_SDK_ROOT,
# or VERIFY_STORE_TOOLS_DIR). For tests, the four inspections can be fed from files instead:
#   VERIFY_STORE_BADGING_FILE, VERIFY_STORE_PERMISSIONS_FILE, VERIFY_STORE_XMLTREE_FILE, VERIFY_STORE_CERTS_FILE,
#   VERIFY_STORE_SCHEMES_FILE (the output of `apksigner verify -v`)
# With all five set, no APK and no SDK are needed.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

EXPECTED_PACKAGE="ir.thepoo7an.chand"

usage() {
  sed -n '2,30p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

die() {
  printf 'FAIL %s\n' "$*" >&2
  exit 1
}

pass() {
  printf 'ok   %s\n' "$*"
}

APK=""
EXPECTED_VERSION_CODE=""
EXPECTED_VERSION_NAME=""
EXPECTED_CERT="${CERT_SHA256:-}"
VERSION_NAME_FROM_DEFAULT="false"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --version-code)
      [ "$#" -ge 2 ] || die "--version-code needs a value"
      EXPECTED_VERSION_CODE="$2"
      shift 2
      ;;
    --version-name)
      [ "$#" -ge 2 ] || die "--version-name needs a value"
      EXPECTED_VERSION_NAME="$2"
      VERSION_NAME_FROM_DEFAULT="false"
      shift 2
      ;;
    --cert-sha256)
      [ "$#" -ge 2 ] || die "--cert-sha256 needs a value"
      EXPECTED_CERT="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    -*)
      usage >&2
      exit 2
      ;;
    *)
      [ -z "$APK" ] || die "only one APK can be verified at a time (got '$APK' and '$1')"
      APK="$1"
      shift
      ;;
  esac
done

if [ -z "$EXPECTED_VERSION_NAME" ] && [ -f "$REPO_ROOT/version.txt" ]; then
  EXPECTED_VERSION_NAME="$(tr -d '[:space:]' < "$REPO_ROOT/version.txt")"
  VERSION_NAME_FROM_DEFAULT="true"
fi

FIXTURE_MODE="false"
if [ -n "${VERIFY_STORE_BADGING_FILE:-}" ] && [ -n "${VERIFY_STORE_PERMISSIONS_FILE:-}" ] \
  && [ -n "${VERIFY_STORE_XMLTREE_FILE:-}" ] && [ -n "${VERIFY_STORE_CERTS_FILE:-}" ] \
  && [ -n "${VERIFY_STORE_SCHEMES_FILE:-}" ]; then
  FIXTURE_MODE="true"
fi

if [ "$FIXTURE_MODE" = "false" ]; then
  [ -n "$APK" ] || die "no APK given (see --help)"
  [ -f "$APK" ] || die "APK not found: $APK"

  TOOLS_DIR="${VERIFY_STORE_TOOLS_DIR:-}"
  if [ -z "$TOOLS_DIR" ]; then
    SDK_ROOT=""
    for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}"; do
      if [ -n "$candidate" ] && [ -d "$candidate/build-tools" ]; then
        SDK_ROOT="$candidate"
        break
      fi
    done
    [ -n "$SDK_ROOT" ] || die "Android SDK build-tools not found; set ANDROID_HOME, ANDROID_SDK_ROOT or VERIFY_STORE_TOOLS_DIR"
    TOOLS_DIR="$(find "$SDK_ROOT/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
  fi
  [ -x "$TOOLS_DIR/aapt2" ] || die "aapt2 not found in '$TOOLS_DIR'"
  [ -x "$TOOLS_DIR/apksigner" ] || die "apksigner not found in '$TOOLS_DIR'"
fi

badging() {
  if [ "$FIXTURE_MODE" = "true" ]; then cat "$VERIFY_STORE_BADGING_FILE"; else "$TOOLS_DIR/aapt2" dump badging "$APK"; fi
}

permissions() {
  if [ "$FIXTURE_MODE" = "true" ]; then cat "$VERIFY_STORE_PERMISSIONS_FILE"; else "$TOOLS_DIR/aapt2" dump permissions "$APK"; fi
}

xmltree() {
  if [ "$FIXTURE_MODE" = "true" ]; then cat "$VERIFY_STORE_XMLTREE_FILE"; else "$TOOLS_DIR/aapt2" dump xmltree --file AndroidManifest.xml "$APK"; fi
}

certs() {
  if [ "$FIXTURE_MODE" = "true" ]; then cat "$VERIFY_STORE_CERTS_FILE"; else "$TOOLS_DIR/apksigner" verify --print-certs "$APK"; fi
}

# `-v` reports one `Verified using <scheme> scheme (<name>): true|false` line per scheme the APK claims.
schemes() {
  if [ "$FIXTURE_MODE" = "true" ]; then cat "$VERIFY_STORE_SCHEMES_FILE"; else "$TOOLS_DIR/apksigner" verify -v "$APK"; fi
}

# 1. The package and the version the upload claims to be.
BADGING="$(badging)"
PACKAGE_NAME="$(printf '%s\n' "$BADGING" | sed -n "s/^package: name='\([^']*\)'.*/\1/p" | head -n 1)"
[ -n "$PACKAGE_NAME" ] || die "could not read the package name from aapt2 badging"
if [ "$PACKAGE_NAME" != "$EXPECTED_PACKAGE" ]; then
  die "this APK is '$PACKAGE_NAME', expected '$EXPECTED_PACKAGE'"
fi
pass "package is $PACKAGE_NAME"

ACTUAL_VERSION_CODE="$(printf '%s\n' "$BADGING" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | head -n 1)"
ACTUAL_VERSION_NAME="$(printf '%s\n' "$BADGING" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -n 1)"
[ -n "$ACTUAL_VERSION_CODE" ] || die "could not read versionCode from aapt2 badging"
[ -n "$ACTUAL_VERSION_NAME" ] || die "could not read versionName from aapt2 badging"

if [ -n "$EXPECTED_VERSION_CODE" ]; then
  case "$EXPECTED_VERSION_CODE" in
    ''|*[!0-9]*) die "--version-code must be a number, got '$EXPECTED_VERSION_CODE'" ;;
  esac
  if [ "$ACTUAL_VERSION_CODE" != "$EXPECTED_VERSION_CODE" ]; then
    die "versionCode is $ACTUAL_VERSION_CODE, expected $EXPECTED_VERSION_CODE (the release it belongs to)"
  fi
  pass "versionCode is $ACTUAL_VERSION_CODE"
else
  printf 'warn no --version-code given; the APK says %s (compare it with the release before uploading)\n' "$ACTUAL_VERSION_CODE"
fi

if [ -n "$EXPECTED_VERSION_NAME" ]; then
  if [ "$ACTUAL_VERSION_NAME" != "$EXPECTED_VERSION_NAME" ]; then
    if [ "$VERSION_NAME_FROM_DEFAULT" = "true" ]; then
      die "versionName is '$ACTUAL_VERSION_NAME' but version.txt says '$EXPECTED_VERSION_NAME' (pass --version-name to compare against something else)"
    fi
    die "versionName is '$ACTUAL_VERSION_NAME', expected '$EXPECTED_VERSION_NAME'"
  fi
  pass "versionName is $ACTUAL_VERSION_NAME"
fi

# 2. Nothing that would make it self-update: the store installs and updates the app.
if permissions | grep -q "REQUEST_INSTALL_PACKAGES"; then
  die "the APK declares REQUEST_INSTALL_PACKAGES - that is the 'github' flavor; Bazaar and Myket reject self-updating apps"
fi
pass "no REQUEST_INSTALL_PACKAGES (not the self-updating flavor)"

if xmltree | grep -qi "fileprovider"; then
  die "the manifest still declares a FileProvider (.fileprovider), so the in-app installer was not removed; re-check the store flavor build"
fi
pass "no updater FileProvider in the manifest"

# 3. Signed, and by the key the release uses.
CERT_OUTPUT="$(certs)"
ACTUAL_CERT="$(printf '%s\n' "$CERT_OUTPUT" | sed -n 's/.*certificate SHA-256 digest: //p' | head -n 1 \
  | tr '[:upper:]' '[:lower:]' | tr -d ':[:space:]')"
[ -n "$ACTUAL_CERT" ] || die "no signer certificate found - the APK is unsigned or apksigner rejected it"
pass "signed, certificate SHA-256 $ACTUAL_CERT"

EXPECTED_CERT_NORMALISED="$(printf '%s' "$EXPECTED_CERT" | tr '[:upper:]' '[:lower:]' | tr -d ':[:space:]')"
if [ -n "$EXPECTED_CERT_NORMALISED" ]; then
  if ! printf '%s' "$EXPECTED_CERT_NORMALISED" | grep -Eq '^[0-9a-f]{64}$'; then
    die "the expected certificate is not a SHA-256 digest (64 hex characters, got ${#EXPECTED_CERT_NORMALISED} after normalisation)"
  fi
  if [ "$ACTUAL_CERT" != "$EXPECTED_CERT_NORMALISED" ]; then
    die "the APK is signed by a different key than the release (expected $EXPECTED_CERT_NORMALISED)"
  fi
  pass "certificate matches the pinned release key"
else
  printf 'warn no --cert-sha256 / CERT_SHA256 given; the signer was read but not compared with the release key\n'
fi

# 4. Signature schemes. A store APK signed only the old way (v1/JAR) is accepted by the console and then
#    rejected or flagged by the phone: Android refuses v1-only updates for `targetSdk >= 30`, and Play
#    Protect treats a modern signer as one less reason to ask the user to scan the app. v3 carries the
#    proof-of-rotation block, so it is what keeps a future key rotation possible without a new package.
if ! SCHEMES="$(schemes 2>&1)"; then
  die "apksigner could not read the signature schemes: $SCHEMES"
fi
for required in v2 v3; do
  if ! printf '%s\n' "$SCHEMES" | grep -Eq "^Verified using ${required} scheme \\(.*\\): true$"; then
    die "the APK is not signed with APK Signature Scheme ${required}; sign it with enableV${required#v}Signing (see app/build.gradle.kts) - Android rejects such an update and stores flag it"
  fi
done
pass "signed with APK Signature Schemes v2 and v3"

# 5. Alignment: the release workflow checks it for every APK, and the store consoles reject some
#    unaligned uploads. Only possible with the real APK and build-tools.
if [ "$FIXTURE_MODE" = "false" ] && [ -x "${TOOLS_DIR}/zipalign" ]; then
  if ! "$TOOLS_DIR/zipalign" -c -v 4 "$APK" >/dev/null; then
    die "the APK is not 4-byte aligned (zipalign -c 4)"
  fi
  pass "4-byte aligned"
fi

printf '\nAll store APK checks passed.\n'
