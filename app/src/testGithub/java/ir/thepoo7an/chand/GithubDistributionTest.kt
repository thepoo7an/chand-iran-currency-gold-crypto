package ir.thepoo7an.chand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs only for the `github` flavor (`testGithubDebugUnitTest`). */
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
}
