#!/usr/bin/env python3
"""Keeps the repository's About box and its README header the way the owner set them.

Owner-only file. Do not edit, weaken or delete it without @thepoo7an's explicit approval.

Two jobs, both stdlib-only:

  enforce    Compares GitHub's live About box (description, homepage, topics, Discussions) with
             .github/repo-metadata.json. When REPO_ADMIN_TOKEN is set it puts every drifted field back;
             without it, it opens (or updates) one issue labelled `repo-metadata` and fails the run.

  check-pr   Fails a pull request that changes an owner-protected file or the protected README header
             block, unless the pull request carries the `owner-approved-metadata` label. Only the owner
             adds that label; agents must never add it.

  --self-test  Offline checks of the comparison and protection rules.
"""

from __future__ import annotations

import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

METADATA_PATH = ".github/repo-metadata.json"
APPROVAL_LABEL = "owner-approved-metadata"
ISSUE_LABEL = "repo-metadata"
API = "https://api.github.com"

# Files that only the owner changes. Deleting or editing any of them needs the approval label.
PROTECTED_FILES = [
    METADATA_PATH,
    ".github/workflows/repo-metadata-guard.yml",
    "scripts/repo_metadata_guard.py",
    "AGENTS.md",
    ".github/copilot-instructions.md",
]

# README regions between these markers are owner-protected (logo, title, tagline, badges).
BLOCK_START = "<!-- owner-protected:header:start -->"
BLOCK_END = "<!-- owner-protected:header:end -->"
PROTECTED_BLOCK_FILES = ["README.md", "README.en.md"]


# ---------------------------------------------------------------------------------------------- rules

def normalize_topics(topics):
    return sorted({str(t).strip().lower() for t in (topics or []) if str(t).strip()})


def drift(desired: dict, live: dict) -> dict:
    """Fields whose live value differs from the desired one, as {field: (live, desired)}."""
    out = {}
    for field in ("description", "homepage"):
        want = desired.get(field) or ""
        have = live.get(field) or ""
        if want != have:
            out[field] = (have, want)
    if "has_discussions" in desired and bool(live.get("has_discussions")) != bool(desired["has_discussions"]):
        out["has_discussions"] = (bool(live.get("has_discussions")), bool(desired["has_discussions"]))
    want_topics = normalize_topics(desired.get("topics"))
    have_topics = normalize_topics(live.get("topics"))
    if want_topics != have_topics:
        out["topics"] = (have_topics, want_topics)
    return out


def extract_block(text):
    """The protected README block, markers included, or None when the file has no complete block."""
    if text is None:
        return None
    start = text.find(BLOCK_START)
    if start < 0:
        return None
    end = text.find(BLOCK_END, start)
    if end < 0:
        return None
    return text[start:end + len(BLOCK_END)]


def violations(read_base, read_head) -> list:
    """Protected things that exist on the base and are changed or removed on the head.

    read_base / read_head take a path and return its text, or None when it does not exist there.
    Adding a protected file or block for the first time is allowed; touching one that exists is not.
    """
    found = []
    for path in PROTECTED_FILES:
        base = read_base(path)
        if base is None:
            continue
        head = read_head(path)
        if head is None:
            found.append(f"{path}: deleted")
        elif head != base:
            found.append(f"{path}: changed")
    for path in PROTECTED_BLOCK_FILES:
        base_block = extract_block(read_base(path))
        if base_block is None:
            continue
        head_block = extract_block(read_head(path))
        if head_block is None:
            found.append(f"{path}: protected header block removed")
        elif head_block != base_block:
            found.append(f"{path}: protected header block changed")
    return found


# --------------------------------------------------------------------------------------------- GitHub

