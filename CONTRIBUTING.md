# Contributing to Nerkhnama

Thanks for wanting to help. Nerkhnama is a Persian-first, ad-free, tracker-free price app for
Iranian markets. The rules below are short and mostly non-negotiable, because they are the product.

Persian or English are both fine in issues, pull requests and reviews.

---

## The red lines

A pull request that crosses any of these is not merged, no matter how good the feature is:

1. **No ads, no analytics, no tracking, no accounts.** No advertising SDK, no Firebase Analytics /
   Crashlytics / Messaging, no attribution SDK, no "just a small telemetry event".
2. **No new permission** without a discussion issue first, and no permission at all that the
   `store` flavour would then need but shouldn't have (see `app/src/store/AndroidManifest.xml`).
3. **No new host** contacted at runtime without a discussion issue. The app is Iran-first on purpose:
   every host is reachable from Iran without a VPN, and every host is listed in
   [`PRIVACY.md`](PRIVACY.md). A new endpoint means updating that table in the same PR.
4. **No data leaves the device.** If a change would send anything to a server, it needs an explicit
   design discussion and a privacy-policy update *before* the code.
5. **No store re-signing, no key changes, no "temporarily disable the signature check".** The
   live-config signature and the pinned release certificate stay enforced; fail-closed is the point.
6. **Prices must stay explainable.** Any new source must keep its provenance visible (which sources
   accepted or rejected an asset, publish time and fetch time), and must respect the consensus and
   divergence rules in `docs/provider-split.md`.

## Getting set up

- **JDK 21** (Temurin or OpenJDK).
- **Android SDK** with `compileSdk 37` (API 37.1), `minSdk 24`, `targetSdk 36`.
- The Gradle wrapper in the repo (`./gradlew`, Gradle 9.9.4); no separate Gradle install.
- Python 3 for the helper scripts under `scripts/` (only the stdlib plus `pyyaml` for
  `validate-workflows.py`).

```bash
git clone https://github.com/thepoo7an/chand-iran-currency-gold-crypto.git
cd chand-iran-currency-gold-crypto
./gradlew :app:assembleGithubDebug
```

## Before you open a pull request

Run the same checks CI runs. The whole set takes a few minutes locally:

```bash
# Kotlin/Robolectric tests (the big one, 800+ tests)
./gradlew :app:testGithubDebugUnitTest

# Store-flavour guard (APK must not carry the in-app updater permission)
./gradlew :app:testStoreDebugUnitTest --tests "ir.thepoo7an.chand.StoreDistributionTest"

# Lint and both build flavours
./gradlew :app:lintGithubDebug
./gradlew :app:assembleGithubDebug
./gradlew :app:assembleStoreRelease

# Script and workflow self-tests
python3 scripts/validate-workflows.py
bash scripts/test-compute-version.sh
bash scripts/test-live-config-signature.sh
bash scripts/test-publish-policy.sh
bash scripts/test-release-notes.sh
bash scripts/test-verify-store-apk.sh
bash scripts/test-release-guard.sh
python3 scripts/analyze-traffic-ledger.py --self-test
```

CI runs these as parallel jobs (`ci.yml`) plus CodeQL (`codeql.yml`) and dependency review. A pull
request is reviewed only once every check is green.

## Code expectations

- **Kotlin + Jetpack Compose** (and Glance for widgets). Match the surrounding style: two-space
  indent, trailing commas, expression-bodied functions where the file already does that.
- **Tests come with the change.** A new rule, parser, formatter or edge case deserves a unit test; a
  new screen or a visual state deserves a Robolectric test. The repo has ~100 test files and ~850
  tests — follow the closest existing one instead of inventing a new pattern.
- **UI screenshots:** if you change how a screen looks, read [`docs/ui-screenshots.md`](docs/ui-screenshots.md).
  Recording is `./gradlew :app:recordRoborazziGithubDebug`; CI records automatically while no golden
  exists and verifies once one does.
- **Determinism matters.** No `System.currentTimeMillis()`, `Random`, or real network calls in tests;
  inject a clock and a fake source. Tests that flake get fixed or removed, not retried forever.
- **Docs move with the code.** Changing behaviour means updating the matching page in `docs/`,
  `README.md` / `README.en.md` where user-visible, and `CHANGELOG.md` under *Unreleased*.
- **Persian text** goes through the existing string resources and formatting helpers; keep
  `usePersianDigits` behaviour intact, and never hardcode a number format in a composable.

## Commits and pull requests

- **One change per pull request**, with a title that says what changed (for example
  `Move composeBom to 2026.12.00 and compileSdk to 37.1`).
- **Describe the "why" in the body**, and be honest about risk and what you did not verify. A pull
  request that says "tested on a Pixel 7, API 34" is worth ten that say "should work".
- Keep the diff focused: no drive-by reformatting, no unrelated dependency bumps in the same PR.
- Dependency updates: prefer one dependency per pull request and mention the release notes URL.
  Kotlin is pinned deliberately (see the comment in `gradle/libs.versions.toml`) — do not raise it
  without checking that CodeQL's Kotlin extractor still supports the compiler.

## Releases

Only the maintainer releases. The flow (version computation, changelog, release notes, APK signing,
channel selection) is documented in [`docs/releasing.md`](docs/releasing.md); do not tag, publish or
upload to a store on your own.

## Reporting bugs and asking for features

Use the issue templates: [bug report](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=bug_report.md),
[feature request](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=feature_request.md),
[feedback](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/issues/new?template=feedback.md).
For prices, say which asset, what the app showed, what the source showed, and when — that is what
makes a rate mismatch reproducible.

Security problems go to [Security Advisories](https://github.com/thepoo7an/chand-iran-currency-gold-crypto/security/advisories/new),
never to a public issue. See [`SECURITY.md`](SECURITY.md).

## License

By contributing you agree that your contribution is licensed under the [MIT License](LICENSE).
