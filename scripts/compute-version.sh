#!/usr/bin/env bash
set -euo pipefail

RAW_RUN_NUMBER="${RUN_NUMBER:-${GITHUB_RUN_NUMBER:-}}"
RAW_REF="${REF:-${GITHUB_REF:-}}"
RAW_REF_NAME="${REF_NAME:-${GITHUB_REF_NAME:-}}"
RAW_OFFSET="${VERSION_CODE_OFFSET:-0}"

if [[ -z "$RAW_OFFSET" ]]; then
  RAW_OFFSET="0"
fi

if [[ ! "$RAW_RUN_NUMBER" =~ ^[0-9]+$ ]]; then
  echo "Error: RUN_NUMBER must be a positive integer, got '$RAW_RUN_NUMBER'." >&2
  exit 1
fi

RUN_NUM_INT=$(( 10#$RAW_RUN_NUMBER ))
if (( RUN_NUM_INT < 1 )); then
  echo "Error: RUN_NUMBER must be >= 1, got '$RAW_RUN_NUMBER'." >&2
  exit 1
fi

if [[ ! "$RAW_OFFSET" =~ ^-?[0-9]+$ ]]; then
  echo "Error: VERSION_CODE_OFFSET must be an integer, got '$RAW_OFFSET'." >&2
  exit 1
fi

if [[ "$RAW_OFFSET" == -* ]]; then
  OFFSET_INT=$(( -10#${RAW_OFFSET#-} ))
else
  OFFSET_INT=$(( 10#$RAW_OFFSET ))
fi

VERSION_CODE=$(( RUN_NUM_INT + OFFSET_INT ))
if (( VERSION_CODE < 1 )); then
  echo "Error: computed VERSION_CODE ($VERSION_CODE) must be >= 1." >&2
  exit 1
fi

# versionName is a human-facing semver taken from the committed `version.txt` (bump it before a
# user-facing release). It is deliberately decoupled from the CI run counter: versionCode above is the
# only value Android, the in-app updater and the stores use to decide which build is newer.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
VERSION_FILE="${VERSION_FILE:-$SCRIPT_DIR/../version.txt}"
SEMVER_RE='^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?(\+[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?$'

if [[ ! -f "$VERSION_FILE" ]]; then
  echo "Error: version file '$VERSION_FILE' not found. Commit a version.txt containing a semver such as 1.1.0." >&2
  exit 1
fi

# Tolerate a trailing newline / CRLF / surrounding blanks, nothing else.
VERSION_NAME="$(tr -d '\r' < "$VERSION_FILE" | sed -e 's/^[[:space:]]*//' -e 's/[[:space:]]*$//' | sed '/^$/d')"
if [[ "$(printf '%s\n' "$VERSION_NAME" | sed '/^$/d' | wc -l)" -ne 1 ]]; then
  echo "Error: '$VERSION_FILE' must contain exactly one non-empty line with a semver (MAJOR.MINOR.PATCH), got '$VERSION_NAME'." >&2
  exit 1
fi
if [[ ! "$VERSION_NAME" =~ $SEMVER_RE ]]; then
  echo "Error: '$VERSION_FILE' must contain a semantic version MAJOR.MINOR.PATCH[-prerelease][+build] without a leading 'v' or leading zeros (e.g. 1.1.0), got '$VERSION_NAME'." >&2
  exit 1
fi

# A `v*` tag build must agree with version.txt, so a release can never be titled with one version
# and ship another.
if [[ "$RAW_REF" == refs/tags/v* ]]; then
  TAG_NAME="${RAW_REF_NAME:-${RAW_REF#refs/tags/}}"
  TAG_VERSION="${TAG_NAME#v}"
  if [[ "$TAG_VERSION" != "$VERSION_NAME" ]]; then
    echo "Error: tag '$TAG_NAME' does not match version.txt ($VERSION_NAME). Bump version.txt and tag v$VERSION_NAME, or tag the commit whose version.txt matches." >&2
    exit 1
  fi
fi

if [[ -n "${GITHUB_ENV:-}" ]]; then
  {
    echo "VERSION_CODE=$VERSION_CODE"
    echo "VERSION_NAME=$VERSION_NAME"
  } >> "$GITHUB_ENV"
fi

echo "VERSION_CODE=$VERSION_CODE"
echo "VERSION_NAME=$VERSION_NAME"
