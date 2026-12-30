# Security Policy

## Reporting a vulnerability

Please **do not** open a public issue for security problems.
Report privately via GitHub's [Security Advisories](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/security/advisories/new)
("Report a vulnerability") or by contacting the maintainer directly.

Include: affected version/build number, Android version and device, reproduction steps, and the
impact you believe it has. We aim to acknowledge reports within 7 days and to ship a fix or a
mitigation in the next release.

## Privacy

The privacy policy - what stays on the device, what leaves it, which hosts are contacted and how
to delete everything - is [`PRIVACY.md`](PRIVACY.md) (Persian) and [`PRIVACY.en.md`](PRIVACY.en.md)
(English). Contributions must keep both accurate; see [`CONTRIBUTING.md`](CONTRIBUTING.md).

## Supported versions

Only the latest published release receives security fixes. Builds produced locally from a fork are
out of scope.

## Attack surface and current mitigations

| Surface | Mitigation |
| --- | --- |
| In-app APK updater (`REQUEST_INSTALL_PACKAGES`) | HTTPS-only with an allowlist of GitHub/CDN hosts, redirect-downgrade rejection, mandatory SHA-256 + size from `chand-update-metadata.json`, ZIP/APK structure checks, exact package name, strictly newer `versionCode`, and a **pinned release signing certificate** (`EXPECTED_RELEASE_CERT_SHA256`). Anything that fails verification is deleted. |
| Live configuration (`chand-live-config.json`) | HTTPS-only, DNS-host validation (no credentials in URL, no IP literals, no loopback/private/link-local hosts), numeric range clamping, `USD` cannot be disabled, and a mandatory **ECDSA P-256 signature** over a canonical payload verified against a pinned public key before anything is applied. Signatures reject tampered configs, unknown key ids and (once a trust store is configured) unsigned documents. |
| Market data providers | No credentials are sent; prices are cross-checked across sources with divergence flagging, and stale/implausible quotes are excluded from consensus. |
| FileProvider | Exposes only `cache/updates/`, `exported="false"`, per-URI read grants for the installer intent. |
| Android backup (`allowBackup="true"`) | Kept on deliberately: restoring theme, language, pins, watchlist and alerts after a reinstall is a feature. Rules work per file, so the **portfolio lives in its own DataStore** (`chand_portfolio`) that cloud backup never includes; only device-to-device transfer carries it (`data_extraction_rules.xml`; `requireFlags="deviceToDeviceTransfer"` on API 28-30; left out entirely on API 24-27). The app holds no credentials, tokens or keys, so the settings file in a backup reveals preferences only. Holdings stored by 1.10.0 and earlier are moved out of the settings file on first launch. `BackupRulesTest` and `PortfolioStoreMigrationTest` pin both. |
| Permissions | `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES` (github flavor only), plus `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE` merged in by WorkManager for the scheduled alert checks. No analytics, ads, location, camera or storage access. |

## Automated scanning

| Check | What it does | Where |
| --- | --- | --- |
| CodeQL (`.github/workflows/codeql.yml`) | `security-extended` queries over the Kotlin/Java app (compiled with `:app:assembleGithubDebug`, same JDK 21 / Gradle 9.9.4 as CI) and over the GitHub Actions workflows. Runs on pushes to `main`, pull requests to `main` and weekly. | Security → Code scanning, and annotations on the PR |
| Dependency review (`.github/workflows/dependency-review.yml`) | Fails a pull request that introduces a dependency with a known **high or critical** vulnerability. Needs the repository's dependency graph (Settings → Code security); while it is off the job passes with a warning. | PR checks |
| Dependabot (`.github/dependabot.yml`) | Weekly version updates for Gradle and GitHub Actions. Every `uses:` in the workflows is pinned to a full commit SHA (version tag in a trailing comment), and Dependabot updates the SHA and comment together. Dependabot **alerts / security updates** are switched on by the owner in Settings → Code security. | Pull requests / Security → Dependabot |

### Triaged CodeQL alerts

- `java/android/backup-enabled` - **won't fix, by design.** `allowBackup` stays `true` for settings
  restore; the sensitive data (portfolio) is excluded from cloud backup per file, as described above.
- `java/android/arbitrary-apk-installation` - **false positive.** The only path to the install intent
  (`AppUpdateInstaller.launchInstallOrRequestPermission`, also used for a re-found cached APK via
  `findAlreadyDownloadedApk`) runs `UpdateSecurityValidator.verifyDownloadedApkForInstall` first:
  mandatory SHA-256 and exact size from verified `chand-update-metadata.json`, ZIP/APK structure,
  package `ir.thepoo7an.chand` only, `versionCode` strictly newer than installed and equal to the
  metadata, and every signer equal to the pinned `EXPECTED_RELEASE_CERT_SHA256` (debug cert rejected,
  fail-closed when unpinned). Downloads are HTTPS from allow-listed hosts into app-private
  `cacheDir/updates/`, anything failing is deleted, and store builds never install.

CodeQL runs as an *advanced* setup, so CodeQL "default setup" must stay disabled for this repository.
None of these jobs use repository secrets or publish anything.

## Known residual risks (documented, not fixed)

- **Live-config signing key custody** — the config is signed, so the remaining risk is the private
  key: store it as the `LIVE_CONFIG_SIGNING_KEY` Actions secret, never in the repository, and rotate
  it with the documented two-key window. Forks that clear the trust store fall back to accepting
  unsigned configs (debug-logged) for local development only.
- **Third-party data feeds** — provider outages, rate limits or upstream changes can make prices
  stale; the UI surfaces freshness and source attribution instead of hiding it.
- **Self-signed / ephemeral test builds** exist only on the explicit `publish=true, channel=test`
  path, are published as pre-releases (`test-build-<run>`), and cannot upgrade a properly signed
  install. Official releases are fail-closed: they require the release signing secrets and a pinned
  `CERT_SHA256` fingerprint, and a push to `main`/`master` never publishes (`scripts/resolve-publish-policy.sh`).
- **Signed release candidates** (`publish=true, channel=prerelease`) use the *same* release key and the
  same `CERT_SHA256` verification as an official release, which is intentional: a candidate must be
  installable over the installed signed build so testers keep their data. What keeps it from becoming
  "the" release is the rest of the contract - `prerelease: true`, a `rc-build-<run>` tag,
  `chand-update-metadata.json` withheld, a required semver pre-release suffix in `version.txt`, and
  `releases/latest` (the only thing the in-app updater reads, and it rejects pre-releases) left
  pointing at the last official release. The release key is therefore never used to sign a build that
  claims a version name it does not own.
