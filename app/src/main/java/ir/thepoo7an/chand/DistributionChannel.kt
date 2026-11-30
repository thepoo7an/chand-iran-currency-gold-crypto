package ir.thepoo7an.chand

/**
 * Which distribution this build ships through, fixed at build time by the `distribution`
 * product flavor.
 *
 * - `github`: sideloaded from GitHub Releases. The in-app updater checks releases, downloads the
 *   APK and hands it to the system installer after its SHA-256, package, version and signer checks.
 * - `store`: installed from an app store (Cafe Bazaar, Myket). The store owns updates, so this
 *   build never checks GitHub for releases, never downloads an APK and does not declare
 *   `REQUEST_INSTALL_PACKAGES` (removed in `src/store/AndroidManifest.xml`).
 *
 * Both flavors share `applicationId`, signing key and versionCode scheme (see
 * `docs/store-distribution.md`).
 */
object DistributionChannel {
    val name: String = BuildConfig.DISTRIBUTION

    /** False on store builds: every self-update entry point is a no-op there. */
    val selfUpdateEnabled: Boolean = BuildConfig.SELF_UPDATE_ENABLED
}
