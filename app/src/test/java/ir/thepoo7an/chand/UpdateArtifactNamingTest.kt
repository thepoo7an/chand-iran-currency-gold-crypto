package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.AppUpdateService
import ir.thepoo7an.chand.network.GitHubReleaseAssetDto
import ir.thepoo7an.chand.network.GitHubReleaseDto
import ir.thepoo7an.chand.network.UpdateArtifactMetadataDto
import ir.thepoo7an.chand.network.UpdateReleaseMetadataDto
import ir.thepoo7an.chand.network.UpdateSecurityValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Release artifacts are published as `Nerkhnama-*` since the rename, but every release made before it
 * carries `Chand-*` names. Both have to keep working:
 *
 * - a device must still be matched to its own ABI (a rename may never send it to another build), and
 * - a new release's metadata must bind to whichever asset name that release actually published.
 *
 * These tests pin both directions, plus the two identifiers that must *not* follow the rename
 * (`ir.thepoo7an.chand` and `chand-update-metadata.json`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = HermeticTestApplication::class)
class UpdateArtifactNamingTest {

    private companion object {
        const val APK_SIZE = 4_000_000L
        const val SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

        fun asset(name: String) = GitHubReleaseAssetDto(
            name = name,
            browserDownloadUrl = "https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/download/build-43/$name",
            size = APK_SIZE
        )

        fun metadata(vararg artifactNames: String) = UpdateReleaseMetadataDto(
            schemaVersion = 1,
            packageName = UpdateSecurityValidator.EXPECTED_PACKAGE_NAME,
            versionCode = 43,
            versionName = "1.0.43",
            artifacts = artifactNames.map { name ->
                UpdateArtifactMetadataDto(
                    name = name,
                    packageName = UpdateSecurityValidator.EXPECTED_PACKAGE_NAME,
                    versionCode = 43,
                    versionName = "1.0.43",
                    downloadUrl = "https://github.com/thepoo7an/chand-iran-currency-gold-crypto/releases/download/build-43/$name",
                    sha256 = SHA,
                    sizeBytes = APK_SIZE
                )
            }
        )
    }

    @Test
    fun `a renamed release is matched to the device ABI`() {
        val assets = listOf(
            asset("Nerkhnama-arm64-v8a-release.apk"),
            asset("Nerkhnama-armeabi-v7a-release.apk"),
            asset("Nerkhnama-universal-release.apk")
        )

        assertEquals(
            "Nerkhnama-arm64-v8a-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("arm64-v8a", "armeabi-v7a"))?.name
        )
        assertEquals(
            "Nerkhnama-armeabi-v7a-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("armeabi-v7a", "arm64-v8a"))?.name
        )
        assertEquals(
            "Nerkhnama-universal-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("x86_64"))?.name
        )
    }

    @Test
    fun `a legacy Chand release still matches the device ABI so existing installs keep updating`() {
        val assets = listOf(
            asset("Chand-arm64-v8a-release.apk"),
            asset("Chand-armeabi-v7a-release.apk"),
            asset("Chand-universal-release.apk")
        )

        assertEquals(
            "Chand-arm64-v8a-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("arm64-v8a"))?.name
        )
        assertEquals(
            "Chand-armeabi-v7a-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("armeabi-v7a"))?.name
        )
        assertEquals(
            "Chand-universal-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("x86_64"))?.name
        )
    }

    @Test
    fun `a release carrying both prefixes resolves to the canonical asset`() {
        val assets = listOf(
            asset("Nerkhnama-arm64-v8a-release.apk"),
            asset("Chand-arm64-v8a-release.apk"),
            asset("Nerkhnama-universal-release.apk"),
            asset("Chand-universal-release.apk")
        )

        assertEquals(
            "the canonical name wins for the same ABI",
            "Nerkhnama-arm64-v8a-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("arm64-v8a"))?.name
        )
        assertEquals(
            "and for the universal fallback",
            "Nerkhnama-universal-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("x86_64"))?.name
        )
    }

    @Test
    fun `the canonical prefix wins even when the legacy asset is listed first`() {
        val assets = listOf(
            asset("Chand-arm64-v8a-release.apk"),
            asset("Nerkhnama-arm64-v8a-release.apk")
        )

        assertEquals(
            "Nerkhnama-arm64-v8a-release.apk",
            AppUpdateService.pickBestApkAsset(assets, arrayOf("arm64-v8a"))?.name
        )
    }

    @Test
    fun `update metadata binds to a renamed Nerkhnama artifact`() {
        val artifacts = metadata("Nerkhnama-arm64-v8a-release.apk")
        val asset = asset("Nerkhnama-arm64-v8a-release.apk")

        val bound = UpdateSecurityValidator.validateAndBindArtifactMetadata(
            metadata = artifacts,
            expectedApkName = asset.name,
            expectedDownloadUrl = asset.browserDownloadUrl,
            expectedAssetSizeBytes = asset.size,
            expectedReleaseBuildCode = 43,
            currentVersionCode = 42
        )

        assertEquals("Nerkhnama-arm64-v8a-release.apk", bound.name)
        assertEquals(43, bound.versionCode)
        assertEquals(SHA, bound.sha256)
    }

    @Test
    fun `update metadata still binds to a legacy Chand artifact from an older release`() {
        val artifacts = metadata("Chand-arm64-v8a-release.apk")
        val asset = asset("Chand-arm64-v8a-release.apk")

        val bound = UpdateSecurityValidator.validateAndBindArtifactMetadata(
            metadata = artifacts,
            expectedApkName = asset.name,
            expectedDownloadUrl = asset.browserDownloadUrl,
            expectedAssetSizeBytes = asset.size,
            expectedReleaseBuildCode = 43,
            currentVersionCode = 42
        )

        assertEquals("Chand-arm64-v8a-release.apk", bound.name)
    }

    @Test
    fun `an APK that is not listed in the metadata is still rejected`() {
        val artifacts = metadata("Nerkhnama-arm64-v8a-release.apk")
        val asset = asset("Nerkhnama-armeabi-v7a-release.apk")

        assertNull(
            runCatching {
                UpdateSecurityValidator.validateAndBindArtifactMetadata(
                    metadata = artifacts,
                    expectedApkName = asset.name,
                    expectedDownloadUrl = asset.browserDownloadUrl,
                    expectedAssetSizeBytes = asset.size,
                    expectedReleaseBuildCode = 43,
                    currentVersionCode = 42
                )
            }.getOrNull()
        )
    }

    @Test
    fun `the metadata filename and package id do not follow the rename`() {
        assertEquals(
            "installed builds look this file up by name, so renaming it would strand them",
            "chand-update-metadata.json",
            UpdateSecurityValidator.METADATA_PRIMARY_FILENAME
        )
        assertEquals(
            "the applicationId must stay stable or the APK cannot update an existing install",
            "ir.thepoo7an.chand",
            UpdateSecurityValidator.EXPECTED_PACKAGE_NAME
        )
    }

    @Test
    fun `the renamed release title still yields its build number`() {
        val release = GitHubReleaseDto(
            tagName = "build-43",
            name = "Nerkhnama v1.0.43 (Build 43)"
        )

        assertEquals(43, AppUpdateService.extractBuildNumber(release) ?: -1)
        assertEquals(
            "a title without (Build N) yields no build number instead of guessing",
            -1,
            AppUpdateService.extractBuildNumber(release.copy(tagName = "", name = "Nerkhnama")) ?: -1
        )
    }
}
