# Distribution flavors

Nerkhnama builds in two product flavors on the `distribution` dimension.

| Flavor | Where it ships | In-app updater | `REQUEST_INSTALL_PACKAGES` |
|---|---|---|---|
| `github` (default) | GitHub Releases | On: checks releases, downloads the APK, verifies SHA-256, size, package, versionCode and signer, then opens the system installer | Declared |
| `store` | Cafe Bazaar, Myket | Off: no release check, no APK download, no update dialog or settings entry | Removed (`app/src/store/AndroidManifest.xml`, together with the updater's `FileProvider`) |

`DistributionChannel.selfUpdateEnabled` (from `BuildConfig.SELF_UPDATE_ENABLED`) gates every
self-update entry point. CI builds both release APKs and fails if the store APK declares
`REQUEST_INSTALL_PACKAGES` or the github APK lost it.

## Same app, same identity

Both flavors use the same `applicationId` (`ir.thepoo7an.chand`), the same release signing key and
the same versionCode scheme. To Android they are one app.

Consequences:

- **No side-by-side install.** A phone holds either the GitHub build or the store build, never both.
- **Switching channels keeps data.** Installing the store build over the GitHub build (or the
  reverse) is a normal update, as long as its versionCode is not lower. Settings, watchlist,
  alerts and widgets survive.
- **A store user who also installs a newer GitHub APK** stops getting store updates until the
  store catches up with that versionCode.
- The store copy must be signed with the same release key. Upload a key the store re-signs with and
  switching channels breaks (Android refuses an update with a different signer).

## Building

```bash
./gradlew :app:assembleGithubDebug        # default for Android Studio
./gradlew :app:assembleStoreDebug
./gradlew :app:assembleGithubRelease -PenableAbiSplits=true   # GitHub Release assets
./gradlew :app:assembleStoreRelease                           # one universal APK for the stores
```

Release signing env vars are the same for both (`KEYSTORE_PATH`, `STORE_PASSWORD`,
`KEY_PASSWORD`). The release workflow publishes only the **github** flavor as GitHub Release assets,
which keep their names (`Nerkhnama-universal-release.apk`, `Nerkhnama-arm64-v8a-release.apk`,
`Nerkhnama-armeabi-v7a-release.apk`); the store APK it builds is an artifact, never an asset (that
build has no updater, so it must not be handed to GitHub users).

## Releasing to Cafe Bazaar and Myket

The **build** is automated; the upload is not. Every signed run of `release-apk.yml` builds the
store flavor with the release key, refuses it if it declares `REQUEST_INSTALL_PACKAGES`, checks its
signer against `CERT_SHA256`, and uploads it as the `nerkhnama-store-release` artifact. There is no
store SDK, no upload API and no store-specific publishing step: putting that artifact on Bazaar and
Myket is a manual step, by design.

1. **Release from `main` first.** Cut the GitHub release as usual (`release-apk.yml`). The workflow
   computes the version with `scripts/compute-version.sh`: the **versionCode** is the CI run number
   (plus the `VERSION_CODE_OFFSET` repository variable) and the **versionName** is the semver committed
   in `version.txt` (validated by the script). The release tag is `v<versionName>` when you push a
   `v*` tag (the documented path) or `build-<run>` when you publish by hand with
     `publish=true, channel=official`. The store
   upload reuses that commit and that exact version, so the two channels never disagree about which
   build is newer. Android, both stores and the in-app updater order builds by versionCode only; the
   versionName is display text and may stay the same across builds.

   > **Never upload an artifact from a pre-release run.** `channel=prerelease` publishes a
   > `rc-build-<run>` pre-release for testers; its `nerkhnama-store-release` has a *later* run number
   > than the official release, so putting it on the store would make store users newer than the
   > GitHub build and they could no longer install the official APK over it. An ordinary `main` push
   > has the same problem for the same reason: the artifact is for testing, not for the store.

   > Bump `version.txt` (e.g. `1.1.0` → `1.2.0`) in a commit on `main` before a user-facing release.
2. **Take the store APK from that same run.** The release run builds and uploads it already:
   **Actions → the `Build & Release Android APKs` run for the release → Artifacts →
   `nerkhnama-store-release`**. It is signed with the release key, its signer is checked against
   `CERT_SHA256`, and it carries **that run's** versionCode and versionName - which is exactly why it
   must come from the release run and not from an ordinary `main` push (a later run has a later run
   number, so its APK would be newer than the GitHub release and a store user could no longer install
   the GitHub build over it).

   Before uploading, verify the downloaded artifact on your machine with the same checks the workflow
   runs (plus the versionCode cross-check the checklist asks for):

   ```bash
   bash scripts/verify-store-apk.sh nerkhnama-store-release/app-store-release.apk \
     --version-code 146 --cert-sha256 "$CERT_SHA256"   # 146 = the release's Build number
   ```

   It refuses the `github` flavor by its `REQUEST_INSTALL_PACKAGES`, refuses a leftover updater
   `FileProvider`, refuses a signer that is not the pinned release certificate, and refuses a
   versionCode/versionName that does not match the release it is supposed to belong to. `--version-name`
   defaults to `version.txt`; `--cert-sha256` defaults to `$CERT_SHA256`. Without an Android SDK on the
   machine it fails with a clear message instead of a silent pass. The verifier's own decisions are
   covered by `scripts/test-verify-store-apk.sh`, which runs in CI.

   Building it by hand is still possible, for a fork or a re-signed copy: only the versionName lives
   in the repo (`version.txt`); the versionCode is not stored, so a local build without it gets
   `versionCode=1`. Read it from the release (`chand-update-metadata.json`, or `aapt2 dump badging` on
   the universal APK) and pass it in, with the same keystore and env vars as above:

   ```bash
   git checkout build-<run>
   ./gradlew :app:assembleStoreRelease -PversionCode=<versionCode>
   # versionName comes from version.txt; add -PversionName=<versionName> only to override it
   # -> app/build/outputs/apk/store/release/app-store-release.apk
   ```

   Either way, upload this file and never a `Nerkhnama-*-release.apk` from GitHub Releases: those are the github
   flavor, with the updater and `REQUEST_INSTALL_PACKAGES`.
3. **Check it before uploading:**

   ```bash
   aapt2 dump badging app/build/outputs/apk/store/release/app-store-release.apk | head -1
   #   package: name='ir.thepoo7an.chand' versionCode='<same as the GitHub release>' ...
   aapt2 dump permissions app/build/outputs/apk/store/release/app-store-release.apk
   #   no REQUEST_INSTALL_PACKAGES
   apksigner verify --print-certs app/build/outputs/apk/store/release/app-store-release.apk
   #   SHA-256 digest equals EXPECTED_RELEASE_CERT_SHA256 / the CERT_SHA256 repo variable
   ```

   The CI job runs the permission check on every push and prints the store APK's full permission
   list in the "Verify install permission per flavor" step. Use that list for the store's
   permissions form (the same table is in `PRIVACY.md` §6).
4. **Upload to each store** with the listing copy and images in `docs/store-listing/`
   (`cafebazaar-fa.md`, `myket-fa.md`). If a store offers to sign or re-sign the app for you,
   decline it. A different signer breaks channel switching (see above).

   **Privacy policy field:** paste `https://github.com/thepoo7an/chand-iran-currency-gold-crypto/blob/main/PRIVACY.md`
   (Persian) or `.../PRIVACY.en.md` (English). Both are written to match what the APK actually does -
   if a release ever changes what leaves the device, update them first (see `CONTRIBUTING.md`).
5. **Release notes:** reuse the GitHub release notes for that build, in Persian.

What the store build does not change: the live config (`chand-live-config.json`, ECDSA-signed)
is fetched by both flavors, and `chand-update-metadata.json` is only read by the github flavor.

## Which run to take the store APK from

| Run | Its `nerkhnama-store-release` | Use it for the store? |
| --- | --- | --- |
| push to `main` (build only) | versionCode = that run number | **No** — newer than the release, and nothing is published for it |
| `channel=prerelease` (`rc-build-<run>`) | versionCode = that run number | **No** — it is a release candidate |
| `v*` tag push or `channel=official` | versionCode = the release's versionCode | **Yes** — this is the one |

Check it before uploading: the versionCode in the store APK must equal the versionCode of the GitHub
release you are mirroring (visible in `chand-update-metadata.json` on that release, or in
`aapt2 dump badging`).
