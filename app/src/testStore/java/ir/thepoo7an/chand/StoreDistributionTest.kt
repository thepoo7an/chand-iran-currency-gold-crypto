package ir.thepoo7an.chand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Runs only for the `store` flavor (`testStoreDebugUnitTest`). */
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
}
