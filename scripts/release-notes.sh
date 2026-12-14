#!/usr/bin/env bash
# Builds the Markdown body of a GitHub Release and prints it on stdout.
#
# Why this exists: the release body used to derive its commit range from
#   git tag --sort=-v:refname | grep -v -F -x "$CURRENT_TAG" | head -n 1
# which happily picks a `test-build-*` pre-release (it sorts above `build-*` / `v*` when it is the newest
# tag), so an official release advertised "Changes since test-build-90" - a tag that is deleted or
# superseded, and a range that skips every real change in between. The base is now always the newest
# **official** tag (`v*` or `build-*`); pre-releases are never used as a baseline.
#
# Inputs (env, all optional):
#   CURRENT_TAG            tag being released (`v1.3.1` / `build-91`); defaults to GITHUB_REF_NAME on tags
#   PUBLISH_OFFICIAL       "true" when this run publishes a signed official release
#   PUBLISH_PRERELEASE     "true" when this run publishes a signed release candidate (prerelease=true)
#   PUBLISH_TEST           "true" when this run publishes an ephemeral test pre-release
#   RELEASE_SIGNING_READY  "true" when the real signing key was used
#   REPO_SLUG              owner/name, used only to name the APK files (defaults to github.repository)
#   MAX_COMMITS            commit lines in the body (default 50)
#
# Exit codes: 0 on success; 1 only when the repository itself cannot be read.
set -euo pipefail

CURRENT_TAG="${CURRENT_TAG:-}"
if [ -z "$CURRENT_TAG" ] && [ "${GITHUB_REF_TYPE:-}" = "tag" ]; then
  CURRENT_TAG="${GITHUB_REF_NAME:-}"
fi
if [ -z "$CURRENT_TAG" ] && [ -n "${GITHUB_REF:-}" ] && [ "${GITHUB_REF#refs/tags/}" != "$GITHUB_REF" ]; then
  CURRENT_TAG="${GITHUB_REF#refs/tags/}"
fi
MAX_COMMITS="${MAX_COMMITS:-50}"

git rev-parse --git-dir >/dev/null 2>&1 || {
  echo "release-notes: not inside a git repository" >&2
  exit 1
}

# Newest official tag that is not the one being released. `test-build-*` tags are pre-releases: signing
# key changes and superseded commits make them a misleading baseline, so they are skipped entirely.
previous_official_tag() {
  local tag
  while IFS= read -r tag; do
    [ -n "$tag" ] || continue
    [ "$tag" = "$CURRENT_TAG" ] && continue
    case "$tag" in
      test-build-*|rc-build-*) continue ;;
      v*|build-*) printf '%s\n' "$tag"; return 0 ;;
    esac
  done < <(git tag --list --sort=-creatordate)
  return 0
}

PREV_TAG="$(previous_official_tag)"

echo "### 📲 Download / دانلود فایل نصب"
if [ "${PUBLISH_OFFICIAL:-false}" = "true" ] && [ "${RELEASE_SIGNING_READY:-false}" = "true" ]; then
  echo "- **Most modern Android phones (\`arm64-v8a\`):** \`Nerkhnama-arm64-v8a-release.apk\` *(Recommended / پیشنهادی)*"
  echo "- **Older 32-bit devices (\`armeabi-v7a\`):** \`Nerkhnama-armeabi-v7a-release.apk\`"
  echo "- **Universal (all CPUs):** \`Nerkhnama-universal-release.apk\`"
elif [ "${PUBLISH_PRERELEASE:-false}" = "true" ] && [ "${RELEASE_SIGNING_READY:-false}" = "true" ]; then
  echo "⚠️ **Pre-release / پیش‌انتشار — release candidate, not an official release.** It is signed with the same release key as the official builds, so it installs over the previous version as a normal update. Because it is published with \`prerelease: true\` and without \`chand-update-metadata.json\`, \`releases/latest\` and the in-app updater never offer it. / این نسخه با همان کلید رسمی امضا شده و روی نسخهٔ نصب‌شده به‌شکل به‌روزرسانی می‌نشیند، اما به‌روزرسان داخل برنامه آن را پیشنهاد نمی‌دهد."
  echo ""
  echo "- **Most modern Android phones (\`arm64-v8a\`):** \`Nerkhnama-arm64-v8a-release.apk\` *(Recommended / پیشنهادی)*"
  echo "- **Older 32-bit devices (\`armeabi-v7a\`):** \`Nerkhnama-armeabi-v7a-release.apk\`"
  echo "- **Universal (all CPUs):** \`Nerkhnama-universal-release.apk\`"
elif [ "${PUBLISH_TEST:-false}" = "true" ]; then
  echo "⚠️ **Test Pre-Release (Ephemeral Signing):** release signing secrets (\`KEYSTORE_BASE64\`, \`STORE_PASSWORD\`, \`KEY_PASSWORD\`) are not set, so this pre-release is signed with a throwaway key. If you already have an older APK installed, uninstall it before installing this test build."
else
  echo "📦 **Build only — این اجرا هیچ Release منتشر نکرد / this run published no GitHub Release.**"
  echo ""
  echo "Publishing is manual: run **Actions → Build & Release Android APKs → Run workflow** with \`publish=true\` and \`channel=official\` (signed), \`channel=prerelease\` (signed release candidate), or push a \`v*\` tag. The APKs and \`chand-update-metadata.json\` are attached to this run as artifacts."
fi
echo ""

# A hand-written summary for this version, if the repository keeps one. Everything below is for
# maintainers (commit subjects, hashes); this is the only part a user reads, so it goes first and the
# commit list stays as the audit trail. `version.txt` names the file; `HIGHLIGHTS_FILE` overrides it.
VERSION_NAME=""
if [ -f version.txt ]; then VERSION_NAME="$(tr -d '[:space:]' < version.txt)"; fi
HIGHLIGHTS_FILE="${HIGHLIGHTS_FILE:-docs/release-highlights/${VERSION_NAME}.md}"
if [ -n "${HIGHLIGHTS_FILE:-}" ] && [ -f "$HIGHLIGHTS_FILE" ]; then
  echo "### ✨ What's new / تازه‌ها"
  echo ""
  cat "$HIGHLIGHTS_FILE"
  echo ""
fi

COMMITS=""
if [ -n "$PREV_TAG" ]; then
  echo "### 📝 Changes since \`$PREV_TAG\`"
  echo ""
  COMMITS="$(git log --no-merges --pretty=format:'- %s (%h)' "${PREV_TAG}..HEAD" 2>/dev/null | head -n "$MAX_COMMITS" || true)"
else
  echo "### 📝 Recent commits"
  echo ""
  COMMITS="$(git log --no-merges -n "$MAX_COMMITS" --pretty=format:'- %s (%h)' 2>/dev/null || true)"
fi

if [ -n "$COMMITS" ]; then
  printf '%s\n' "$COMMITS"
else
  echo "- No code changes since the previous official release."
fi

echo ""
echo "---"
echo ""
echo "- Version: \`${CURRENT_TAG:-version.txt}\`"
echo "- Base: \`${PREV_TAG:-initial commit}\`"
echo "- Commit: \`$(git rev-parse --short HEAD)\`"
echo "- Generated: $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
