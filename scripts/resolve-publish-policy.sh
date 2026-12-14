#!/usr/bin/env bash
# Decide whether this workflow run is allowed to publish a GitHub Release.
#
# The policy is fail-closed by construction: every branch below either sets exactly one publish channel
# or publishes nothing, and an *invalid request* exits non-zero instead of quietly downgrading to a build
# or to a pre-release. Publishing is never inferred from "the build succeeded".
#
#   build-only            pushed to a branch (main/master included), pull requests, anything else
#   official release      a `v*` tag push, or a manual run with publish=true and channel=official
#                         requested from main, master or a v* tag
#   signed pre-release    a manual run with publish=true and channel=prerelease, requested from main,
#                         master or a v* tag. Same signing key and fingerprint checks as an official
#                         release, but published with `prerelease: true` under `rc-build-<run>` and
#                         without `chand-update-metadata.json`, so `releases/latest` and the in-app
#                         updater never offer it. It exists for testing a candidate before tagging it.
#   test pre-release      a manual run with publish=true and channel=test (ephemeral signing only)
#
# Inputs (environment): EVENT_NAME, REF, REQUESTED_PUBLISH, REQUESTED_CHANNEL, GITHUB_ENV (optional).
# Outputs: PUBLISH_OFFICIAL, PUBLISH_PRERELEASE, PUBLISH_TEST and PUBLISH_POLICY_REASON, printed and
# appended to $GITHUB_ENV.
set -euo pipefail

EVENT_NAME="${EVENT_NAME:-${GITHUB_EVENT_NAME:-}}"
REF="${REF:-${GITHUB_REF:-}}"
REQUESTED_RAW="${REQUESTED_PUBLISH:-false}"
CHANNEL_RAW="${REQUESTED_CHANNEL:-official}"

ENV_FILE="${GITHUB_ENV:-$(mktemp)}"

normalize_bool() {
  case "${1,,}" in
    true | 1 | yes) echo "true" ;;
    *) echo "false" ;;
  esac
}

REQUESTED="$(normalize_bool "$REQUESTED_RAW")"
CHANNEL="${CHANNEL_RAW,,}"
if [ -z "$CHANNEL" ]; then
  CHANNEL="official"
fi

OFFICIAL="false"
PRERELEASE="false"
TEST="false"
REASON=""

refuse() {
  echo "::error::$1" >&2
  exit 1
}

case "$EVENT_NAME" in
  push)
    case "$REF" in
      refs/tags/v*)
        OFFICIAL="true"
        REASON="official release: explicit v* tag push ($REF)"
        ;;
      refs/heads/*)
        REASON="build only: a push to '${REF#refs/heads/}' never publishes a release"
        ;;
      *)
        REASON="build only: ref '$REF' is not a publishable trigger"
        ;;
    esac
    ;;
  workflow_dispatch)
    if [ "$REQUESTED" != "true" ]; then
      REASON="build only: the manual publish input was not enabled"
    else
      case "$CHANNEL" in
        official)
          case "$REF" in
            refs/heads/main | refs/heads/master | refs/tags/v*)
              OFFICIAL="true"
              REASON="official release: requested manually with publish=true, channel=official ($REF)"
              ;;
            *)
              refuse "An official release must be requested from main, master or a v* tag, but this run is on '$REF'. Re-run the workflow on the default branch."
              ;;
          esac
          ;;
        prerelease)
          case "$REF" in
            refs/heads/main | refs/heads/master | refs/tags/v*)
              PRERELEASE="true"
              REASON="signed pre-release: requested manually with publish=true, channel=prerelease ($REF)"
              ;;
            *)
              refuse "A signed pre-release must be requested from main, master or a v* tag, but this run is on '$REF'. Re-run the workflow on the default branch."
              ;;
          esac
          ;;
        test)
          TEST="true"
          REASON="test pre-release: requested manually with publish=true, channel=test (ephemeral signing)"
          ;;
        *)
          refuse "Unknown publish channel '$CHANNEL_RAW' (expected 'official', 'prerelease' or 'test')."
          ;;
      esac
    fi
    ;;
  *)
    REASON="build only: event '$EVENT_NAME' may not publish a release"
    ;;
esac

# Exactly one channel at most. Written out rather than counted in one expression so a future channel
# cannot be added without also deciding what happens when two of them are requested at once.
if [ "$OFFICIAL" = "true" ] && [ "$PRERELEASE" = "true" ]; then
  refuse "Publish policy resolved to both the official and the signed pre-release channel; refusing to continue."
fi
if [ "$OFFICIAL" = "true" ] && [ "$TEST" = "true" ]; then
  refuse "Publish policy resolved to both the official and the test channel; refusing to continue."
fi
if [ "$PRERELEASE" = "true" ] && [ "$TEST" = "true" ]; then
  refuse "Publish policy resolved to both the signed pre-release and the test channel; refusing to continue."
fi

{
  printf 'PUBLISH_OFFICIAL=%s\n' "$OFFICIAL"
  printf 'PUBLISH_PRERELEASE=%s\n' "$PRERELEASE"
  printf 'PUBLISH_TEST=%s\n' "$TEST"
  printf 'PUBLISH_POLICY_REASON=%s\n' "$REASON"
} >> "$ENV_FILE"

printf 'publish policy: official=%s prerelease=%s test=%s — %s\n' "$OFFICIAL" "$PRERELEASE" "$TEST" "$REASON"