def gh(method, path, token, body=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(API + path, data=data, method=method)
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if token:
        req.add_header("Authorization", f"Bearer {token}")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read()
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as error:
        detail = error.read().decode(errors="replace")[:500]
        raise SystemExit(f"GitHub {method} {path} -> HTTP {error.code}: {detail}")


def describe(changes: dict) -> str:
    lines = []
    for field, (have, want) in changes.items():
        lines.append(f"- `{field}`: live `{have}` → expected `{want}`")
    return "\n".join(lines)


def report_issue(repo, token, changes):
    open_issues = gh("GET", f"/repos/{repo}/issues?labels={ISSUE_LABEL}&state=open&per_page=1", token)
    body = (
        "The repository's About box no longer matches `.github/repo-metadata.json`:\n\n"
        f"{describe(changes)}\n\n"
        "Something other than the owner changed it (most likely an agent). This guard can put it back by "
        "itself once the owner adds a `REPO_ADMIN_TOKEN` secret (fine-grained token, this repository only, "
        "permission **Administration: Read and write**). Until then, restore it by hand in the About box."
    )
    if open_issues:
        number = open_issues[0]["number"]
        gh("POST", f"/repos/{repo}/issues/{number}/comments", token, {"body": body})
        print(f"Updated issue #{number}")
    else:
        issue = gh("POST", f"/repos/{repo}/issues", token,
                   {"title": "Repository About box drifted from repo-metadata.json", "body": body,
                    "labels": [ISSUE_LABEL]})
        print(f"Opened issue #{issue.get('number')}")


def close_issues(repo, token, note):
    for issue in gh("GET", f"/repos/{repo}/issues?labels={ISSUE_LABEL}&state=open&per_page=20", token):
        gh("POST", f"/repos/{repo}/issues/{issue['number']}/comments", token, {"body": note})
        gh("PATCH", f"/repos/{repo}/issues/{issue['number']}", token, {"state": "closed"})
        print(f"Closed issue #{issue['number']}")


def enforce() -> int:
    repo = os.environ["GITHUB_REPOSITORY"]
    read_token = os.environ.get("GITHUB_TOKEN", "")
    admin_token = os.environ.get("REPO_ADMIN_TOKEN", "")
    with open(METADATA_PATH, encoding="utf-8") as fh:
        desired = json.load(fh)

    live = gh("GET", f"/repos/{repo}", read_token)
    changes = drift(desired, live)
    if not changes:
        print("About box matches repo-metadata.json.")
        close_issues(repo, read_token, "The About box matches `.github/repo-metadata.json` again.")
        return 0

    print("Drift found:\n" + describe(changes))
    if not admin_token:
        report_issue(repo, read_token, changes)
        print("::error::About box drifted and REPO_ADMIN_TOKEN is not set, so it was not restored.")
        return 1

    patch = {k: desired.get(k) or "" for k in ("description", "homepage") if k in changes}
    if "has_discussions" in changes:
        patch["has_discussions"] = bool(desired["has_discussions"])
    if patch:
        gh("PATCH", f"/repos/{repo}", admin_token, patch)
    if "topics" in changes:
        gh("PUT", f"/repos/{repo}/topics", admin_token, {"names": normalize_topics(desired.get("topics"))})

    after = drift(desired, gh("GET", f"/repos/{repo}", read_token))
    if after:
        print("::error::Restore did not stick:\n" + describe(after))
        return 1
    print("Restored the About box.")
    close_issues(repo, read_token, "The guard restored the About box from `.github/repo-metadata.json`.")
    return 0


# ----------------------------------------------------------------------------------------- pull request

def git_show(rev, path):
    result = subprocess.run(["git", "show", f"{rev}:{path}"], capture_output=True)
    if result.returncode != 0:
        return None
    return result.stdout.decode("utf-8", errors="replace")


def check_pr(base, head) -> int:
    labels = {l.strip() for l in os.environ.get("PR_LABELS", "").split(",") if l.strip()}
    found = violations(lambda p: git_show(base, p), lambda p: git_show(head, p))
    if not found:
        print("No owner-protected file or block is touched.")
        return 0
    print("This pull request touches owner-protected repository metadata:")
    for item in found:
        print(f"  - {item}")
    if APPROVAL_LABEL in labels:
        print(f"Allowed: the owner approved it with the `{APPROVAL_LABEL}` label.")
        return 0
    print(f"::error::Owner-protected metadata changed without the `{APPROVAL_LABEL}` label. "
          "Revert these changes, or ask @thepoo7an to approve them.")
    return 1


# ------------------------------------------------------------------------------------------- self-test

def self_test() -> int:
    failures = []

    def check(name, cond):
        if not cond:
            failures.append(name)

    desired = {"description": "d", "homepage": "", "has_discussions": True, "topics": ["Kotlin", "android"]}
    check("no drift", drift(desired, {"description": "d", "homepage": None, "has_discussions": True,
                                      "topics": ["android", "kotlin"]}) == {})
    d = drift(desired, {"description": "x", "homepage": "", "has_discussions": False, "topics": []})
    check("drift fields", set(d) == {"description", "has_discussions", "topics"})
    check("topics normalized", d["topics"][1] == ["android", "kotlin"])

    readme = f"a\n{BLOCK_START}\nlogo\n{BLOCK_END}\nbody"
    check("block found", extract_block(readme) == f"{BLOCK_START}\nlogo\n{BLOCK_END}")
    check("no block", extract_block("plain") is None)
    check("half block", extract_block(BLOCK_START + " x") is None)

    base = {"AGENTS.md": "rules", "README.md": readme, METADATA_PATH: "{}"}
    same = lambda p: base.get(p)
    check("unchanged ok", violations(same, same) == [])
    check("body edit ok", violations(same, lambda p: readme.replace("body", "new body") if p == "README.md"
                                     else base.get(p)) == [])
    check("block edit caught", violations(same, lambda p: readme.replace("logo", "x") if p == "README.md"
                                          else base.get(p)) == ["README.md: protected header block changed"])
    check("block removal caught", violations(same, lambda p: "body" if p == "README.md" else base.get(p))
          == ["README.md: protected header block removed"])
    check("file delete caught", violations(same, lambda p: None if p == "AGENTS.md" else base.get(p))
          == ["AGENTS.md: deleted"])
    check("file edit caught", violations(same, lambda p: "{\"x\":1}" if p == METADATA_PATH else base.get(p))
          == [f"{METADATA_PATH}: changed"])
    check("first add ok", violations(lambda p: None, same) == [])

    if failures:
        print("FAILED: " + ", ".join(failures))
        return 1
    print("repo_metadata_guard self-test: all checks passed")
    return 0


def main(argv) -> int:
    if len(argv) >= 2 and argv[1] == "--self-test":
        return self_test()
    if len(argv) >= 2 and argv[1] == "enforce":
        return enforce()
    if len(argv) == 4 and argv[1] == "check-pr":
        return check_pr(argv[2], argv[3])
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
