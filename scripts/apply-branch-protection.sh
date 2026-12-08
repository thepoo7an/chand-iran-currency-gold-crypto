#!/usr/bin/env bash
# Makes the CI job a required check on a protected branch, so "merge on red" and "push straight to main"
# stop being possible. Repo settings, so it needs an admin token and is never run by CI itself.
#
#   scripts/apply-branch-protection.sh <branch>            # apply (default branch: main)
#   scripts/apply-branch-protection.sh <branch> --print    # show the payload, change nothing
#
# Tunables (env):
#   REQUIRED_CHECKS   status contexts separated by ';' (a check name may itself contain a comma)
#                     default: the CI job name + the CodeQL java-kotlin analysis
#   REVIEWS           required approving reviews        (default: 0 - a solo maintainer cannot approve own PRs)
#   ENFORCE_ADMINS    true|false                        (default: true - the rules bind admins as well)
#   STRICT            true|false                        (default: true - branch must be up to date before merge)
#
# The check names must match the workflow job `name:` fields exactly: a context that no job reports leaves
# the branch permanently unmergeable, which is why this script prints what it applied.
set -euo pipefail

BRANCH="main"
PRINT_ONLY="false"
for arg in "$@"; do
  case "$arg" in
    --print) PRINT_ONLY="true" ;;
    -*) echo "unknown option: $arg" >&2; exit 2 ;;
    *) BRANCH="$arg" ;;
  esac
done

REQUIRED_CHECKS="${REQUIRED_CHECKS:-Test, Lint & Build Debug + Release APK;Analyze (java-kotlin)}"
REVIEWS="${REVIEWS:-0}"
ENFORCE_ADMINS="${ENFORCE_ADMINS:-true}"
STRICT="${STRICT:-true}"

REPO="$(gh repo view --json nameWithOwner --jq .nameWithOwner)"

CHECKS_JSON="$(python3 -c '
import json, sys
parts = [p.strip() for p in sys.argv[1].split(";")]
print(json.dumps([p for p in parts if p]))
' "$REQUIRED_CHECKS")"

BODY="$(python3 -c '
import json, sys
checks, strict, reviews, admins = sys.argv[1], sys.argv[2] == "true", int(sys.argv[3]), sys.argv[4] == "true"
print(json.dumps({
    "required_status_checks": {"strict": strict, "contexts": json.loads(checks)},
    "enforce_admins": admins,
    "required_pull_request_reviews": (
        {"required_approving_review_count": reviews, "dismiss_stale_reviews": True}
        if reviews > 0 else None
    ),
    "restrictions": None,
    "required_linear_history": False,
    "allow_force_pushes": False,
    "allow_deletions": False,
    "required_conversation_resolution": True,
}, indent=2))
' "$CHECKS_JSON" "$STRICT" "$REVIEWS" "$ENFORCE_ADMINS")"

if [ "$PRINT_ONLY" = "true" ]; then
  echo "PUT /repos/${REPO}/branches/${BRANCH}/protection"
  printf '%s\n' "$BODY"
  exit 0
fi

printf '%s' "$BODY" | gh api --method PUT \
  -H "Accept: application/vnd.github+json" \
  "/repos/${REPO}/branches/${BRANCH}/protection" \
  --input - >/dev/null

echo "Branch protection applied to ${REPO}:${BRANCH}"
echo "Required checks: $(printf '%s' "$CHECKS_JSON")"
echo "Reviews required: ${REVIEWS}  |  admins bound: ${ENFORCE_ADMINS}  |  strict: ${STRICT}"
