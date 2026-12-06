#!/usr/bin/env bash
# Opens, updates or closes the single deduplicated `source-monitor` issue from the verdict of
# scripts/source-monitor-report.py. Needs GH_TOKEN (the workflow's GITHUB_TOKEN, issues: write) and GH_REPO.
#
#   OUTCOME      failure | ok | inconclusive | missing
#   FINGERPRINT  hash of which checks failed; the issue is only touched when it changes
#   BODY         issue body file written by the report script
#   RUN_URL      link to this run
#   DRY_RUN      "true" prints the gh writes instead of running them (manual runs, non-main refs)
set -euo pipefail

LABEL="source-monitor"
TITLE="Source monitor: a live price source broke or diverged"
DRY_RUN="${DRY_RUN:-false}"

write() {
  if [ "$DRY_RUN" = "true" ]; then
    echo "[dry-run] gh $*"
  else
    gh "$@"
  fi
}

existing="$( (gh issue list --label "$LABEL" --state open --limit 1 --json number --jq '.[0].number // empty' 2>/dev/null) || true)"
echo "outcome=${OUTCOME:-} fingerprint=${FINGERPRINT:-} open issue=${existing:-none} dry_run=$DRY_RUN"

case "${OUTCOME:-}" in
  failure)
    if [ -z "$existing" ]; then
      write label create "$LABEL" --color B60205 --description "Scheduled live price-source monitor" --force
      write issue create --title "$TITLE" --label "$LABEL" --body-file "$BODY"
    else
      old="$( (gh issue view "$existing" --json body --jq .body | grep -o 'source-monitor-fingerprint: [0-9a-f]*' | awk '{print $2}') || true)"
      if [ -n "$old" ] && [ "$old" = "${FINGERPRINT:-}" ]; then
        echo "Issue #$existing already describes these failures; leaving it as is."
      else
        write issue edit "$existing" --body-file "$BODY"
        write issue comment "$existing" --body "The set of failing checks changed; the description is updated. Run: ${RUN_URL:-}"
      fi
    fi
    ;;
  ok)
    if [ -n "$existing" ]; then
      write issue close "$existing" --comment "Every reachable live source check passes again (run: ${RUN_URL:-}). Closing automatically."
    else
      echo "All reachable checks pass; no open issue."
    fi
    ;;
  inconclusive)
    echo "The runner could reach no source; nothing was verified, so the issue is left as it is."
    ;;
  *)
    echo "No verdict (${OUTCOME:-empty}); the issue is left as it is."
    ;;
esac
