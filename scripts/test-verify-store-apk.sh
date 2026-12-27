#!/usr/bin/env bash
# Self-tests for scripts/verify-store-apk.sh.
#
# The verifier inspects a real APK with aapt2/apksigner, which no CI job has an APK for. Its five
# inspections can therefore be fed from files (see the header of the script), and this test drives every
# decision through those fixtures: a good store APK, the github flavor that must be refused, a wrong signer,
# a v1-only signature, a wrong version, an unsigned build, and a malformed pin.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
VERIFIER="$SCRIPT_DIR/verify-store-apk.sh"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

FAILURES=0
GOOD_SHA="0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

write_fixtures() {
  local dir="$1" name="$2" code="$3" permissions="$4" xmltree="$5" certs="$6" schemes="${7:-$MODERN_SCHEMES}"
  mkdir -p "$dir"
  printf "package: name='%s' versionCode='%s' versionName='1.7.3' platformBuildVersionName='15'\n" \
    "$name" "$code" > "$dir/badging.txt"
  printf '%s\n' "$permissions" > "$dir/permissions.txt"
  printf '%s\n' "$xmltree" > "$dir/xmltree.txt"
  printf '%s\n' "$certs" > "$dir/certs.txt"
  printf '%s\n' "$schemes" > "$dir/schemes.txt"
}

run() {
  local dir="$1"
  shift
  VERIFY_STORE_BADGING_FILE="$dir/badging.txt" \
  VERIFY_STORE_PERMISSIONS_FILE="$dir/permissions.txt" \
  VERIFY_STORE_XMLTREE_FILE="$dir/xmltree.txt" \
  VERIFY_STORE_CERTS_FILE="$dir/certs.txt" \
  VERIFY_STORE_SCHEMES_FILE="$dir/schemes.txt" \
  CERT_SHA256="" \
    bash "$VERIFIER" --version-code 146 --version-name 1.7.3 "$@"
}

expect_pass() {
  local label="$1" dir="$2"
  shift 2
  if run "$dir" "$@" > "$WORK/out.log" 2>&1; then
    printf 'ok   %s\n' "$label"
  else
    printf 'FAIL %s (expected success, got failure)\n' "$label"
    sed 's/^/     /' "$WORK/out.log"
    FAILURES=$((FAILURES + 1))
  fi
}

expect_fail() {
  local label="$1" dir="$2" needle="$3"
  shift 3
  if run "$dir" "$@" > "$WORK/out.log" 2>&1; then
    printf 'FAIL %s (expected failure, got success)\n' "$label"
    FAILURES=$((FAILURES + 1))
    return
  fi
  if ! grep -q "$needle" "$WORK/out.log"; then
    printf 'FAIL %s (failed, but not because of "%s")\n' "$label" "$needle"
    sed 's/^/     /' "$WORK/out.log"
    FAILURES=$((FAILURES + 1))
    return
  fi
  printf 'ok   %s\n' "$label"
}

# The shape of `apksigner verify -v` for an APK that carries what we ship: v1, v2 and v3, no key rotation.
MODERN_SCHEMES="Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Verified using v3.1 scheme (APK Signature Scheme v3.1): false
Verified using v4 scheme (APK Signature Scheme v4): false"

# The mistake this catches: the console accepts it, `apksigner verify --print-certs` still prints a
# certificate, and the phone then refuses the update or shows the Play Protect prompt.
V1_ONLY_SCHEMES="Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): false
Verified using v3 scheme (APK Signature Scheme v3): false"

SIGNED_CERTS="Signer #1 certificate DN: CN=Chand
Signer #1 certificate SHA-256 digest: $GOOD_SHA
Signer #1 certificate SHA-1 digest: 0123456789abcdef0123456789abcdef01234567"

STORE_XMLTREE="E: manifest (line=2)
A: http://schemas.android.com/apk/res/android:versionCode(0x0101021b)=146"

GITHUB_XMLTREE="E: manifest (line=2)
E: application (line=8)
E: provider (line=12)
A: http://schemas.android.com/apk/res/android:authorities(0x01010018)=\"ir.thepoo7an.chand.fileprovider\""

# 1. A correct store APK.
GOOD="$WORK/good"
write_fixtures "$GOOD" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand
uses-permission: name='android.permission.INTERNET'
uses-permission: name='android.permission.POST_NOTIFICATIONS'" "$STORE_XMLTREE" "$SIGNED_CERTS"
expect_pass "a signed store APK with the right version passes" "$GOOD" --cert-sha256 "$GOOD_SHA"

# 2. Same APK, but the pin is not supplied: still passes, with a warning (a laptop may not know the pin).
if run "$GOOD" > "$WORK/out.log" 2>&1 && grep -q "not compared with the release key" "$WORK/out.log"; then
  printf 'ok   %s\n' "an unknown pin warns instead of failing"
else
  printf 'FAIL %s\n' "an unknown pin warns instead of failing"
  sed 's/^/     /' "$WORK/out.log"
  FAILURES=$((FAILURES + 1))
fi

