#!/usr/bin/env bash
# Assert the publish policy matrix: which events may publish, and that invalid requests fail instead of
# silently downgrading. Run with: bash scripts/test-publish-policy.sh
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
POLICY_SCRIPT="$SCRIPT_DIR/resolve-publish-policy.sh"
CASES=0

run_policy() {
  local event_name="$1" ref="$2" requested="$3" channel="$4"
  local env_file
  env_file="$(mktemp)"
  local output status=0
  output="$(
    env -u GITHUB_EVENT_NAME -u GITHUB_REF -u GITHUB_ENV \
      EVENT_NAME="$event_name" \
      REF="$ref" \
      REQUESTED_PUBLISH="$requested" \
      REQUESTED_CHANNEL="$channel" \
      GITHUB_ENV="$env_file" \
      bash "$POLICY_SCRIPT" 2>&1
  )" || status=$?
  RUN_OUTPUT="$output"
  RUN_STATUS="$status"
  RUN_ENV_FILE="$env_file"
}

read_value() {
  sed -n "s/^$1=//p" "$RUN_ENV_FILE" | tail -n 1
}

assert_case() {
  local label="$1" expected_official="$2" expected_test="$3" expected_prerelease="${4:-false}"
  CASES=$((CASES + 1))
  if [ "$RUN_STATUS" -ne 0 ]; then
    echo "FAIL [$label]: expected success, policy exited $RUN_STATUS" >&2
    echo "$RUN_OUTPUT" >&2
    exit 1
  fi
  local actual_official actual_test actual_prerelease
  actual_official="$(read_value PUBLISH_OFFICIAL)"
  actual_test="$(read_value PUBLISH_TEST)"
  actual_prerelease="$(read_value PUBLISH_PRERELEASE)"
  if [ "$actual_official" != "$expected_official" ] || [ "$actual_test" != "$expected_test" ] ||
    [ "$actual_prerelease" != "$expected_prerelease" ]; then
    echo "FAIL [$label]: expected official=$expected_official prerelease=$expected_prerelease test=$expected_test, got official=$actual_official prerelease=$actual_prerelease test=$actual_test" >&2
    exit 1
  fi
  if [ -z "$(read_value PUBLISH_POLICY_REASON)" ]; then
    echo "FAIL [$label]: policy produced no reason" >&2
    exit 1
  fi
  echo "ok   [$label] official=$actual_official prerelease=$actual_prerelease test=$actual_test"
}

assert_refused() {
  local label="$1" expected_fragment="$2"
  CASES=$((CASES + 1))
  if [ "$RUN_STATUS" -eq 0 ]; then
    echo "FAIL [$label]: expected the policy to refuse, but it exited 0" >&2
    exit 1
  fi
  if ! printf '%s' "$RUN_OUTPUT" | grep -qiF "$expected_fragment"; then
    echo "FAIL [$label]: refusal message did not mention '$expected_fragment'" >&2
    echo "$RUN_OUTPUT" >&2
    exit 1
  fi
  if [ -n "$(read_value PUBLISH_OFFICIAL 2>/dev/null || true)" ] ||
    [ -n "$(read_value PUBLISH_PRERELEASE 2>/dev/null || true)" ] ||
    [ -n "$(read_value PUBLISH_TEST 2>/dev/null || true)" ]; then
    echo "FAIL [$label]: refusing run still exported publish flags" >&2
    exit 1
  fi
  echo "ok   [$label] refused"
}

# --- pushes never publish an official release ---------------------------------------------------------
run_policy push refs/heads/main false ''
assert_case 'push to main is build only' false false

run_policy push refs/heads/master false ''
assert_case 'push to master is build only' false false

run_policy push refs/heads/arena/feature false ''
assert_case 'push to a feature branch is build only' false false

# --- a v* tag push is the documented explicit publish trigger -----------------------------------------
run_policy push refs/tags/v1.0.43 false ''
assert_case 'v* tag push publishes the official release' true false

# --- manual runs: default is no publish ---------------------------------------------------------------
run_policy workflow_dispatch refs/heads/main false official
assert_case 'manual run with publish=false is build only' false false

run_policy workflow_dispatch refs/heads/main '' ''
assert_case 'manual run with an empty publish input is build only' false false

run_policy workflow_dispatch refs/heads/main true official
assert_case 'manual official publish from main' true false

run_policy workflow_dispatch refs/heads/master true official
assert_case 'manual official publish from master' true false

run_policy workflow_dispatch refs/tags/v1.0.43 true official
assert_case 'manual official publish from a v* tag' true false

run_policy workflow_dispatch refs/heads/main TRUE official
assert_case 'uppercase TRUE is still an explicit request' true false

run_policy workflow_dispatch refs/heads/main true test
assert_case 'manual test pre-release is separate from official' false true

# --- the signed pre-release channel: same key as official, but never "the" release --------------------
run_policy workflow_dispatch refs/heads/main true prerelease
assert_case 'manual signed pre-release from main' false false true

run_policy workflow_dispatch refs/heads/master true prerelease
assert_case 'manual signed pre-release from master' false false true

run_policy workflow_dispatch refs/tags/v1.0.43 true prerelease
assert_case 'manual signed pre-release from a v* tag' false false true

run_policy workflow_dispatch refs/heads/main true PRERELEASE
assert_case 'the channel name is case-insensitive' false false true

