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

/** Runs only for the `store` flavor (`testStoreDebugUnitTest`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StoreDistributionTest {

    @Test
    fun `store build disables every self-update path`() {
        assertEquals("store", DistributionChannel.name)
        assertFalse(DistributionChannel.selfUpdateEnabled)
    }

    @Test
    fun `store build keeps the shared applicationId`() {
        assertEquals("ir.thepoo7an.chand", BuildConfig.APPLICATION_ID.removeSuffix(".debug"))
    }

    @Test
    fun `store build keeps only the share-image FileProvider and no install permission`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        @Suppress("DEPRECATION")
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        )
        val authorities = info.providers.orEmpty().flatMap { it.authority.orEmpty().split(';') }
        assertTrue(authorities.toString(), "${context.packageName}.shareimage" in authorities)
        assertFalse(authorities.toString(), "${context.packageName}.fileprovider" in authorities)
        val share = info.providers.orEmpty().single { it.authority == "${context.packageName}.shareimage" }
        assertFalse(share.exported)
        assertTrue(share.grantUriPermissions)
        assertFalse(
            info.requestedPermissions.orEmpty().contains("android.permission.REQUEST_INSTALL_PACKAGES")
        )
    }
}
