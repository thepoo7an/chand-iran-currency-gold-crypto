#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
COMPUTE_SCRIPT="$SCRIPT_DIR/compute-version.sh"

assert_eq() {
  local expected="$1"
  local actual="$2"
  local label="$3"
  if [[ "$expected" != "$actual" ]]; then
    echo "FAIL [$label]: expected '$expected', got '$actual'" >&2
    exit 1
  fi
}

run_case() {
  local label="$1"
  local run_number="$2"
  local ref="$3"
  local ref_name="$4"
  local offset="$5"
  local expected_code="$6"
  local expected_name="$7"
  local version_content="${8-1.1.0}"

  local version_file
  version_file="$(mktemp)"
  printf '%s\n' "$version_content" > "$version_file"

  local env_file
  env_file="$(mktemp)"
  local out
  out="$(
    env -u GITHUB_RUN_NUMBER -u GITHUB_REF -u GITHUB_REF_NAME \
      RUN_NUMBER="$run_number" \
      REF="$ref" \
      REF_NAME="$ref_name" \
      VERSION_CODE_OFFSET="$offset" \
      VERSION_FILE="$version_file" \
      GITHUB_ENV="$env_file" \
      bash "$COMPUTE_SCRIPT"
  )"
  rm -f "$version_file"

  local actual_code actual_name env_code env_name
  actual_code="$(printf '%s\n' "$out" | sed -n 's/^VERSION_CODE=//p')"
  actual_name="$(printf '%s\n' "$out" | sed -n 's/^VERSION_NAME=//p')"
  env_code="$(sed -n 's/^VERSION_CODE=//p' "$env_file")"
  env_name="$(sed -n 's/^VERSION_NAME=//p' "$env_file")"
  rm -f "$env_file"

  assert_eq "$expected_code" "$actual_code" "$label (stdout VERSION_CODE)"
  assert_eq "$expected_name" "$actual_name" "$label (stdout VERSION_NAME)"
  assert_eq "$expected_code" "$env_code" "$label (GITHUB_ENV VERSION_CODE)"
  assert_eq "$expected_name" "$env_name" "$label (GITHUB_ENV VERSION_NAME)"
  echo "PASS [$label]: VERSION_CODE=$actual_code VERSION_NAME=$actual_name"
}

run_fail_case() {
  local label="$1"
  local run_number="$2"
  local ref="$3"
  local ref_name="$4"
  local offset="$5"
  local version_content="${6-1.1.0}"

  local version_file
  version_file="$(mktemp)"
  printf '%s' "$version_content" > "$version_file"

  local env_file
  env_file="$(mktemp)"
  local status=0
  env -u GITHUB_RUN_NUMBER -u GITHUB_REF -u GITHUB_REF_NAME -u GITHUB_ENV \
    RUN_NUMBER="$run_number" \
    REF="$ref" \
    REF_NAME="$ref_name" \
    VERSION_CODE_OFFSET="$offset" \
    VERSION_FILE="$version_file" \
    GITHUB_ENV="$env_file" \
    bash "$COMPUTE_SCRIPT" >/dev/null 2>&1 || status=$?
  local leaked
  leaked="$(cat "$env_file")"
  rm -f "$version_file" "$env_file"
  if (( status == 0 )); then
    echo "FAIL [$label]: expected non-zero exit status, but succeeded" >&2
    exit 1
  fi
  if [[ -n "$leaked" ]]; then
    echo "FAIL [$label]: a rejected run must not write to GITHUB_ENV, wrote '$leaked'" >&2
    exit 1
  fi
  echo "PASS [$label]: rejected invalid input as expected"
}

# versionCode is still the run counter (+ VERSION_CODE_OFFSET); versionName comes from version.txt
# and no longer follows the run number.