run_policy workflow_dispatch refs/heads/main false prerelease
assert_case 'signed pre-release without publish=true is build only' false false false

run_policy push refs/heads/main false prerelease
assert_case 'a push never publishes a signed pre-release' false false false

run_policy workflow_dispatch refs/heads/arena/feature true prerelease
assert_refused 'signed pre-release requested from a feature branch is refused' 'must be requested from main'

# --- anything else publishes nothing ------------------------------------------------------------------
run_policy pull_request refs/pull/42/merge false ''
assert_case 'pull request runs never publish' false false

run_policy schedule refs/heads/main false ''
assert_case 'scheduled runs never publish' false false

# --- invalid requests fail instead of downgrading ------------------------------------------------------
run_policy workflow_dispatch refs/heads/arena/feature true official
assert_refused 'official publish requested from a feature branch is refused' 'must be requested from main'

run_policy workflow_dispatch refs/heads/main true nonsense
assert_refused 'an unknown channel is refused' 'Unknown publish channel'

# --- the workflow must not reintroduce a second, unguarded publish path -------------------------------
WORKFLOW="$SCRIPT_DIR/../.github/workflows/release-apk.yml"
CASES=$((CASES + 1))
if [ ! -f "$WORKFLOW" ]; then
  echo "FAIL [workflow guards]: $WORKFLOW not found" >&2
  exit 1
fi

assert_workflow_contains() {
  local fragment="$1" label="$2"
  CASES=$((CASES + 1))
  if ! grep -qF "$fragment" "$WORKFLOW"; then
    echo "FAIL [workflow guards/$label]: expected '$fragment' in release-apk.yml" >&2
    exit 1
  fi
  echo "ok   [workflow guards/$label]"
}

assert_workflow_absent() {
  local fragment="$1" label="$2"
  CASES=$((CASES + 1))
  if grep -qF "$fragment" "$WORKFLOW"; then
    echo "FAIL [workflow guards/$label]: '$fragment' must not appear in release-apk.yml" >&2
    exit 1
  fi
  echo "ok   [workflow guards/$label]"
}

# publish must stay opt-in
assert_workflow_contains "        default: false" 'publish defaults to false'
# both publish steps are gated on the resolved policy, never on the event alone
assert_workflow_contains "if: env.PUBLISH_OFFICIAL == 'true' && env.RELEASE_SIGNING_READY == 'true' && env.RELEASE_CERT_VERIFIED == 'true'" 'signed publish gate'
assert_workflow_contains "if: env.PUBLISH_TEST == 'true' && env.RELEASE_SIGNING_READY != 'true'" 'test pre-release gate'
assert_workflow_absent "inputs.publish == true" 'no event-based publish condition'
# official publish must be fail-closed on secrets and on the pinned fingerprint
assert_workflow_contains 'Refusing to publish an official release or a signed pre-release with an ephemeral key' 'ephemeral key cannot publish officially or as a signed pre-release'
assert_workflow_contains 'CERT_SHA256 is required to publish an official release' 'CERT_SHA256 required for official publish'
assert_workflow_contains 'CERT_SHA256 is malformed' 'malformed fingerprint is rejected'
assert_workflow_contains "grep -Eq '^[0-9a-f]{64}$'" 'fingerprint normalised to 64 lowercase hex'
# the signed pre-release step: gated on the policy, key and fingerprint, marked prerelease, and it must
# not ship the update manifest that an official release promises to every installed client.
assert_workflow_contains "if: env.PUBLISH_PRERELEASE == 'true' && env.RELEASE_SIGNING_READY == 'true' && env.RELEASE_CERT_VERIFIED == 'true'" 'signed pre-release gate'
assert_workflow_contains 'tag_name: rc-build-${{ github.run_number }}' 'signed pre-release tag'
assert_workflow_contains 'A signed pre-release must be labelled as one' 'release candidate must carry a pre-release suffix'

# Extract just the signed pre-release publish step and check its own body, so a later edit cannot
# quietly attach the metadata or drop `prerelease: true`.
PRERELEASE_STEP="$(
  awk '/name: Publish signed pre-release APKs/{flag=1} flag && /^      - name:/ && !/Publish signed pre-release APKs/{flag=0} flag' "$WORKFLOW"
)"
CASES=$((CASES + 1))
if [ -z "$PRERELEASE_STEP" ]; then
  echo "FAIL [workflow guards/signed pre-release step]: step not found in release-apk.yml" >&2
  exit 1
fi
echo "ok   [workflow guards/signed pre-release step]"
CASES=$((CASES + 1))
if ! printf '%s\n' "$PRERELEASE_STEP" | grep -q 'prerelease: true'; then
  echo "FAIL [workflow guards/signed pre-release is marked prerelease]: missing 'prerelease: true'" >&2
  exit 1
fi
echo "ok   [workflow guards/signed pre-release is marked prerelease]"
CASES=$((CASES + 1))
if printf '%s\n' "$PRERELEASE_STEP" | grep -q 'chand-update-metadata.json'; then
  echo "FAIL [workflow guards/signed pre-release withholds the update manifest]: chand-update-metadata.json must not be attached" >&2
  exit 1
fi
echo "ok   [workflow guards/signed pre-release withholds the update manifest]"

echo "all $CASES publish-policy checks passed"
