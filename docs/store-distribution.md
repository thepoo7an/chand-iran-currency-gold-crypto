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
`KEY_PASSWORD`). The release workflow still publishes only the github flavor; the GitHub Release
assets keep their names (`Nerkhnama-universal-release.apk`, `Nerkhnama-arm64-v8a-release.apk`,
`Nerkhnama-armeabi-v7a-release.apk`).

## Releasing to Cafe Bazaar and Myket

Nothing here is automated: the release workflow publishes only the github flavor, and no store
SDK, upload API or store-specific build step exists in the project. A store release is a manual
upload of the store APK.

1. **Release from `main` first.** Cut the GitHub release as usual (`release-apk.yml`). The workflow
   computes the versionCode/versionName (`scripts/compute-version.sh`) and tags the commit
   `build-<run>`. The store upload reuses that commit and that exact version, so the two channels
   never disagree about which build is newer.
2. **Build the store APK from that tag with the same version.** The version is not stored in
   the repo: a local build without it gets `versionCode=1` / `1.0.0-dev`, which no store or phone
   will accept as an update. Read both values from the release (its `chand-update-metadata.json`,
   or `aapt2 dump badging` on its universal APK) and pass them in. Use the same release keystore and
   env vars as above:

   ```bash
   git checkout build-<run>
   ./gradlew :app:assembleStoreRelease -PversionCode=<versionCode> -PversionName=<versionName>
   # -> app/build/outputs/apk/store/release/app-store-release.apk
   ```

   Upload this file, never a `Nerkhnama-*-release.apk` from GitHub Releases: those are the github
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
   permissions form.
4. **Upload to each store** with the listing copy and images in `docs/store-listing/`
   (`cafebazaar-fa.md`, `myket-fa.md`). If a store offers to sign or re-sign the app for you,
   decline it. A different signer breaks channel switching (see above).
5. **Release notes:** reuse the GitHub release notes for that build, in Persian.

What the store build does not change: the live config (`chand-live-config.json`, ECDSA-signed)
is fetched by both flavors, and `chand-update-metadata.json` is only read by the github flavor.
