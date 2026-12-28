#!/usr/bin/env bash
# Self-tests for scripts/apk-signer-digest.sh.
#
# The release run failed with "Failed to extract signer SHA-256 digest" the first time an APK carried a
# v3 signer, because the pattern only knew the one-line-per-signer shape. These fixtures are that bug:
# the v3 block shape must parse, a truncated digest must not, and everything is normalised.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DIGEST_SCRIPT="$SCRIPT_DIR/apk-signer-digest.sh"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

FAILURES=0
SHA="0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

expect_digest() {
  local label="$1" file="$2" want="$3"
  local got
  if ! got="$(bash "$DIGEST_SCRIPT" < "$file" 2>"$WORK/err.log")"; then
    printf 'FAIL %s (the script rejected it: %s)\n' "$label" "$(cat "$WORK/err.log")"
    FAILURES=$((FAILURES + 1))
    return
  fi
  if [ "$got" != "$want" ]; then
    printf 'FAIL %s (got %s, want %s)\n' "$label" "$got" "$want"
    FAILURES=$((FAILURES + 1))
    return
  fi
  printf 'ok   %s\n' "$label"
}

expect_failure() {
  local label="$1" file="$2"
  if bash "$DIGEST_SCRIPT" < "$file" >"$WORK/out.log" 2>"$WORK/err.log"; then
    printf 'FAIL %s (accepted %s, should have been rejected)\n' "$label" "$(cat "$WORK/out.log")"
    FAILURES=$((FAILURES + 1))
    return
  fi
  if ! grep -q "no full certificate SHA-256 digest" "$WORK/err.log"; then
    printf 'FAIL %s (rejected, but with an unexpected message)\n' "$label"
    FAILURES=$((FAILURES + 1))
    return
  fi
  printf 'ok   %s\n' "$label"
}

# 1. v1/v2 only: one line per signer.
cat > "$WORK/v2.txt" <<EOF
Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Number of signers: 1
Signer #1 certificate DN: CN=Chand
Signer #1 certificate SHA-256 digest: $SHA
Signer #1 certificate SHA-1 digest: 0123456789abcdef0123456789abcdef01234567
EOF
expect_digest "the one-line-per-signer shape" "$WORK/v2.txt" "$SHA"

# 2. v3 with an SDK range: the digest is on its own indented line under a block header.
cat > "$WORK/v3.txt" <<EOF
Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
Number of signers: 1
Signer (minSdkVersion=24, maxSdkVersion=32) (APK Signature Scheme v3):
  certificate DN: CN=Chand
  certificate SHA-256 digest: ${SHA^^}
  certificate SHA-1 digest: 0123456789abcdef0123456789abcdef01234567
  minSdkVersion: 24
  maxSdkVersion: 32
EOF
expect_digest "the v3 block shape (upper-case, normalised)" "$WORK/v3.txt" "$SHA"

# 3. Colon-separated digests are normalised the same way.
cat > "$WORK/colons.txt" <<EOF
Signer #1 certificate SHA-256 digest: $(printf '%s' "$SHA" | sed 's/../&:/g; s/:$//')
EOF
expect_digest "a colon-separated digest" "$WORK/colons.txt" "$SHA"

# 4. A truncated digest must be a failure, not a shorter answer.
cat > "$WORK/short.txt" <<EOF
Signer #1 certificate SHA-256 digest: 0123456789abcdef
EOF
expect_failure "a truncated digest" "$WORK/short.txt"

# 5. An unsigned APK prints no certificate at all.
cat > "$WORK/none.txt" <<EOF
DOES NOT VERIFY
ERROR: Missing META-INF/MANIFEST.MF
EOF
expect_failure "an output with no certificate" "$WORK/none.txt"

if [ "$FAILURES" -ne 0 ]; then
  printf '\n%d apk signer digest self-test(s) failed.\n' "$FAILURES" >&2
  exit 1
fi
printf '\nAll apk-signer-digest self-tests passed.\n'
