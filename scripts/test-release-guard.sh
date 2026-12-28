#!/usr/bin/env bash
# Self-tests for the "Guard versionCode and signer continuity against latest release" step of
# .github/workflows/release-apk.yml.
#
# The step is the only thing standing between a bad release and every installed user, and it used to fail
# build-only runs on main: a `publish=false` run can start *before* a tag run, so it is assigned a lower
# run_number - and therefore a lower versionCode - than the release that tag run publishes while the
# build-only run is still building. Nothing was published and nothing was wrong, yet main went red.
#
# These tests extract the real `run:` block from the workflow instead of restating its logic, so the YAML
# and the tests cannot drift apart. The Android tools, `curl` and `gh` are replaced with fakes that answer
# from environment variables.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
WORKFLOW="$ROOT/.github/workflows/release-apk.yml"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

fail() { echo "FAIL: $*" >&2; exit 1; }
pass() { echo "ok - $*"; }

[ -f "$WORKFLOW" ] || fail "workflow not found: $WORKFLOW"

# --- extract the step's script ---------------------------------------------------------------
python3 - "$WORKFLOW" "$WORK/guard.sh" <<'PYEOF'
import sys

workflow, out = sys.argv[1], sys.argv[2]
lines = open(workflow, encoding="utf-8").read().split("\n")

header = "      - name: Guard versionCode and signer continuity against latest release"
try:
    start = lines.index(header)
except ValueError:
    raise SystemExit("guard step not found in the workflow")

idx = start
while idx < len(lines) and not lines[idx].startswith("        run: |"):
    idx += 1
if idx == len(lines):
    raise SystemExit("guard step has no `run: |` block")

body = []
for line in lines[idx + 1:]:
    if line.strip() and not line.startswith("          "):
        break
    body.append(line[10:] if line.strip() else "")

open(out, "w", encoding="utf-8").write("\n".join(body) + "\n")
PYEOF

[ -s "$WORK/guard.sh" ] || fail "extracted guard script is empty"
bash -n "$WORK/guard.sh" || fail "extracted guard script does not parse"

# --- fakes -----------------------------------------------------------------------------------
mkdir -p "$WORK/tools" "$WORK/bin"

