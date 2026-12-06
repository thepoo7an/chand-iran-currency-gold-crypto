package ir.thepoo7an.chand

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs only for the `github` flavor (`testGithubDebugUnitTest`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GithubDistributionTest {

    @Test
    fun `github build keeps the in-app updater`() {
        assertEquals("github", DistributionChannel.name)
        assertTrue(DistributionChannel.selfUpdateEnabled)
    }

    @Test
    fun `github build keeps the shared applicationId`() {
        assertEquals("ir.thepoo7an.chand", BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
    }

    @Test
    fun `github build keeps the updater FileProvider next to the share-image one`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        )
        val byAuthority = info.providers.orEmpty().associateBy { it.authority }
        val updater = byAuthority["${context.packageName}.fileprovider"]
        val share = byAuthority["${context.packageName}.shareimage"]
        assertTrue(byAuthority.keys.toString(), updater != null && share != null)
        assertEquals("androidx.core.content.FileProvider", updater!!.name)
        assertEquals("ir.thepoo7an.chand.share.ShareImageFileProvider", share!!.name)
        assertFalse(updater.exported)
        assertFalse(share.exported)
        assertTrue(info.requestedPermissions.orEmpty().contains("android.permission.REQUEST_INSTALL_PACKAGES"))
    }
}