# 3. The github flavor: declares the install permission.
GITHUB="$WORK/github"
write_fixtures "$GITHUB" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand
uses-permission: name='android.permission.REQUEST_INSTALL_PACKAGES'" "$STORE_XMLTREE" "$SIGNED_CERTS"
expect_fail "the self-updating flavor is refused by its permission" "$GITHUB" "REQUEST_INSTALL_PACKAGES" --cert-sha256 "$GOOD_SHA"

# 4. The permission was removed but the updater FileProvider is still there.
LEFTOVER="$WORK/leftover"
write_fixtures "$LEFTOVER" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand
uses-permission: name='android.permission.INTERNET'" "$GITHUB_XMLTREE" "$SIGNED_CERTS"
expect_fail "a leftover updater FileProvider is refused" "$LEFTOVER" "FileProvider" --cert-sha256 "$GOOD_SHA"

# 5. Signed with the wrong key.
WRONG_KEY="$WORK/wrong-key"
write_fixtures "$WRONG_KEY" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand" "$STORE_XMLTREE" \
  "Signer #1 certificate SHA-256 digest: ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
expect_fail "a different signing key is refused" "$WRONG_KEY" "different key" --cert-sha256 "$GOOD_SHA"

# 6. Unsigned.
UNSIGNED="$WORK/unsigned"
write_fixtures "$UNSIGNED" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand" "$STORE_XMLTREE" \
  "DOES NOT VERIFY"
expect_fail "an unsigned APK is refused" "$UNSIGNED" "unsigned" --cert-sha256 "$GOOD_SHA"

# 7. Wrong versionCode against the release it is said to belong to.
expect_fail "a versionCode that does not match the release is refused" "$GOOD" "versionCode is 146, expected 147" --version-code 147 --cert-sha256 "$GOOD_SHA"

# 8. Wrong versionName.
expect_fail "a versionName that does not match version.txt is refused" "$GOOD" "versionName is '1.7.3'" --version-name 1.7.4 --cert-sha256 "$GOOD_SHA"

# 9. Wrong package.
OTHER="$WORK/other"
write_fixtures "$OTHER" "ir.thepoo7an.other" 146 "package: ir.thepoo7an.other" "$STORE_XMLTREE" "$SIGNED_CERTS"
expect_fail "another package is refused" "$OTHER" "expected 'ir.thepoo7an.chand'" --cert-sha256 "$GOOD_SHA"

# 9b. A v1-only signature: the certificate is fine, the schemes are not.
V1_ONLY="$WORK/v1-only"
write_fixtures "$V1_ONLY" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand" "$STORE_XMLTREE" \
  "$SIGNED_CERTS" "$V1_ONLY_SCHEMES"
expect_fail "a v1-only signature is refused" "$V1_ONLY" "not signed with APK Signature Scheme v2" --cert-sha256 "$GOOD_SHA"

# 9c. v2 without v3: still refused, because v3 is the block that keeps key rotation possible.
NO_V3="$WORK/no-v3"
write_fixtures "$NO_V3" "ir.thepoo7an.chand" 146 "package: ir.thepoo7an.chand" "$STORE_XMLTREE" \
  "$SIGNED_CERTS" "Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): false"
expect_fail "a v2-only signature is refused (no v3)" "$NO_V3" "not signed with APK Signature Scheme v3" --cert-sha256 "$GOOD_SHA"

# 10. A malformed pin must not silently disable the check.
expect_fail "a malformed certificate pin is refused" "$GOOD" "not a SHA-256 digest" --cert-sha256 "not-a-digest"

# 11. No APK and no fixtures: a clear failure, not a silent pass.
if (cd "$REPO_ROOT" && bash "$VERIFIER" > "$WORK/out.log" 2>&1); then
  printf 'FAIL %s\n' "missing APK must fail"
  FAILURES=$((FAILURES + 1))
elif grep -q "no APK given" "$WORK/out.log"; then
  printf 'ok   %s\n' "missing APK fails with a clear message"
else
  printf 'FAIL %s\n' "missing APK failed with an unexpected message"
  sed 's/^/     /' "$WORK/out.log"
  FAILURES=$((FAILURES + 1))
fi

# 12. A file that is not an APK is refused before any tool runs (no SDK here, so the message must be
#     about the missing file, never about a crash).
if (cd "$REPO_ROOT" && ANDROID_HOME="/nonexistent" ANDROID_SDK_ROOT="/nonexistent" \
  bash "$VERIFIER" "$WORK/nope.apk" > "$WORK/out.log" 2>&1); then
  printf 'FAIL %s\n' "a missing APK file must fail"
  FAILURES=$((FAILURES + 1))
elif grep -q "APK not found" "$WORK/out.log"; then
  printf 'ok   %s\n' "a missing APK file fails with a clear message"
else
  printf 'FAIL %s\n' "a missing APK file failed with an unexpected message"
  sed 's/^/     /' "$WORK/out.log"
  FAILURES=$((FAILURES + 1))
fi

if [ "$FAILURES" -ne 0 ]; then
  printf '\n%d store APK verifier self-test(s) failed.\n' "$FAILURES" >&2
  exit 1
fi
printf '\nAll verify-store-apk self-tests passed.\n'
