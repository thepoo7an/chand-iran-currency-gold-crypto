#!/usr/bin/env bash
# Self-tests for scripts/release-notes.sh. Builds a throwaway repository whose tags reproduce the bug that
# motivated the script: a `test-build-*` pre-release newer than every official tag.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SCRIPT="$HERE/release-notes.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

fail() { echo "FAIL: $*" >&2; exit 1; }
pass() { echo "ok - $*"; }

git -C "$WORK" init -q
git -C "$WORK" config user.email "test@example.com"
git -C "$WORK" config user.name "Test"

commit() { # commit <message> <iso-date>
  echo "$1" >> "$WORK/file.txt"
  git -C "$WORK" add file.txt
  GIT_COMMITTER_DATE="$2" GIT_AUTHOR_DATE="$2" git -C "$WORK" commit -q -m "$1"
}

commit "initial import" "2026-11-01T10:00:00Z"
GIT_COMMITTER_DATE="2026-11-02T10:00:00Z" git -C "$WORK" tag build-89

commit "feat: official change one" "2026-11-03T10:00:00Z"
GIT_COMMITTER_DATE="2026-11-04T10:00:00Z" git -C "$WORK" tag v1.3.0

commit "fix: later official fix" "2026-11-05T10:00:00Z"
GIT_COMMITTER_DATE="2026-11-06T10:00:00Z" git -C "$WORK" tag build-90

commit "chore: after the last official release" "2026-11-07T10:00:00Z"

# A pre-release tag that is newer than every official tag - the exact shape that broke the old selection.
commit "test prerelease commit" "2026-11-08T10:00:00Z"
GIT_COMMITTER_DATE="2026-11-09T10:00:00Z" git -C "$WORK" tag test-build-91

run_notes() { # run_notes <current-tag> [extra env…]
  local tag="$1"; shift
  ( cd "$WORK" && env CURRENT_TAG="$tag" "$@" bash "$SCRIPT" )
}

# 1. build-* and v* are official: the base is the newest one, not the pre-release.
OUT="$(run_notes build-91)"
printf '%s\n' "$OUT" | grep -q 'Changes since `build-90`' \
  || fail "expected the base to be build-90 (newest official tag), got: $OUT"
printf '%s\n' "$OUT" | grep -q 'test-build' && fail "a pre-release must never be the base: $OUT"
pass "a newer test-build-* tag is never used as the release base"

# 2. The range really starts at that base: earlier official commits are out, later ones are in.
printf '%s\n' "$OUT" | grep -q 'after the last official release' || fail "expected the commits after the base: $OUT"
printf '%s\n' "$OUT" | grep -q 'fix: later official fix' && fail "the range started too early (before build-90): $OUT"
pass "the range is base..HEAD, not newest-tag..HEAD"

# 3. A v* release excludes its own tag from the base.
OUT="$(run_notes v1.3.1)"
printf '%s\n' "$OUT" | grep -q 'Changes since `build-90`' || fail "expected build-90 as the base: $OUT"
pass "the tag being released is not its own base"

# 4. Policy-aware download section.
OUT="$(run_notes build-91 PUBLISH_OFFICIAL=true RELEASE_SIGNING_READY=true)"
printf '%s\n' "$OUT" | grep -q 'arm64-v8a' || fail "an official release lists the APKs: $OUT"
printf '%s\n' "$OUT" | grep -q 'Build only' && fail "an official release must not print the build-only notice: $OUT"
pass "official release lists the APK names"

OUT="$(run_notes build-91 PUBLISH_TEST=true)"
printf '%s\n' "$OUT" | grep -q 'Test Pre-Release' || fail "a test pre-release says so: $OUT"
pass "test pre-release carries the ephemeral-signing warning"

# 4a. A signed pre-release: says it is one, lists the APKs, and never claims the build-only path.
OUT="$(run_notes rc-build-111 PUBLISH_PRERELEASE=true RELEASE_SIGNING_READY=true)"
printf '%s\n' "$OUT" | grep -q 'release candidate, not an official release' \
  || fail "a signed pre-release says it is not an official release: $OUT"
printf '%s\n' "$OUT" | grep -q 'arm64-v8a' || fail "a signed pre-release lists the APK names: $OUT"
printf '%s\n' "$OUT" | grep -q 'Build only' && fail "a signed pre-release must not print the build-only notice: $OUT"
printf '%s\n' "$OUT" | grep -q 'Test Pre-Release' && fail "a signed pre-release must not claim ephemeral signing: $OUT"
pass "signed pre-release carries the release-candidate warning and the APK names"

OUT="$(run_notes build-91)"
printf '%s\n' "$OUT" | grep -q 'Build only' || fail "a build-only run says it published nothing: $OUT"
pass "build-only run publishes nothing and says so"

# 4b. A hand-written highlight file is printed before the commit list; without one, no heading.
mkdir -p "$WORK/docs/release-highlights"
printf '1.4.0\n' > "$WORK/version.txt"
printf '**Coins now have a real market price.**\n' > "$WORK/docs/release-highlights/1.4.0.md"
OUT="$(run_notes build-91)"
printf '%s\n' "$OUT" | grep -q "What's new" || fail "expected the highlights heading: $OUT"
printf '%s\n' "$OUT" | grep -q 'Coins now have a real market price' || fail "expected the highlight text: $OUT"
HIGHLINE="$(printf '%s\n' "$OUT" | grep -n 'Coins now have a real market price' | cut -d: -f1)"
COMMITLINE="$(printf '%s\n' "$OUT" | grep -n 'Changes since' | cut -d: -f1)"
[ "$HIGHLINE" -lt "$COMMITLINE" ] || fail "the summary must come before the commit list: $OUT"
rm -f "$WORK/docs/release-highlights/1.4.0.md"
OUT="$(run_notes build-91)"
printf '%s\n' "$OUT" | grep -q "What's new" && fail "no highlight file, no heading: $OUT"
pass "a version's highlight file is printed above the commit list, and only when it exists"

# 4c. An `rc-build-*` tag is never the release base either: the candidate is built on top of the last
# official tag, exactly like the final release will be.
GIT_COMMITTER_DATE="2026-11-10T10:00:00Z" git -C "$WORK" tag rc-build-111
OUT="$(run_notes rc-build-112)"
printf '%s\n' "$OUT" | grep -q 'Changes since `build-90`' \
  || fail "expected the newest official tag as the base, not the rc: $OUT"
printf '%s\n' "$OUT" | grep -q 'Changes since `rc-build' && fail "an rc tag must never be the base: $OUT"
pass "an rc-build-* tag is never used as the release base"

# 5. No official tag at all: falls back to recent commits, still without a pre-release base.
git -C "$WORK" tag -d build-89 build-90 v1.3.0 >/dev/null
OUT="$(run_notes build-99)"
printf '%s\n' "$OUT" | grep -q 'Recent commits' || fail "expected the recent-commits fallback: $OUT"
printf '%s\n' "$OUT" | grep -q 'test-build' && fail "a pre-release must never be the base: $OUT"
pass "without official tags it falls back to recent commits"

echo "all release-notes self-tests passed"