# Branch builds
run_case "main branch build" "42" "refs/heads/main" "main" "0" "42" "1.1.0"
run_case "branch build with empty offset" "8" "refs/heads/feat/ci" "feat/ci" "" "8" "1.1.0"
run_case "name does not follow the run counter" "63" "refs/heads/main" "main" "0" "63" "1.1.0"
run_case "prerelease + build metadata semver" "64" "refs/heads/main" "main" "0" "64" "2.0.0-rc.1+exp.7" "2.0.0-rc.1+exp.7"
run_case "version file with CRLF and blanks" "65" "refs/heads/main" "main" "0" "65" "1.2.3" $' 1.2.3 \r'

# Offset handling (versionCode only)
run_case "branch build with positive offset" "5" "refs/heads/main" "main" "250" "255" "1.1.0"
run_case "branch build with negative offset above 1" "10" "refs/heads/main" "main" "-3" "7" "1.1.0"

# Tag builds must match version.txt
run_case "tag v1.1.0 matching version.txt" "15" "refs/tags/v1.1.0" "v1.1.0" "0" "15" "1.1.0"
run_case "tag fallback without REF_NAME" "9" "refs/tags/v1.1.0" "" "" "9" "1.1.0"
run_case "prerelease tag with offset" "7" "refs/tags/v2.0.1-rc1" "v2.0.1-rc1" "100" "107" "2.0.1-rc1" "2.0.1-rc1"
run_fail_case "tag not matching version.txt" "10" "refs/tags/v1.2.0" "v1.2.0" "0"
run_fail_case "empty version after v tag" "10" "refs/tags/v" "v" "0"

# Non-numeric & invalid inputs
run_fail_case "empty RUN_NUMBER" "" "refs/heads/main" "main" "0"
run_fail_case "non-numeric RUN_NUMBER" "abc" "refs/heads/main" "main" "0"
run_fail_case "mixed RUN_NUMBER" "12a" "refs/heads/main" "main" "0"
run_fail_case "zero RUN_NUMBER" "0" "refs/heads/main" "main" "0"
run_fail_case "non-numeric offset" "10" "refs/heads/main" "main" "abc"
run_fail_case "decimal offset" "10" "refs/heads/main" "main" "1.5"
run_fail_case "offset yielding versionCode < 1" "5" "refs/heads/main" "main" "-5"

# Invalid version.txt contents
run_fail_case "empty version.txt" "10" "refs/heads/main" "main" "0" ""
run_fail_case "two-part version" "10" "refs/heads/main" "main" "0" "1.1"
run_fail_case "leading v" "10" "refs/heads/main" "main" "0" "v1.1.0"
run_fail_case "leading zero" "10" "refs/heads/main" "main" "0" "1.01.0"
run_fail_case "trailing garbage" "10" "refs/heads/main" "main" "0" "1.1.0 beta"
run_fail_case "two versions" "10" "refs/heads/main" "main" "0" $'1.1.0\n1.2.0'
run_fail_case "non-numeric part" "10" "refs/heads/main" "main" "0" "1.x.0"

# Missing version.txt
if env -u GITHUB_ENV RUN_NUMBER=10 REF=refs/heads/main VERSION_FILE=/nonexistent/version.txt \
  bash "$COMPUTE_SCRIPT" >/dev/null 2>&1; then
  echo "FAIL [missing version.txt]: expected non-zero exit status, but succeeded" >&2
  exit 1
fi
echo "PASS [missing version.txt]: rejected as expected"

# The committed version.txt itself must be valid and is what the script reads by default.
REPO_VERSION="$(tr -d '\r[:space:]' < "$SCRIPT_DIR/../version.txt")"
DEFAULT_OUT="$(env -u GITHUB_ENV -u VERSION_FILE RUN_NUMBER=1 REF=refs/heads/main bash "$COMPUTE_SCRIPT")"
assert_eq "VERSION_NAME=$REPO_VERSION" "$(printf '%s\n' "$DEFAULT_OUT" | grep '^VERSION_NAME=')" "committed version.txt"
echo "PASS [committed version.txt]: $REPO_VERSION"

echo "All compute-version self-tests passed."
