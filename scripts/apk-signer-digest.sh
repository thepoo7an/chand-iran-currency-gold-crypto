#!/usr/bin/env bash
# Print the signer certificate's SHA-256 digest from `apksigner verify --print-certs` output on stdin.
#
# Why this exists as a script: `apksigner` prints two shapes and the release workflow only ever sees
# the second one on a real signed release.
#
#   1. One line per signer (v1/v2 only):
#        Signer #1 certificate SHA-256 digest: 0123abcd…
#   2. A block per signer once the APK also carries a v3 signer with an SDK range (what
#      `enableV3Signing = true` produces), where the digest sits on its own indented line:
#        Signer (minSdkVersion=24, maxSdkVersion=32) (APK Signature Scheme v3):
#          certificate SHA-256 digest: 0123abcd…
#
# A pattern pinned to shape 1 silently stopped matching when v3 signing was turned on, and the release
# run failed at "Failed to extract signer SHA-256 digest". Both shapes are accepted here, the result is
# normalised (lower-case, no colons or spaces) and it must be a full 64-character digest - a partial
# match is a failure, not a shorter digest.
#
# Usage: apksigner verify --print-certs app.apk | scripts/apk-signer-digest.sh
# Exit: 0 with the digest on stdout, 1 (message on stderr) when no full digest is present.
set -euo pipefail

OUTPUT="$(cat)"

RAW="$(printf '%s\n' "$OUTPUT" | sed -n 's/.*[Cc]ertificate SHA-256 digest:[[:space:]]*//p' | head -n 1)"
DIGEST="$(printf '%s' "$RAW" | tr '[:upper:]' '[:lower:]' | tr -d ':[:space:]')"

if ! printf '%s' "$DIGEST" | grep -Eq '^[0-9a-f]{64}$'; then
  printf 'no full certificate SHA-256 digest in the apksigner output (got "%s")\n' "$DIGEST" >&2
  exit 1
fi

printf '%s\n' "$DIGEST"
