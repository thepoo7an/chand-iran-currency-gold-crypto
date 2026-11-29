# Security Policy

## Reporting a vulnerability

Please **do not** open a public issue for security problems.
Report privately via GitHub's [Security Advisories](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/security/advisories/new)
("Report a vulnerability") or by contacting the maintainer directly.

Include: affected version/build number, Android version and device, reproduction steps, and the
impact you believe it has. We aim to acknowledge reports within 7 days and to ship a fix or a
mitigation in the next release.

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
| Permissions | `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `REQUEST_INSTALL_PACKAGES`. No analytics, ads, location, camera or storage access. |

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
