package ir.thepoo7an.chand

import ir.thepoo7an.chand.network.AppUpdateInfo
import ir.thepoo7an.chand.network.AppUpdateService
import ir.thepoo7an.chand.network.GitHubReleaseDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * versionName is a human-facing semver read from the committed `version.txt`; versionCode is the
 * CI-computed, monotonic build number. These tests pin that only versionCode orders builds, so the
 * jump from the run-counter names (1.0.62) to `version.txt` names (1.1.0, and later names that may
 * repeat across builds) can never make the updater offer an older build or hide a newer one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VersionNamingTest {

    private companion object {
        val SEMVER = Regex(
            """^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?(\+[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?$"""
        )

        fun versionTxt(): File =
            listOf(File("../version.txt"), File("version.txt")).firstOrNull { it.isFile }
                ?: error("version.txt not found from ${File(".").absolutePath}")

        fun info(name: String, code: Int?) = AppUpdateInfo(
            currentVersionName = "1.0.62",
            currentVersionCode = 62,
            latestVersionName = name,
            latestVersionCode = code,
            releaseTitle = "",
            releaseNotes = "",
            releasePageUrl = "",
            downloadUrl = "",
            matchedApkName = "Nerkhnama-universal-release.apk",
            matchedApkSizeBytes = 0L
        )
    }

    @Test
    fun `a higher build is newer even when its name sorts lower or is unchanged`() {
        // 1.0.62 (run-counter name) -> 1.1.0 (version.txt) with the next build number.
        assertTrue(AppUpdateService.isRemoteNewer("1.0.62", 62, "1.1.0", 63))
        // A later build keeps the same name.
        assertTrue(AppUpdateService.isRemoteNewer("1.1.0", 63, "1.1.0", 64))
        // Old run-counter names are numerically larger than a new semver; the build still wins.
        assertTrue(AppUpdateService.isRemoteNewer("1.0.99", 99, "1.0.5", 100))
    }

    @Test
    fun `a bigger name never makes an equal or older build look newer`() {
        assertFalse(AppUpdateService.isRemoteNewer("1.0.62", 62, "1.1.0", 62))
        assertFalse(AppUpdateService.isRemoteNewer("1.0.62", 62, "9.9.9", 61))
        assertFalse(AppUpdateService.isRemoteNewer("1.1.0", 70, "2.0.0", 65))
    }

    @Test
    fun `the name is only a fallback for a release with no build number`() {
        assertTrue(AppUpdateService.isRemoteNewer("1.0", 1, "1.1", null))
        assertFalse(AppUpdateService.isRemoteNewer("1.1.0", 63, "1.1.0", null))
    }

    @Test
    fun `the new release title yields the build number and the semver`() {
        val release = GitHubReleaseDto(tagName = "build-63", name = "Nerkhnama v1.1.0 (Build 63)")
        assertEquals(63, AppUpdateService.extractBuildNumber(release) ?: -1)
        assertEquals("1.1.0", AppUpdateService.extractCleanVersionName(release))
    }

    @Test
    fun `two builds with the same name are different releases`() {
        assertTrue(info("1.1.0", 63).isSameReleaseAs(info("1.1.0", 63)))
        assertFalse(info("1.1.0", 63).isSameReleaseAs(info("1.1.0", 64)))
        assertFalse(info("1.1.0", 63).isSameReleaseAs(info("1.2.0", 63)))
        assertTrue(info("1.1", null).isSameReleaseAs(info("1.1", null)))
    }

    @Test
    fun `version txt holds a valid semver`() {
        val raw = versionTxt().readText().trim()
        assertTrue("version.txt must be MAJOR.MINOR.PATCH semver, got '$raw'", SEMVER.matches(raw))
    }

    @Test
    fun `local builds take versionName from version txt`() {
        // CI's test steps run before compute-version.sh exports VERSION_NAME, so the Gradle default
        // (version.txt) is what is baked in. Skipped when a build overrides the name on purpose.
        assumeTrue(System.getenv("VERSION_NAME").isNullOrBlank())
        assertEquals(versionTxt().readText().trim(), BuildConfig.VERSION_NAME)
    }
}
