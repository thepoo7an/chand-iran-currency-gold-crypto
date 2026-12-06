#!/usr/bin/env python3
"""Turn the live source monitor's JSON report into a job summary, an issue body and a verdict.

Reads ``$REPORT`` (written by ``LiveSourceMonitorTest``), appends a table to ``$GITHUB_STEP_SUMMARY``,
writes the issue body to ``$BODY`` and sets these step outputs in ``$GITHUB_OUTPUT``:

- ``outcome``: ``failure`` (a format change, an empty payload, an implausible value or a cross-source
  divergence), ``ok`` (no failure and at least one source verified), ``inconclusive`` (no failure, but
  the runner could reach nothing, so nothing was proven) or ``missing`` (no report: the monitor itself
  did not run).
- ``fingerprint``: a short hash of *which* checks failed (not their values), so the issue is only
  updated when the set of failures changes, not on every 6-hour run.

"Unreachable from the runner" (403, geo-block, WAF page, Cloudflare challenge, timeout) is listed as a
warning and never counts as a failure: GitHub runners are foreign IPs, the app's users are in Iran.
"""

import hashlib
import json
import os
import sys

MARKER = "source-monitor-fingerprint"


def out(key, value):
    path = os.environ.get("GITHUB_OUTPUT")
    if path:
        with open(path, "a", encoding="utf-8") as fh:
            fh.write(f"{key}={value}\n")
    print(f"{key}={value}")


def summary(text):
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if path:
        with open(path, "a", encoding="utf-8") as fh:
            fh.write(text + "\n")
    else:
        print(text)


def failure_key(text):
    if text.startswith("USDT/Toman divergence"):
        return "usdt-divergence"
    if text.startswith("Global FX mirrors"):
        return "fx-divergence"
    return text.split(" (", 1)[0]


def cell(value):
    return str(value).replace("|", "\\|").replace("\n", " ")


def main():
    report_path = os.environ.get("REPORT", "")
    body_path = os.environ.get("BODY", "issue.md")
    run_url = os.environ.get("RUN_URL", "")

    if not report_path or not os.path.isfile(report_path):
        summary("## Source monitor\n\n:x: No report was written: the monitor itself did not run "
                "(Gradle or Robolectric failure). See the job log.")
        out("outcome", "missing")
        out("fingerprint", "")
        return 0

    with open(report_path, encoding="utf-8") as fh:
        report = json.load(fh)

    failures = report.get("realFailures", [])
    unreachable = report.get("unreachable", [])
    verified = int(report.get("verifiedCount", 0))
    endpoints = report.get("endpoints", [])

    if failures:
        outcome = "failure"
    elif verified > 0:
        outcome = "ok"
    else:
        outcome = "inconclusive"

    icons = {"OK": ":white_check_mark: ok", "UNREACHABLE": ":warning: unreachable from runner", "FAILURE": ":x: failure"}
    lines = [
        "## Source monitor",
        "",
        f"**Verdict: {outcome}** — verified {verified}, failures {len(failures)}, unreachable {len(unreachable)}",
        "",
        "| Check | Provider | Status | HTTP | Detail |",
        "|---|---|---|---|---|",
    ]
    for e in endpoints:
        lines.append(
            f"| `{cell(e.get('id'))}` | {cell(e.get('provider'))} | {icons.get(e.get('status'), e.get('status'))} "
            f"| {cell(e.get('httpCode') if e.get('httpCode') is not None else '-')} | {cell(e.get('detail', ''))} |"
        )
    if failures:
        lines += ["", "### Real failures", ""] + [f"- {cell(f)}" for f in failures]
    if unreachable:
        lines += [
            "",
            "### Unreachable from the runner (warning only)",
            "",
            "GitHub runners use foreign IPs; Iranian exchanges often refuse them. This is not an outage for users in Iran.",
            "",
        ] + [f"- {cell(u)}" for u in unreachable]
    summary("\n".join(lines))

    keys = sorted({failure_key(f) for f in failures})
    fingerprint = hashlib.sha256("\n".join(keys).encode()).hexdigest()[:16] if keys else ""

    body = [
        "The scheduled source monitor found a live price source that the app can no longer use as-is.",
        "",
        "Each item below was **received by the runner** and failed the app's own parsers or sanity checks "
        "(format change, empty payload, implausible value) or disagrees with the other sources. "
        "Hosts that merely refused the runner's foreign IP are not listed here.",
        "",
        "### Failing checks",
        "",
    ] + [f"- {f}" for f in failures] + [
        "",
        f"Latest run: {run_url}" if run_url else "",
        "",
        "This issue is updated when the set of failing checks changes and closed automatically once every "
        "reachable check passes again. Details: `docs/source-monitor.md`.",
        "",
        f"<!-- {MARKER}: {fingerprint} -->",
    ]
    with open(body_path, "w", encoding="utf-8") as fh:
        fh.write("\n".join(body) + "\n")

    out("outcome", outcome)
    out("fingerprint", fingerprint)
    return 0


if __name__ == "__main__":
    sys.exit(main())
