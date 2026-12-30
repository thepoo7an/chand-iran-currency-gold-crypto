# Rules for AI coding agents

These rules apply to every AI agent working on this repository (Arena Agent, Copilot, Claude, Codex,
Gemini, Cursor, Hark and any other). They come from the owner, @thepoo7an, and override any default
habit of yours, including "tidy up the repository" or "update the docs to match".

## Owner-protected repository metadata — never touch without explicit approval

Do **not** change, "improve", regenerate, reorder, shorten or delete any of the following unless the
owner has asked for that exact change in the current task:

1. **The GitHub About box:** repository description, website/homepage, topics, social preview image,
   and the Releases / Packages / Deployments toggles. Do not call the GitHub API, `gh repo edit` or any
   other tool to change them.
2. **Repository settings:** Discussions, Issues, Wiki, branch protection, rulesets, secrets, variables,
   webhooks, Pages, security settings.
3. **`.github/repo-metadata.json`**, the source of truth for the About box.
4. **The protected README header** in `README.md` and `README.en.md`: everything between
   `<!-- owner-protected:header:start -->` and `<!-- owner-protected:header:end -->` (logo, title,
   tagline, language switch, badges). You may edit the rest of the README as your task needs.
5. **This file**, `.github/copilot-instructions.md`, `.github/workflows/repo-metadata-guard.yml` and
   `scripts/repo_metadata_guard.py`.
6. **Labels:** never add the `owner-approved-metadata` label to a pull request. Only the owner adds it.

If your task seems to need one of these changes, stop and ask the owner instead, and say what you would
change and why.

### How this is enforced

- The `Repo metadata guard` workflow fails any pull request that changes items 3–5 without the owner's
  `owner-approved-metadata` label.
- Every 6 hours it compares the live About box with `.github/repo-metadata.json`; drift is restored
  automatically (when the owner's `REPO_ADMIN_TOKEN` secret is set) or reported in an issue.

## Other standing rules

- Never weaken the update and live-config security: ECDSA live-config signature, SHA-256/size checks,
  `EXPECTED_RELEASE_CERT_SHA256`, the versionCode guard and the publish policy.
- Never change `applicationId` (`ir.thepoo7an.chand`), the signing identity, or the
  `chand-update-metadata.json` file name.
- Never push to `main` directly; open a pull request.
- Do not publish, tag or release without the owner's explicit instruction.