cat > "$WORK/tools/aapt2" <<'FAKE'
#!/usr/bin/env bash
case "$3" in
  dist/*|*/dist/*) pkg="${FAKE_NEW_PKG:-ir.thepoo7an.chand}"; vcode="${FAKE_NEW_VCODE:-150}" ;;
  *)               pkg="${FAKE_PREV_PKG:-ir.thepoo7an.chand}"; vcode="${FAKE_PREV_VCODE:-150}" ;;
esac
printf "package: name='%s' versionCode='%s' versionName='1.8.0'\n" "$pkg" "$vcode"
FAKE

cat > "$WORK/tools/apksigner" <<'FAKE'
#!/usr/bin/env bash
# Digests are padded to a full 64 hex characters, because the guard now refuses anything shorter.
pad() { printf '%-64s' "$1" | tr ' ' '0'; }
case "$3" in
  # The APK this run built also carries a v3 signer with an SDK range, so `--print-certs` prints it as a
  # block with the digest on its own line. That shape is exactly what broke the v1.9.0 release run.
  dist/*|*/dist/*)
    echo "Verified using v3 scheme (APK Signature Scheme v3): true"
    echo "Signer (minSdkVersion=24, maxSdkVersion=32) (APK Signature Scheme v3):"
    echo "  certificate DN: CN=Chand"
    echo "  certificate SHA-256 digest: $(pad "${FAKE_NEW_SHA:-aaaa}")"
    ;;
  *)
    echo "Signer #1 certificate SHA-256 digest: $(pad "${FAKE_PREV_SHA:-aaaa}")"
    ;;
esac
FAKE

cat > "$WORK/bin/curl" <<'FAKE'
#!/usr/bin/env bash
out=""; url=""
while [ $# -gt 0 ]; do
  case "$1" in
    -o) out="$2"; shift 2 ;;
    -*) shift ;;
    *) url="$1"; shift ;;
  esac
done
case "$url" in
  *api.github.com*)
    [ "${FAKE_CURL_FAIL:-false}" = "true" ] && exit 22
    cp "$FAKE_RELEASES_JSON" "$out"
    ;;
  *) printf 'dummy-apk-bytes' > "$out" ;;  # never a real APK: only the fakes read it
esac
exit 0
FAKE

cat > "$WORK/bin/gh" <<'FAKE'
#!/usr/bin/env bash
# Force the curl fallback; `gh release download` is expected to fail here.
exit 1
FAKE

chmod +x "$WORK/tools/aapt2" "$WORK/tools/apksigner" "$WORK/bin/curl" "$WORK/bin/gh"

# Releases as the API returns them: a newer pre-release first (must be ignored) and the official release
# whose universal APK is the continuity base.
cat > "$WORK/releases.json" <<'JSON'
[
  {"tag_name": "rc-build-144", "draft": false, "prerelease": true,
   "assets": [{"name": "Nerkhnama-universal-release.apk", "browser_download_url": "https://example.invalid/rc.apk"}]},
  {"tag_name": "v1.8.0", "draft": false, "prerelease": false,
   "assets": [
     {"name": "Nerkhnama-arm64-v8a-release.apk", "browser_download_url": "https://example.invalid/arm.apk"},
     {"name": "Nerkhnama-universal-release.apk", "browser_download_url": "https://example.invalid/prev.apk"}
   ]}
]
JSON

cat > "$WORK/releases_prerelease_only.json" <<'JSON'
[
  {"tag_name": "rc-build-144", "draft": false, "prerelease": true,
   "assets": [{"name": "Nerkhnama-universal-release.apk", "browser_download_url": "https://example.invalid/rc.apk"}]}
]
JSON

# --- runner ----------------------------------------------------------------------------------
CASE_DIR=""

setup_case() { # setup_case <name>
  CASE_DIR="$WORK/case-$1"
  mkdir -p "$CASE_DIR/dist"
  # The step runs from the repository root and reads `scripts/apk-signer-digest.sh` relatively, so each
  # case gets the same layout instead of a copy of the script.
  ln -sfn "$ROOT/scripts" "$CASE_DIR/scripts"
  printf 'dummy-apk-bytes' > "$CASE_DIR/dist/Nerkhnama-universal-release.apk"
}

run_guard() { # run_guard [VAR=value ...] - runs the real script, captures output, returns its status
  local status=0
  (
    cd "$CASE_DIR"
    env \
      PATH="$WORK/bin:$PATH" \
      BUILD_TOOLS_DIR="$WORK/tools" \
      REPO_SLUG="thepoo7an/chand-iran-currency-gold-crypto" \
      GH_TOKEN="fake-token" \
      FAKE_RELEASES_JSON="${FAKE_RELEASES_JSON:-$WORK/releases.json}" \
      "$@" \
      bash -eo pipefail "$WORK/guard.sh"
  ) > "$CASE_DIR/out.log" 2>&1 || status=$?
  return "$status"
}

expect_pass() { # expect_pass <case> <needle-or-empty>
  local case_name="$1" needle="${2:-}"
  run_guard "${@:3}" && : || fail "$case_name: expected success, got failure: $(tail -n 3 "$CASE_DIR/out.log")"
  if [ -n "$needle" ]; then
    grep -qF "$needle" "$CASE_DIR/out.log" || fail "$case_name: expected output to contain '$needle': $(tail -n 5 "$CASE_DIR/out.log")"
  fi
  pass "$case_name"
}

expect_fail() { # expect_fail <case> <needle> [VAR=value ...]
  local case_name="$1" needle="$2"
  if run_guard "${@:3}"; then
    fail "$case_name: expected failure, but the guard passed: $(tail -n 3 "$CASE_DIR/out.log")"
  fi
  grep -qF "$needle" "$CASE_DIR/out.log" || fail "$case_name: expected error '$needle': $(tail -n 5 "$CASE_DIR/out.log")"
  pass "$case_name"
}

# 1. A publishing run whose versionCode is ahead of the latest release passes.
setup_case publishing-ahead
FAKE_NEW_VCODE=151 expect_pass "publishing run ahead of the latest release" "Previous: package=ir.thepoo7an.chand versionCode=150" \
  PUBLISH_OFFICIAL=true

# 2. A publishing run that reuses the released versionCode is still a hard failure.
setup_case publishing-equal
FAKE_NEW_VCODE=150 expect_fail "publishing run reusing the released versionCode" "must be strictly greater" \
  PUBLISH_OFFICIAL=true

# 3. A publishing pre-release behind the latest official release is a hard failure too.
setup_case publishing-behind
FAKE_NEW_VCODE=149 expect_fail "publishing pre-release behind the latest release" "must be strictly greater" \
  PUBLISH_PRERELEASE=true

# 4. The race that broke main: a build-only run with a lower versionCode is information, not an error.
setup_case buildonly-behind
FAKE_NEW_VCODE=148 expect_pass "build-only run behind the latest release is a notice, not a failure" \
  "::notice::Build-only run (publish=false)" \
  PUBLISH_OFFICIAL=false PUBLISH_PRERELEASE=false PUBLISH_TEST=false

# 5. The same shape with every publish flag unset (the normal push-to-main run).
setup_case buildonly-unset
FAKE_NEW_VCODE=148 expect_pass "build-only run with no publish flag set" \
  "::notice::Build-only run (publish=false)"

# 6. A build-only run ahead of the latest release says nothing at all.
setup_case buildonly-ahead
FAKE_NEW_VCODE=151 run_guard PUBLISH_OFFICIAL=false >/dev/null 2>&1 \
  || fail "build-only run ahead of the latest release should pass: $(tail -n 3 "$CASE_DIR/out.log")"
grep -qF "::notice::Build-only run" "$CASE_DIR/out.log" \
  && fail "an ahead-of-release build-only run must not print the behind notice"
pass "build-only run ahead of the latest release passes silently"

# 7. A different package id is a failure on every signed run, publishing or not.
setup_case package-mismatch
FAKE_NEW_PKG=ir.thepoo7an.other expect_fail \
  "package id mismatch fails a build-only run as well" "Package ID mismatch" PUBLISH_OFFICIAL=false

# 8. A different signer is a failure on every signed run, publishing or not.
setup_case signer-mismatch
FAKE_NEW_SHA=bbbb expect_fail "signer mismatch fails a build-only run as well" "Signer SHA-256 mismatch" \
  PUBLISH_OFFICIAL=false

# 9. Only pre-releases exist: there is no base yet, so the guard steps aside.
setup_case no-official-release
FAKE_RELEASES_JSON="$WORK/releases_prerelease_only.json" expect_pass \
  "no official release yet: guard skips" "No previous published release APK found"

# 10. The releases API is unreachable: warn and keep building instead of blocking a release.
setup_case api-unreachable
FAKE_CURL_FAIL=true expect_pass "unreachable releases API warns instead of failing" \
  "Could not query GitHub releases"

echo
echo "All release-guard self-tests passed"
