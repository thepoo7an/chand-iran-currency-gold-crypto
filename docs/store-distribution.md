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
